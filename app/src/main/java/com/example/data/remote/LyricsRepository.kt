package com.example.data.remote

import com.example.domain.model.LyricLine
import com.example.domain.model.LyricsResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

@Singleton
class LyricsRepository @Inject constructor(
    private val okHttpClient: OkHttpClient
) {
    private val cacheLock = Any()
    private val lyricsCache = object : LinkedHashMap<String, LyricsResult>(MAX_CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LyricsResult>?): Boolean {
            return size > MAX_CACHE_SIZE
        }
    }

    suspend fun fetchLyrics(
        title: String,
        artist: String,
        durationSeconds: Long,
        overrideArtist: String? = null,
        overrideTitle: String? = null
    ): Result<LyricsResult> = withContext(Dispatchers.IO) {
        try {
            val isManualOverride = overrideTitle != null || overrideArtist != null
            val (resolvedArtist, resolvedTitle) = if (isManualOverride) {
                cleanArtistQuery(overrideArtist.orEmpty()) to cleanTrackQuery(overrideTitle ?: title)
            } else {
                resolveSearchArtistAndTitle(title, artist)
            }

            if (resolvedTitle.isBlank()) {
                return@withContext Result.failure(NoSuchElementException("Текст песни не найден"))
            }

            val cacheKey = buildCacheKey(resolvedArtist, resolvedTitle)
            if (!isManualOverride) {
                synchronized(cacheLock) { lyricsCache[cacheKey] }?.let { cached ->
                    return@withContext Result.success(cached)
                }
            }

            // 1. Exact lookup via LRCLIB /api/get
            if (resolvedArtist.isNotBlank()) {
                val getUrl = "https://lrclib.net/api/get".toHttpUrl().newBuilder()
                    .addQueryParameter("track_name", resolvedTitle)
                    .addQueryParameter("artist_name", resolvedArtist)
                    .apply {
                        if (durationSeconds > 0) {
                            addQueryParameter("duration", durationSeconds.toString())
                        }
                    }
                    .build()

                fetchJsonObject(getUrl.toString())?.let { json ->
                    parseLyricsJson(json)?.let { result ->
                        cacheLyrics(cacheKey, result)
                        return@withContext Result.success(result)
                    }
                }
            }

            // 2. Combined query search via LRCLIB /api/search
            val primaryQuery = listOf(resolvedArtist, resolvedTitle)
                .filter { it.isNotBlank() }
                .joinToString(" ")
            val searchUrl = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
                .addQueryParameter("q", primaryQuery)
                .build()

            fetchJsonArray(searchUrl.toString())?.let { array ->
                pickBestSearchMatch(array, durationSeconds)?.let { result ->
                    cacheLyrics(cacheKey, result)
                    return@withContext Result.success(result)
                }
            }

            // 2b. Cyrillic ё -> е normalized retry if original lookup missed
            val normalizedArtist = normalizeCyrillicForSearch(resolvedArtist)
            val normalizedTitle = normalizeCyrillicForSearch(resolvedTitle)
            if (normalizedArtist != resolvedArtist || normalizedTitle != resolvedTitle) {
                val normalizedQuery = listOf(normalizedArtist, normalizedTitle)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                val normalizedUrl = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
                    .addQueryParameter("q", normalizedQuery)
                    .build()
                fetchJsonArray(normalizedUrl.toString())?.let { array ->
                    pickBestSearchMatch(array, durationSeconds)?.let { result ->
                        cacheLyrics(cacheKey, result)
                        return@withContext Result.success(result)
                    }
                }
            }

            // 3. Title-only fallback when channel/artist metadata didn't match LRCLIB index
            if (resolvedArtist.isNotBlank()) {
                val titleOnlyUrl = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
                    .addQueryParameter("track_name", normalizedTitle)
                    .build()
                fetchJsonArray(titleOnlyUrl.toString())?.let { array ->
                    pickBestSearchMatch(array, durationSeconds)?.let { result ->
                        cacheLyrics(cacheKey, result)
                        return@withContext Result.success(result)
                    }
                }
            }

            Result.failure(NoSuchElementException("Текст песни не найден"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    internal fun resolveSearchArtistAndTitle(rawTitle: String, rawArtist: String): Pair<String, String> {
        val cleanedTitle = cleanTrackQuery(rawTitle)
        val cleanedArtist = cleanArtistQuery(rawArtist)

        val separatorMatch = ARTIST_TITLE_SPLIT_REGEX.find(cleanedTitle)
        if (separatorMatch != null) {
            val splitIndex = separatorMatch.range.first
            val leftPart = cleanArtistQuery(cleanedTitle.substring(0, splitIndex))
            val rightPart = cleanTrackQuery(
                cleanedTitle.substring(separatorMatch.range.last + 1)
            )
            if (leftPart.isNotBlank() && rightPart.isNotBlank()) {
                val useSplit = cleanedArtist.isBlank() ||
                    isGenericUploaderName(cleanedArtist) ||
                    !leftPart.equals(cleanedArtist, ignoreCase = true)
                if (useSplit) {
                    return leftPart to rightPart
                }
                // Channel matches leftPart; still prefer cleaner rightPart as track title
                return cleanedArtist to rightPart
            }
        }

        val finalArtist = if (isGenericUploaderName(cleanedArtist)) "" else cleanedArtist
        return finalArtist to cleanedTitle
    }

    private fun isGenericUploaderName(artist: String): Boolean {
        val normalized = artist.trim().lowercase()
        return normalized.isBlank() ||
            normalized == "youtube artist" ||
            normalized == "исполнитель youtube" ||
            normalized == "неизвестный исполнитель" ||
            normalized.contains("official channel") ||
            normalized.contains("music channel") ||
            normalized == "various artists"
    }

    private fun pickBestSearchMatch(array: JSONArray, durationSeconds: Long): LyricsResult? {
        var bestResult: LyricsResult? = null
        var bestScore = Int.MIN_VALUE
        val limit = minOf(array.length(), 8)
        for (i in 0 until limit) {
            val item = array.optJSONObject(i) ?: continue
            val parsed = parseLyricsJson(item) ?: continue
            val itemDuration = item.optDouble("duration", -1.0).toLong()
            val durationScore = if (durationSeconds > 0L && itemDuration > 0L) {
                val diff = abs(durationSeconds - itemDuration)
                when {
                    diff <= 4L -> 40
                    diff <= 12L -> 20
                    diff <= 25L -> 0
                    else -> -25
                }
            } else {
                0
            }
            val syncBonus = if (parsed.isSynced) 15 else 0
            val orderScore = (limit - i)
            val totalScore = durationScore + syncBonus + orderScore
            if (totalScore > bestScore) {
                bestScore = totalScore
                bestResult = parsed
            }
        }
        return bestResult
    }

    internal fun buildCacheKey(artist: String, title: String): String {
        return "${normalizeCyrillicForSearch(artist).lowercase()}|${normalizeCyrillicForSearch(title).lowercase()}"
    }

    internal fun normalizeCyrillicForSearch(value: String): String {
        return value
            .replace('ё', 'е')
            .replace('Ё', 'Е')
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
    }

    internal fun cacheSize(): Int = synchronized(cacheLock) { lyricsCache.size }

    internal fun hasCachedKey(key: String): Boolean = synchronized(cacheLock) {
        lyricsCache.containsKey(key)
    }

    internal fun cacheLyrics(key: String, result: LyricsResult) {
        synchronized(cacheLock) {
            lyricsCache[key] = result
        }
    }

    private fun fetchJsonObject(url: String): JSONObject? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "SonoraMusicPlayer/1.0")
            .build()
        return okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val body = response.body?.string().orEmpty()
            if (body.isBlank()) null else JSONObject(body)
        }
    }

    private fun fetchJsonArray(url: String): JSONArray? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "SonoraMusicPlayer/1.0")
            .build()
        return okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val body = response.body?.string().orEmpty()
            if (body.isBlank()) null else JSONArray(body)
        }
    }

    private fun parseLyricsJson(json: JSONObject): LyricsResult? {
        val syncedRaw = json.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
        val plainRaw = json.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }

        if (!syncedRaw.isNullOrBlank()) {
            val parsedLines = parseLrcLines(syncedRaw)
            if (parsedLines.isNotEmpty()) {
                return LyricsResult(
                    lines = parsedLines,
                    plainLyrics = plainRaw,
                    isSynced = true
                )
            }
        }
        if (!plainRaw.isNullOrBlank()) {
            val fallbackLines = plainRaw.lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { LyricLine(timeMs = 0L, text = it) }
            return LyricsResult(
                lines = fallbackLines,
                plainLyrics = plainRaw,
                isSynced = false
            )
        }
        return null
    }

    internal fun parseLrcLines(lrc: String): List<LyricLine> {
        val timestampRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
        val parsed = mutableListOf<LyricLine>()
        lrc.lineSequence().forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) return@forEach
            val matches = timestampRegex.findAll(trimmed).toList()
            if (matches.isEmpty()) return@forEach
            val cleanText = timestampRegex.replace(trimmed, "").trim()
            if (cleanText.isEmpty()) return@forEach
            matches.forEach { match ->
                val minutes = match.groupValues[1].toLongOrNull() ?: return@forEach
                val seconds = match.groupValues[2].toLongOrNull() ?: return@forEach
                val fracRaw = match.groupValues[3]
                val millis = when (fracRaw.length) {
                    0 -> 0L
                    1 -> fracRaw.toLong() * 100L
                    2 -> fracRaw.toLong() * 10L
                    else -> fracRaw.take(3).toLong()
                }
                val totalMs = minutes * 60_000L + seconds * 1_000L + millis
                parsed += LyricLine(timeMs = totalMs, text = cleanText)
            }
        }
        return parsed.sortedBy { it.timeMs }
    }

    internal fun cleanTrackQuery(rawTitle: String): String {
        return rawTitle
            .replace(Regex("""\s*\((?:official|lyrics|lyric|audio|video|hd|4k|visualizer|music\s+video|премьера)[^)]*\)""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*\[(?:official|lyrics|lyric|audio|video|hd|4k|visualizer|music\s+video)[^]]*]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+(?:ft\.?|feat\.?)\s+.*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*[-–|]\s*(?:official|lyrics|audio|video).*""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
    }

    internal fun cleanArtistQuery(rawArtist: String): String {
        return rawArtist
            .replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""VEVO$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*Official$""", RegexOption.IGNORE_CASE), "")
            .trim()
    }

    private companion object {
        const val MAX_CACHE_SIZE = 50
        val ARTIST_TITLE_SPLIT_REGEX = Regex("""\s+[-–—]\s+""")
    }
}
