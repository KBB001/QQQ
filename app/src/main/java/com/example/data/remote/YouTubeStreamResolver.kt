package com.example.data.remote

import com.example.data.repository.YouTubeAccountStore
import com.example.domain.model.AudioQuality
import com.example.domain.model.StreamCandidate
import com.example.domain.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.net.URLDecoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

internal class YouTubeStreamResolver(
    okHttpClient: OkHttpClient,
    private val accountStore: YouTubeAccountStore? = null,
    private val youTubeMusicAccountApi: YouTubeMusicAccountApi? = null,
    private val trackMapper: (StreamInfoItem) -> Track?,
    private val onRelatedDiscovered: (String, List<Track>) -> Unit
) {
    private val youtubeService = ServiceList.YouTube
    private val fastHttpClient: OkHttpClient = okHttpClient.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .callTimeout(9, TimeUnit.SECONDS)
        .build()

    suspend fun resolveCandidates(
        videoId: String,
        audioQuality: AudioQuality
    ): Result<List<StreamCandidate>> = withContext(Dispatchers.IO) {
        val primaryErrorRef = AtomicReference<Exception?>(null)

        // Tier 1: Authenticated account stream + NewPipe extractor (saves battery & avoids rate limits)
        val tierOneCandidates = coroutineScope {
            val newPipeDeferred = async {
                withTimeoutOrNull(PRIMARY_TIMEOUT_MS) {
                    try {
                        val watchUrl = "https://www.youtube.com/watch?v=$videoId"
                        val streamInfo = StreamInfo.getInfo(youtubeService, watchUrl)
                        val related = streamInfo.relatedItems
                            .orEmpty()
                            .filterIsInstance<StreamInfoItem>()
                            .filter {
                                it.streamType == StreamType.VIDEO_STREAM ||
                                    it.streamType == StreamType.AUDIO_STREAM
                            }
                            .mapNotNull(trackMapper)
                            .distinctBy { it.id }
                        if (related.isNotEmpty()) {
                            onRelatedDiscovered(videoId, related)
                        }
                        extractNewPipeCandidates(streamInfo.audioStreams.orEmpty())
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        primaryErrorRef.compareAndSet(null, e)
                        emptyList()
                    }
                }.orEmpty()
            }

            val accountDeferred = async {
                withTimeoutOrNull(PRIMARY_TIMEOUT_MS) {
                    val activeAccount = accountStore?.getActiveAccountSnapshot()
                    if (activeAccount != null && youTubeMusicAccountApi != null) {
                        runCatching {
                            youTubeMusicAccountApi.resolveAuthenticatedStreamCandidates(
                                account = activeAccount,
                                videoId = videoId,
                                audioQuality = audioQuality
                            )
                        }.getOrDefault(emptyList())
                    } else {
                        emptyList()
                    }
                }.orEmpty()
            }

            buildList {
                addAll(accountDeferred.await())
                addAll(newPipeDeferred.await())
            }
        }

        val rankedTierOne = rankCandidates(tierOneCandidates, audioQuality)
        if (rankedTierOne.isNotEmpty()) {
            return@withContext Result.success(rankedTierOne)
        }

        // Tier 2: InnerTube player clients only when primary extraction returned nothing
        val innerTubeCandidates = coroutineScope {
            INNERTUBE_CLIENTS.map { client ->
                async {
                    withTimeoutOrNull(PRIMARY_TIMEOUT_MS) {
                        fetchViaInnerTubeClient(videoId, client)
                    }.orEmpty()
                }
            }.awaitAll().flatten()
        }

        val rankedInnerTube = rankCandidates(innerTubeCandidates, audioQuality)
        if (rankedInnerTube.isNotEmpty()) {
            return@withContext Result.success(rankedInnerTube)
        }

        // Tier 3: Fast parallel fallback across community mirrors only if all YouTube endpoints failed
        val mirrorCandidates = coroutineScope {
            val pipedJobs = PIPED_INSTANCES.map { baseUrl ->
                async {
                    withTimeoutOrNull(MIRROR_TIMEOUT_MS) {
                        fetchViaPipedInstance(baseUrl, videoId)
                    }.orEmpty()
                }
            }
            val invidiousJobs = INVIDIOUS_INSTANCES.map { baseUrl ->
                async {
                    withTimeoutOrNull(MIRROR_TIMEOUT_MS) {
                        fetchViaInvidiousInstance(baseUrl, videoId)
                    }.orEmpty()
                }
            }
            (pipedJobs + invidiousJobs).awaitAll().flatten()
        }

        val rankedMirrors = rankCandidates(mirrorCandidates, audioQuality)
        if (rankedMirrors.isNotEmpty()) {
            return@withContext Result.success(rankedMirrors)
        }

        val primaryError = primaryErrorRef.get()
        val rawMessage = primaryError?.message.orEmpty()
        val friendlyError = if (
            rawMessage.contains("LOGIN_REQUIRED", ignoreCase = true) ||
            rawMessage.contains("not a bot", ignoreCase = true)
        ) {
            IllegalStateException(
                "YouTube ограничил анонимное воспроизведение для этого IP. Войдите в аккаунт, смените сеть или скачайте трек."
            )
        } else {
            primaryError ?: IllegalStateException("Не удалось найти доступный аудиопоток")
        }
        Result.failure(friendlyError)
    }

    private fun extractNewPipeCandidates(streams: List<AudioStream>): List<StreamCandidate> {
        val progressive = streams.filter { stream ->
            stream.isUrl &&
                stream.content.orEmpty().startsWith("https://", ignoreCase = true) &&
                stream.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP
        }
        val selected = progressive.ifEmpty {
            streams.filter { it.isUrl && it.content.orEmpty().startsWith("https://", ignoreCase = true) }
        }
        return selected.map { stream ->
            val mime = when (stream.format) {
                MediaFormat.M4A -> "audio/mp4"
                MediaFormat.WEBMA_OPUS -> "audio/webm; codecs=\"opus\""
                MediaFormat.WEBMA -> "audio/webm"
                MediaFormat.MP3 -> "audio/mpeg"
                else -> "audio/mp4"
            }
            val bps = (stream.averageBitrate.takeIf { it > 0 }?.toLong()?.times(1000L))
                ?: stream.bitrate.toLong().coerceAtLeast(0L)
            StreamCandidate(
                url = stream.content,
                mimeType = mime,
                bitrateBps = bps,
                source = "newpipe"
            )
        }
    }

    private fun fetchViaInnerTubeClient(
        videoId: String,
        client: InnerTubeClient
    ): List<StreamCandidate> = runCatching {
        val bodyJson = JSONObject().apply {
            put("videoId", videoId)
            put(
                "context",
                JSONObject().put(
                    "client",
                    JSONObject().apply {
                        put("clientName", client.clientName)
                        put("clientVersion", client.clientVersion)
                        put("osName", client.osName)
                        put("osVersion", client.osVersion)
                        put("hl", "en")
                        put("gl", "US")
                    }
                )
            )
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }.toString()

        val request = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .header("User-Agent", client.userAgent)
            .header("Content-Type", "application/json")
            .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        fastHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use emptyList()
            val raw = response.body?.string().orEmpty()
            if (raw.isBlank()) return@use emptyList()
            val json = JSONObject(raw)
            val playability = json.optJSONObject("playabilityStatus")?.optString("status")
            if (playability != "OK") return@use emptyList()
            val adaptive = json.optJSONObject("streamingData")
                ?.optJSONArray("adaptiveFormats") ?: return@use emptyList()
            collectJsonCandidates(
                array = adaptive,
                mimeKey = "mimeType",
                source = "innertube_${client.clientName.lowercase()}"
            )
        }
    }.getOrDefault(emptyList())

    private fun fetchViaPipedInstance(baseUrl: String, videoId: String): List<StreamCandidate> =
        runCatching {
            val request = Request.Builder()
                .url("$baseUrl/streams/$videoId")
                .header("Accept", "application/json")
                .build()
            fastHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use emptyList()
                val raw = response.body?.string().orEmpty()
                if (raw.isBlank()) return@use emptyList()
                val json = JSONObject(raw)
                val audioStreams = json.optJSONArray("audioStreams") ?: return@use emptyList()
                collectJsonCandidates(
                    array = audioStreams,
                    mimeKey = "mimeType",
                    source = "piped",
                    requireAudioPrefix = false
                )
            }
        }.getOrDefault(emptyList())

    private fun fetchViaInvidiousInstance(baseUrl: String, videoId: String): List<StreamCandidate> =
        runCatching {
            val request = Request.Builder()
                .url("$baseUrl/api/v1/videos/$videoId")
                .header("Accept", "application/json")
                .build()
            fastHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use emptyList()
                val raw = response.body?.string().orEmpty()
                if (raw.isBlank()) return@use emptyList()
                val json = JSONObject(raw)
                val adaptive = json.optJSONArray("adaptiveFormats") ?: return@use emptyList()
                collectJsonCandidates(
                    array = adaptive,
                    mimeKey = "type",
                    source = "invidious"
                )
            }
        }.getOrDefault(emptyList())

    private data class InnerTubeClient(
        val clientName: String,
        val clientVersion: String,
        val userAgent: String,
        val osName: String,
        val osVersion: String
    )

    companion object {
        private const val PRIMARY_TIMEOUT_MS = 8_500L
        private const val MIRROR_TIMEOUT_MS = 4_500L
        private const val MAX_RETURNED_CANDIDATES = 6
        private const val STREAM_EXPIRY_SAFETY_MARGIN_SECONDS = 90L
        private val EXPIRE_PARAM_REGEX = Regex("[?&]expire=(\\d+)", RegexOption.IGNORE_CASE)

        internal fun isStreamUrlExpired(
            url: String,
            nowSeconds: Long = System.currentTimeMillis() / 1000L
        ): Boolean {
            val match = EXPIRE_PARAM_REGEX.find(url) ?: return false
            val expireAtSeconds = match.groupValues.getOrNull(1)?.toLongOrNull() ?: return false
            return nowSeconds + STREAM_EXPIRY_SAFETY_MARGIN_SECONDS >= expireAtSeconds
        }

        private val INNERTUBE_CLIENTS = listOf(
            InnerTubeClient(
                clientName = "ANDROID_VR",
                clientVersion = "1.60.19",
                userAgent = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                osName = "Android",
                osVersion = "12L"
            ),
            InnerTubeClient(
                clientName = "IOS",
                clientVersion = "20.10.4",
                userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
                osName = "iOS",
                osVersion = "18.3.2"
            ),
            InnerTubeClient(
                clientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
                clientVersion = "2.0",
                userAgent = "Mozilla/5.0 (SMART-TV; Linux; Tizen 7.0) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 TV Safari/537.36",
                osName = "Tizen",
                osVersion = "7.0"
            )
        )

        private val PIPED_INSTANCES = listOf(
            "https://pipedapi.kavin.rocks",
            "https://api.piped.private.coffee"
        )

        private val INVIDIOUS_INSTANCES = listOf(
            "https://inv.nadeko.net",
            "https://yewtu.be"
        )

        internal fun collectJsonCandidates(
            array: JSONArray,
            mimeKey: String,
            source: String,
            requireAudioPrefix: Boolean = true
        ): List<StreamCandidate> {
            val result = mutableListOf<StreamCandidate>()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val mime = item.optString(mimeKey)
                if (requireAudioPrefix && !mime.startsWith("audio/")) continue
                val directUrl = item.optString("url").trim()
                val resolvedUrl = if (directUrl.startsWith("https://", ignoreCase = true)) {
                    directUrl
                } else {
                    val cipherRaw = item.optString("signatureCipher")
                        .ifBlank { item.optString("cipher") }
                    extractDirectUrlFromCipher(cipherRaw) ?: ""
                }
                if (!resolvedUrl.startsWith("https://", ignoreCase = true)) continue
                val bitrate = item.optLong("bitrate", item.optString("bitrate").toLongOrNull() ?: 0L)
                result += StreamCandidate(
                    url = resolvedUrl,
                    mimeType = mime,
                    bitrateBps = bitrate,
                    source = source
                )
            }
            return result
        }

        /**
         * Extracts usable direct HTTPS URL from a `signatureCipher` query string only if no
         * external JS obfuscated `s` signature deciphering is needed (e.g. direct `sig` param or
         * unsigned playback URLs), preventing broken un-deciphered URLs from failing playback.
         */
        internal fun extractDirectUrlFromCipher(cipherRaw: String): String? {
            if (cipherRaw.isBlank()) return null
            val params = cipherRaw.split('&')
                .mapNotNull { part ->
                    val idx = part.indexOf('=')
                    if (idx <= 0) null else {
                        val k = URLDecoder.decode(part.substring(0, idx), "UTF-8")
                        val v = URLDecoder.decode(part.substring(idx + 1), "UTF-8")
                        k to v
                    }
                }
                .toMap()
            val baseUrl = params["url"]?.trim()?.takeIf { it.startsWith("https://", ignoreCase = true) }
                ?: return null
            // If obfuscated 's' is present without JS decipherer, skip so ExoPlayer won't hit 403
            if (!params["s"].isNullOrBlank()) return null
            val explicitSig = params["sig"]?.trim()
            val sp = params["sp"]?.trim().orEmpty().ifBlank { "signature" }
            return if (!explicitSig.isNullOrBlank()) {
                val separator = if ('?' in baseUrl) "&" else "?"
                "$baseUrl$separator$sp=$explicitSig"
            } else {
                baseUrl
            }
        }

        internal fun rankCandidates(
            rawCandidates: List<StreamCandidate>,
            audioQuality: AudioQuality
        ): List<StreamCandidate> {
            val valid = rawCandidates
                .filter { it.url.startsWith("https://", ignoreCase = true) }
                .distinctBy { it.url }
            if (valid.isEmpty()) return emptyList()

            val maxBitrateBps = audioQuality.maxBitrateKbps.toLong() * 1000L
            val sorted = valid.sortedByDescending { candidate ->
                val qualityFitBonus = if (candidate.bitrateBps in 1L..maxBitrateBps) 10_000_000L else 0L
                val formatBonus = when {
                    candidate.mimeType.contains("mp4", ignoreCase = true) -> 2_000_000L
                    candidate.mimeType.contains("opus", ignoreCase = true) -> 1_500_000L
                    candidate.mimeType.contains("webm", ignoreCase = true) -> 1_000_000L
                    else -> 500_000L
                }
                val sourceBonus = when {
                    candidate.source == "account" -> 300_000L
                    candidate.source == "newpipe" -> 250_000L
                    candidate.source.contains("android_vr") -> 200_000L
                    candidate.source.contains("ios") -> 150_000L
                    else -> 0L
                }
                qualityFitBonus + formatBonus + sourceBonus + candidate.bitrateBps
            }

            // Pick diverse sources first so failover tries a different client/CDN if primary fails
            val primaryBySource = sorted.distinctBy { it.source }
            val combined = (primaryBySource + sorted).distinctBy { it.url }
            return combined.take(MAX_RETURNED_CANDIDATES)
        }
    }
}
