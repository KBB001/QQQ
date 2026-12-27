package com.example.data.remote

import com.example.domain.model.LyricLine
import com.example.domain.model.LyricsResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

@Singleton
class LyricsRepository @Inject constructor(
    private val okHttpClient: OkHttpClient
) {
    private val lyricsHttpClient by lazy {
        okHttpClient.newBuilder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(9, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .build()
    }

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
        overrideTitle: String? = null,
        videoId: String? = null,
        forceRefresh: Boolean = false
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
            if (!isManualOverride && !forceRefresh) {
                synchronized(cacheLock) { lyricsCache[cacheKey] }?.let { cached ->
                    return@withContext Result.success(cached)
                }
            }

            val candidates = if (isManualOverride) {
                buildManualCandidates(resolvedArtist, resolvedTitle)
            } else {
                buildAutoSearchCandidates(title, artist, resolvedArtist, resolvedTitle)
            }

            // 1. Exact lookup via LRCLIB /api/get for top candidate with artist
            val primary = candidates.firstOrNull()
            if (primary != null && primary.first.isNotBlank()) {
                fetchLrclibExact(primary.first, primary.second, durationSeconds)?.let { result ->
                    cacheLyrics(cacheKey, result)
                    return@withContext Result.success(result)
                }
            }

            // 2. Combined search across LRCLIB /api/search for candidate artist+title variations
            for ((candArtist, candTitle) in candidates.take(4)) {
                val query = listOf(candArtist, candTitle)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                if (query.isBlank()) continue
                searchLrclibCombined(
                    query = query,
                    durationSeconds = durationSeconds,
                    targetArtist = candArtist.ifBlank { resolvedArtist },
                    targetTitle = candTitle,
                    allowLooseMatch = candArtist.isBlank()
                )?.let { result ->
                    cacheLyrics(cacheKey, result)
                    return@withContext Result.success(result)
                }
            }

            // 3. YouTube Music Innertube official lyrics fallback (works great for CIS / indie / YouTube tracks)
            if (!isManualOverride && isLikelyYouTubeVideoId(videoId)) {
                fetchYouTubeMusicLyrics(videoId!!.trim())?.let { result ->
                    cacheLyrics(cacheKey, result)
                    return@withContext Result.success(result)
                }
            }

            // 4. Title-only LRCLIB /api/search fallback with strict artist/duration scoring
            val coreTitle = normalizeCyrillicForSearch(stripVersionSuffixes(resolvedTitle)).ifBlank {
                normalizeCyrillicForSearch(resolvedTitle)
            }
            if (resolvedArtist.isNotBlank() && coreTitle.isNotBlank()) {
                searchLrclibByTrackName(
                    trackName = coreTitle,
                    durationSeconds = durationSeconds,
                    targetArtist = resolvedArtist,
                    targetTitle = coreTitle
                )?.let { result ->
                    cacheLyrics(cacheKey, result)
                    return@withContext Result.success(result)
                }
            }

            // 5. Lyrics.ovh public fallback for plain lyrics
            for ((candArtist, candTitle) in candidates.filter { it.first.isNotBlank() && it.second.isNotBlank() }.take(2)) {
                fetchLyricsOvh(candArtist, candTitle)?.let { result ->
                    cacheLyrics(cacheKey, result)
                    return@withContext Result.success(result)
                }
            }

            Result.failure(
                NoSuchElementException(
                    "Текст для этого трека не найден. Уточните название или исполнителя выше."
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    internal fun resolveSearchArtistAndTitle(rawTitle: String, rawArtist: String): Pair<String, String> {
        val cleanedTitle = cleanTrackQuery(rawTitle)
        val cleanedArtist = cleanArtistQuery(rawArtist)
        val hasKnownArtist = !isGenericUploaderName(cleanedArtist)

        val separatorMatch = ARTIST_TITLE_SPLIT_REGEX.find(cleanedTitle)
        if (separatorMatch != null) {
            val splitIndex = separatorMatch.range.first
            val leftPart = cleanArtistQuery(cleanedTitle.substring(0, splitIndex))
            val rightPart = cleanTrackQuery(cleanedTitle.substring(separatorMatch.range.last + 1))

            if (leftPart.isNotBlank() && rightPart.isNotBlank()) {
                val leftMatchesChannel = hasKnownArtist && (
                    leftPart.equals(cleanedArtist, ignoreCase = true) ||
                        leftPart.contains(cleanedArtist, ignoreCase = true) ||
                        cleanedArtist.contains(leftPart, ignoreCase = true)
                    )
                val rightIsVersionTag = isVersionOrMixSuffix(rightPart)

                when {
                    // Track name has a version dash like "Save Your Tears - Remix" while real artist is known
                    hasKnownArtist && rightIsVersionTag -> {
                        return cleanedArtist to stripVersionSuffixes(cleanedTitle).ifBlank { leftPart }
                    }
                    // Channel matches left side (e.g. artist = "TheWeeknd", title = "The Weeknd - Blinding Lights")
                    leftMatchesChannel -> {
                        return leftPart to rightPart
                    }
                    // Generic/empty uploader or label channel uploading "Performer - Song"
                    !hasKnownArtist || !rightIsVersionTag && !cleanedTitle.startsWith(cleanedArtist, ignoreCase = true) -> {
                        // Wait: if known artist is present (e.g. "The Weeknd") and title is "Blinding Lights - Radio Edit",
                        // rightIsVersionTag caught Radio Edit; what if title is "Song - Subtitle" by known artist?
                        // Only override known artist when uploader looks like a channel/label or title embeds artist cleanly.
                        if (!hasKnownArtist || looksLikeChannelOrLabel(cleanedArtist)) {
                            return leftPart to rightPart
                        }
                    }
                }
            }
        }

        val finalArtist = if (isGenericUploaderName(cleanedArtist)) "" else cleanedArtist
        return finalArtist to cleanedTitle
    }

    internal fun buildAutoSearchCandidates(
        rawTitle: String,
        rawArtist: String,
        resolvedArtist: String,
        resolvedTitle: String
    ): List<Pair<String, String>> {
        val list = LinkedHashSet<Pair<String, String>>()
        fun addCandidate(a: String, t: String) {
            val cleanA = a.trim()
            val cleanT = t.trim()
            if (cleanT.isNotBlank()) {
                list += cleanA to cleanT
            }
        }

        val cleanRawTitle = cleanTrackQuery(rawTitle)
        val cleanRawArtist = cleanArtistQuery(rawArtist).takeUnless { isGenericUploaderName(it) }.orEmpty()
        val strippedResolvedTitle = stripVersionSuffixes(resolvedTitle)
        val strippedRawTitle = stripVersionSuffixes(cleanRawTitle)
        val primaryArtist = extractPrimaryArtist(resolvedArtist)
        val normalizedArtist = normalizeCyrillicForSearch(resolvedArtist)
        val normalizedTitle = normalizeCyrillicForSearch(resolvedTitle)
        val normalizedPrimaryArtist = normalizeCyrillicForSearch(primaryArtist)
        val normalizedStrippedTitle = normalizeCyrillicForSearch(strippedResolvedTitle)

        addCandidate(resolvedArtist, resolvedTitle)
        if (strippedResolvedTitle.isNotBlank() && strippedResolvedTitle != resolvedTitle) {
            addCandidate(resolvedArtist, strippedResolvedTitle)
        }
        if (normalizedArtist != resolvedArtist || normalizedTitle != resolvedTitle) {
            addCandidate(normalizedArtist, normalizedTitle)
        }
        if (primaryArtist.isNotBlank() && primaryArtist != resolvedArtist) {
            addCandidate(primaryArtist, strippedResolvedTitle.ifBlank { resolvedTitle })
        }
        if (normalizedPrimaryArtist.isNotBlank() && normalizedStrippedTitle.isNotBlank()) {
            addCandidate(normalizedPrimaryArtist, normalizedStrippedTitle)
        }
        // In case title had " - " that belonged to the song itself rather than "Artist - Song"
        if (cleanRawArtist.isNotBlank() && cleanRawArtist != resolvedArtist) {
            addCandidate(extractPrimaryArtist(cleanRawArtist), strippedRawTitle.ifBlank { cleanRawTitle })
        }
        // Title-only combined query fallback
        addCandidate("", normalizedStrippedTitle.ifBlank { normalizedTitle })

        return list.toList()
    }

    private fun buildManualCandidates(artist: String, title: String): List<Pair<String, String>> {
        val list = LinkedHashSet<Pair<String, String>>()
        val stripped = stripVersionSuffixes(title)
        val primaryArtist = extractPrimaryArtist(artist)
        list += artist to title
        if (stripped.isNotBlank() && stripped != title) list += artist to stripped
        if (primaryArtist.isNotBlank() && primaryArtist != artist) {
            list += primaryArtist to stripped.ifBlank { title }
        }
        val normA = normalizeCyrillicForSearch(artist)
        val normT = normalizeCyrillicForSearch(title)
        if (normA != artist || normT != title) list += normA to normT
        return list.toList()
    }

    private fun fetchLrclibExact(
        artist: String,
        title: String,
        durationSeconds: Long
    ): LyricsResult? {
        val getUrl = "https://lrclib.net/api/get".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", title)
            .addQueryParameter("artist_name", artist)
            .apply {
                if (durationSeconds > 0) {
                    addQueryParameter("duration", durationSeconds.toString())
                }
            }
            .build()

        return fetchJsonObject(getUrl.toString())?.let(::parseLyricsJson)
    }

    private fun searchLrclibCombined(
        query: String,
        durationSeconds: Long,
        targetArtist: String,
        targetTitle: String,
        allowLooseMatch: Boolean
    ): LyricsResult? {
        val searchUrl = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .build()
        val array = fetchJsonArray(searchUrl.toString()) ?: return null
        return pickBestSearchMatch(
            array = array,
            durationSeconds = durationSeconds,
            targetArtist = targetArtist,
            targetTitle = targetTitle,
            allowLooseMatch = allowLooseMatch
        )
    }

    private fun searchLrclibByTrackName(
        trackName: String,
        durationSeconds: Long,
        targetArtist: String,
        targetTitle: String
    ): LyricsResult? {
        val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", trackName)
            .build()
        val array = fetchJsonArray(url.toString()) ?: return null
        return pickBestSearchMatch(
            array = array,
            durationSeconds = durationSeconds,
            targetArtist = targetArtist,
            targetTitle = targetTitle,
            allowLooseMatch = false
        )
    }

    private fun fetchYouTubeMusicLyrics(videoId: String): LyricsResult? {
        return runCatching {
            val contextJson = JSONObject().put(
                "client",
                JSONObject()
                    .put("clientName", "WEB_REMIX")
                    .put("clientVersion", "1.20250310.01.00")
                    .put("hl", "ru")
                    .put("gl", "RU")
            )

            val nextBody = JSONObject()
                .put("context", contextJson)
                .put("videoId", videoId)
                .put("isAudioOnly", true)
                .toString()

            val nextJson = postInnerTubeJson(
                url = "https://music.youtube.com/youtubei/v1/next?prettyPrint=false",
                jsonBody = nextBody
            ) ?: return@runCatching null

            val browseId = extractYouTubeLyricsBrowseId(nextJson) ?: return@runCatching null

            val browseBody = JSONObject()
                .put("context", contextJson)
                .put("browseId", browseId)
                .toString()

            val browseJson = postInnerTubeJson(
                url = "https://music.youtube.com/youtubei/v1/browse?prettyPrint=false",
                jsonBody = browseBody
            ) ?: return@runCatching null

            parseYouTubeLyricsBrowseResponse(browseJson)
        }.getOrNull()
    }

    private fun postInnerTubeJson(url: String, jsonBody: String): JSONObject? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_USER_AGENT)
            .header("Content-Type", "application/json")
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .header("X-Youtube-Client-Name", "67")
            .header("X-Youtube-Client-Version", "1.20250310.01.00")
            .post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        return runCatching {
            lyricsHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val raw = response.body?.string().orEmpty()
                if (raw.isBlank()) null else JSONObject(raw)
            }
        }.getOrNull()
    }

    private fun fetchLyricsOvh(artist: String, title: String): LyricsResult? {
        return runCatching {
            val url = "https://api.lyrics.ovh/v1".toHttpUrl().newBuilder()
                .addPathSegment(artist)
                .addPathSegment(title)
                .build()
            val json = fetchJsonObject(url.toString()) ?: return@runCatching null
            val rawLyrics = json.optString("lyrics").trim()
            if (rawLyrics.isBlank() || rawLyrics.equals("null", ignoreCase = true)) {
                return@runCatching null
            }
            val cleaned = rawLyrics
                .replace(Regex("""^Paroles de la chanson .+ par .+\r?\n+""", RegexOption.IGNORE_CASE), "")
                .trim()
            val lines = cleaned.lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { LyricLine(timeMs = 0L, text = it) }
            if (lines.isEmpty()) null
            else LyricsResult(lines = lines, plainLyrics = cleaned, isSynced = false)
        }.getOrNull()
    }

    internal fun pickBestSearchMatch(
        array: JSONArray,
        durationSeconds: Long,
        targetArtist: String = "",
        targetTitle: String = "",
        allowLooseMatch: Boolean = true
    ): LyricsResult? {
        var bestResult: LyricsResult? = null
        var bestScore = Int.MIN_VALUE
        val normTargetArtist = normalizeMatchToken(targetArtist)
        val normPrimaryArtist = normalizeMatchToken(extractPrimaryArtist(targetArtist))
        val normTargetTitle = normalizeMatchToken(targetTitle)

        val limit = minOf(array.length(), 10)
        for (i in 0 until limit) {
            val item = array.optJSONObject(i) ?: continue
            val parsed = parseLyricsJson(item) ?: continue

            val itemArtist = normalizeMatchToken(item.optString("artistName"))
            val itemTitle = normalizeMatchToken(item.optString("trackName").ifBlank { item.optString("name") })

            val artistScore = when {
                normTargetArtist.isBlank() || itemArtist.isBlank() -> 0
                itemArtist == normTargetArtist || itemArtist == normPrimaryArtist -> 65
                itemArtist.contains(normPrimaryArtist) || normTargetArtist.contains(itemArtist) -> 45
                hasTokenOverlap(normTargetArtist, itemArtist) -> 25
                else -> -45
            }

            val titleScore = when {
                normTargetTitle.isBlank() || itemTitle.isBlank() -> 0
                itemTitle == normTargetTitle -> 35
                itemTitle.contains(normTargetTitle) || normTargetTitle.contains(itemTitle) -> 20
                hasTokenOverlap(normTargetTitle, itemTitle) -> 10
                else -> -25
            }

            val itemDuration = item.optDouble("duration", -1.0).toLong()
            val durationScore = if (durationSeconds > 0L && itemDuration > 0L) {
                val diff = abs(durationSeconds - itemDuration)
                when {
                    diff <= 4L -> 35
                    diff <= 14L -> 15
                    diff <= 28L -> 0
                    else -> -25
                }
            } else {
                0
            }

            val syncBonus = if (parsed.isSynced) 15 else 0
            val orderScore = limit - i
            val totalScore = artistScore + titleScore + durationScore + syncBonus + orderScore

            if (!allowLooseMatch && normTargetArtist.isNotBlank() && artistScore < 0 && durationScore <= 0) {
                continue
            }

            if (totalScore > bestScore) {
                bestScore = totalScore
                bestResult = parsed
            }
        }
        return bestResult
    }

    internal fun extractYouTubeLyricsBrowseId(nextJson: JSONObject): String? {
        val tabs = mutableListOf<JSONObject>()
        collectObjectsByKey(nextJson, "tabRenderer", tabs)
        for (tab in tabs) {
            val browseId = tab.optJSONObject("endpoint")
                ?.optJSONObject("browseEndpoint")
                ?.optString("browseId")
                ?.trim()
                .orEmpty()
            if (browseId.isBlank()) continue
            val title = tab.optString("title").trim()
            val isLyricsTitle = title.equals("Lyrics", ignoreCase = true) ||
                title.equals("Текст", ignoreCase = true) ||
                title.equals("Тексты", ignoreCase = true)
            if (browseId.startsWith("MPLYt") || isLyricsTitle) {
                return browseId
            }
        }
        // Secondary scan in case nested differently
        return findFirstStringByPrefix(nextJson, "browseId", "MPLYt")
    }

    internal fun parseYouTubeLyricsBrowseResponse(browseJson: JSONObject): LyricsResult? {
        // 1. Timed lyrics model (synced lines with timestamps)
        val timedData = findFirstObjectByKey(browseJson, "timedLyricsData")
        if (timedData != null) {
            val rawTimedLines = timedData.optJSONArray("timedLyricsLines")
                ?: timedData.optJSONArray("lyricsLines")
            if (rawTimedLines != null) {
                val syncedLines = mutableListOf<LyricLine>()
                for (i in 0 until rawTimedLines.length()) {
                    val obj = rawTimedLines.optJSONObject(i) ?: continue
                    val lineText = obj.optString("lyricLine").trim()
                        .ifBlank { readRunsText(obj.optJSONObject("text")) }
                    if (lineText.isBlank()) continue
                    val cueRange = obj.optJSONObject("cueRange")
                    val startMs = cueRange?.optString("startTimeMilliseconds")?.toLongOrNull()
                        ?: obj.optLong("startTimeMs", -1L)
                    if (startMs >= 0L) {
                        syncedLines += LyricLine(timeMs = startMs, text = lineText)
                    }
                }
                if (syncedLines.isNotEmpty()) {
                    val sorted = syncedLines.sortedBy { it.timeMs }
                    return LyricsResult(
                        lines = sorted,
                        plainLyrics = sorted.joinToString("\n") { it.text },
                        isSynced = true
                    )
                }
            }
        }

        // 2. Music description shelf (standard YouTube Music lyrics tab)
        val shelves = mutableListOf<JSONObject>()
        collectObjectsByKey(browseJson, "musicDescriptionShelfRenderer", shelves)
        collectObjectsByKey(browseJson, "descriptionShelfRenderer", shelves)
        for (shelf in shelves) {
            val rawText = readRunsText(shelf.optJSONObject("description")).trim()
            if (rawText.length >= 12 && !isUnavailableYouTubeLyricsNotice(rawText)) {
                val lines = rawText.lines()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .map { LyricLine(timeMs = 0L, text = it) }
                if (lines.size >= 2) {
                    return LyricsResult(
                        lines = lines,
                        plainLyrics = rawText,
                        isSynced = false
                    )
                }
            }
        }
        return null
    }

    private fun isUnavailableYouTubeLyricsNotice(text: String): Boolean {
        val lower = text.lowercase()
        return lower.contains("lyrics aren't available") ||
            lower.contains("текст песни недоступен") ||
            lower.contains("текст отсутствует")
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

    private fun looksLikeChannelOrLabel(artist: String): Boolean {
        val lower = artist.trim().lowercase()
        return lower.contains("records") ||
            lower.contains("music") ||
            lower.contains("tv") ||
            lower.contains("media") ||
            lower.contains("label") ||
            lower.contains("studio") ||
            lower.contains("prod") ||
            lower.contains("sound") ||
            lower == "agugai" ||
            lower == "zhuldyz tv" ||
            lower == "gakku tv" ||
            lower == "black star"
    }

    private fun isVersionOrMixSuffix(text: String): Boolean {
        val lower = text.trim().lowercase()
        return VERSION_SUFFIX_KEYWORDS.any { kw ->
            lower == kw || lower.startsWith("$kw ") || lower.endsWith(" $kw") || lower.contains(kw)
        }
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
        return runCatching {
            lyricsHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) null else JSONObject(body)
            }
        }.getOrNull()
    }

    private fun fetchJsonArray(url: String): JSONArray? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "SonoraMusicPlayer/1.0")
            .build()
        return runCatching {
            lyricsHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) null else JSONArray(body)
            }
        }.getOrNull()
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
            if (fallbackLines.isNotEmpty()) {
                return LyricsResult(
                    lines = fallbackLines,
                    plainLyrics = plainRaw,
                    isSynced = false
                )
            }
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
            .replace(Regex("""#\S+"""), "")
            .replace(NOISE_PARENS_REGEX, "")
            .replace(NOISE_BRACKETS_REGEX, "")
            .replace(FEAT_PARENS_REGEX, "")
            .replace(Regex("""\s+(?:ft\.?|feat\.?|featuring)\s+.*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*[-–|]\s*(?:official|lyrics|lyric|audio|video|клип|текст|премьера).*""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*\|\s*.*$"""), "")
            .trim()
            .removeSurrounding("\"", "\"")
            .removeSurrounding("«", "»")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
    }

    internal fun stripVersionSuffixes(cleanTitle: String): String {
        return cleanTitle
            .replace(VERSION_PARENS_REGEX, "")
            .replace(VERSION_BRACKETS_REGEX, "")
            .replace(VERSION_DASH_SUFFIX_REGEX, "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
    }

    internal fun cleanArtistQuery(rawArtist: String): String {
        return rawArtist
            .replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""VEVO$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*Official$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
    }

    internal fun extractPrimaryArtist(artist: String): String {
        val cleaned = cleanArtistQuery(artist)
        if (cleaned.isBlank()) return ""
        return cleaned
            .split(MULTI_ARTIST_SPLIT_REGEX)
            .firstOrNull()
            ?.trim()
            .orEmpty()
    }

    private fun normalizeMatchToken(value: String): String {
        return normalizeCyrillicForSearch(value)
            .lowercase()
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
    }

    private fun hasTokenOverlap(a: String, b: String): Boolean {
        val tokensA = a.split(' ').filter { it.length >= 2 }.toSet()
        val tokensB = b.split(' ').filter { it.length >= 2 }.toSet()
        if (tokensA.isEmpty() || tokensB.isEmpty()) return false
        return tokensA.intersect(tokensB).isNotEmpty()
    }

    private fun isLikelyYouTubeVideoId(videoId: String?): Boolean {
        val clean = videoId?.trim().orEmpty()
        return clean.length == 11 && clean.all { it.isLetterOrDigit() || it == '_' || it == '-' }
    }

    private fun readRunsText(obj: JSONObject?): String {
        if (obj == null) return ""
        obj.optString("simpleText").takeIf { it.isNotBlank() && it != "null" }?.let { return it }
        val runs = obj.optJSONArray("runs") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until runs.length()) {
            val run = runs.optJSONObject(i) ?: continue
            if (!run.isNull("text")) {
                sb.append(run.optString("text", ""))
            }
        }
        return sb.toString()
    }

    private fun findFirstObjectByKey(node: Any?, targetKey: String, depth: Int = 0): JSONObject? {
        if (depth > 35) return null
        when (node) {
            is JSONObject -> {
                node.optJSONObject(targetKey)?.let { return it }
                val keys = node.keys()
                while (keys.hasNext()) {
                    findFirstObjectByKey(node.opt(keys.next()), targetKey, depth + 1)?.let { return it }
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    findFirstObjectByKey(node.opt(i), targetKey, depth + 1)?.let { return it }
                }
            }
        }
        return null
    }

    private fun findFirstStringByPrefix(node: Any?, targetKey: String, prefix: String, depth: Int = 0): String? {
        if (depth > 35) return null
        when (node) {
            is JSONObject -> {
                val direct = node.optString(targetKey).trim()
                if (direct.startsWith(prefix)) return direct
                val keys = node.keys()
                while (keys.hasNext()) {
                    findFirstStringByPrefix(node.opt(keys.next()), targetKey, prefix, depth + 1)?.let { return it }
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    findFirstStringByPrefix(node.opt(i), targetKey, prefix, depth + 1)?.let { return it }
                }
            }
        }
        return null
    }

    private fun collectObjectsByKey(
        node: Any?,
        targetKey: String,
        output: MutableList<JSONObject>,
        depth: Int = 0
    ) {
        if (depth > 35) return
        when (node) {
            is JSONObject -> {
                node.optJSONObject(targetKey)?.let { output.add(it) }
                val keys = node.keys()
                while (keys.hasNext()) {
                    collectObjectsByKey(node.opt(keys.next()), targetKey, output, depth + 1)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    collectObjectsByKey(node.opt(i), targetKey, output, depth + 1)
                }
            }
        }
    }

    private companion object {
        const val MAX_CACHE_SIZE = 50
        const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"

        val ARTIST_TITLE_SPLIT_REGEX = Regex("""\s+[-–—]\s+""")
        val MULTI_ARTIST_SPLIT_REGEX = Regex("""\s*(?:,|&|\bx\b|\bfeat\.?\b|\bft\.?\b|•|/)\s*""", RegexOption.IGNORE_CASE)

        val NOISE_PARENS_REGEX = Regex(
            """\s*\((?:official|lyrics?|audio|video|hd|4k|visualizer|music\s+video|премьера|клип|текст|музыкальный\s+клип|cover|кавер)[^)]*\)""",
            RegexOption.IGNORE_CASE
        )
        val NOISE_BRACKETS_REGEX = Regex(
            """\s*\[(?:official|lyrics?|audio|video|hd|4k|visualizer|music\s+video|премьера|клип|текст|cover)[^]]*]""",
            RegexOption.IGNORE_CASE
        )
        val FEAT_PARENS_REGEX = Regex(
            """\s*[(\[]\s*(?:feat\.?|ft\.?|featuring|при\s+уч\.?)\s+[^)\]]+[)\]]""",
            RegexOption.IGNORE_CASE
        )
        val VERSION_PARENS_REGEX = Regex(
            """\s*\((?:slowed|sped\s*up|nightcore|reverb|bass\s*boost(?:ed)?|acoustic|live|remix|radio\s*edit|extended|instrumental|prod\.?)[^)]*\)""",
            RegexOption.IGNORE_CASE
        )
        val VERSION_BRACKETS_REGEX = Regex(
            """\s*\[(?:slowed|sped\s*up|nightcore|reverb|bass\s*boost(?:ed)?|acoustic|live|remix|radio\s*edit|extended|instrumental|prod\.?)[^]]*]""",
            RegexOption.IGNORE_CASE
        )
        val VERSION_DASH_SUFFIX_REGEX = Regex(
            """\s+[-–—]\s+(?:slowed|sped\s*up|nightcore|reverb|bass\s*boost(?:ed)?|acoustic|live|remix|radio\s*edit|extended|instrumental|cover|версия|ремикс).*$""",
            RegexOption.IGNORE_CASE
        )
        val VERSION_SUFFIX_KEYWORDS = listOf(
            "remix", "radio edit", "slowed", "sped up", "reverb", "nightcore",
            "acoustic", "live", "instrumental", "extended", "club mix",
            "bass boosted", "версия", "ремикс", "кавер"
        )
    }
}
