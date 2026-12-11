package com.example.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import com.example.core.security.SecurityStatusTracker
import com.example.domain.model.AudioQuality
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(UnstableApi::class)
@Singleton
class AudioCacheProvider @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val securityStatusTracker: SecurityStatusTracker? = null
) {
    private val cacheDir = File(context.cacheDir, "sonora_audio_cache").apply { mkdirs() }
    private val databaseProvider by lazy { StandaloneDatabaseProvider(context) }
    private val activePrefetchKeys = ConcurrentHashMap.newKeySet<String>()
    private val prefetchedCacheKeys = ConcurrentHashMap.newKeySet<String>()

    /**
     * Keys cached audio spans by `DataSpec.key` (set via `MediaItem.customCacheKey`
     * or prefetch `DataSpec.setKey`), isolating cached audio by track, quality, and container format
     * while remaining resilient when signed CDN URLs rotate.
     */
    private val stableTrackCacheKeyFactory = CacheKeyFactory { dataSpec ->
        dataSpec.key?.takeIf { it.isNotBlank() } ?: dataSpec.uri.toString()
    }

    val simpleCache: SimpleCache by lazy {
        SimpleCache(
            cacheDir,
            LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES),
            databaseProvider
        )
    }

    private fun buildHttpUpstreamFactory(): DataSource.Factory {
        val httpFactory = OkHttpDataSource.Factory(
            baseClient = okHttpClient,
            securityStatusTracker = securityStatusTracker
        )
        return DefaultDataSource.Factory(context, httpFactory)
    }

    fun buildCacheDataSourceFactory(): DataSource.Factory {
        return CacheDataSource.Factory()
            .setCache(simpleCache)
            .setCacheKeyFactory(stableTrackCacheKeyFactory)
            .setUpstreamDataSourceFactory(buildHttpUpstreamFactory())
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    fun hasCachedAudio(trackId: String): Boolean {
        val cleanId = trackId.trim()
        if (cleanId.isBlank()) return false
        return runCatching {
            val prefix = "$cleanId:"
            simpleCache.keys.any { key ->
                (key == cleanId || key.startsWith(prefix)) &&
                    simpleCache.getCachedBytes(key, 0L, MIN_CACHE_HIT_BYTES) >= MIN_CACHE_HIT_BYTES
            }
        }.getOrDefault(false)
    }

    fun hasCachedAudio(trackId: String, audioQuality: AudioQuality): Boolean {
        val cleanId = trackId.trim()
        if (cleanId.isBlank()) return false
        return runCatching {
            val prefix = "$cleanId:${audioQuality.name}:"
            simpleCache.keys.any { key ->
                key.startsWith(prefix) &&
                    simpleCache.getCachedBytes(key, 0L, MIN_CACHE_HIT_BYTES) >= MIN_CACHE_HIT_BYTES
            }
        }.getOrDefault(false)
    }

    fun hasCachedAudioForKey(cacheKey: String): Boolean {
        val cleanKey = cacheKey.trim()
        if (cleanKey.isBlank()) return false
        return runCatching {
            simpleCache.getCachedBytes(cleanKey, 0L, MIN_CACHE_HIT_BYTES) >= MIN_CACHE_HIT_BYTES
        }.getOrDefault(false)
    }

    /**
     * Prefetches the opening audio segment of [streamUrl] into [simpleCache] under a key
     * scoped to [trackId], [audioQuality], and container format.
     */
    suspend fun prefetchTrackSegment(
        trackId: String,
        streamUrl: String,
        audioQuality: AudioQuality = AudioQuality.HIGH,
        mimeType: String = "",
        maxBytes: Long = DEFAULT_PREFETCH_BYTES
    ) = withContext(Dispatchers.IO) {
        if (trackId.isBlank() || streamUrl.isBlank()) return@withContext
        if (!streamUrl.startsWith("https://", ignoreCase = true)) {
            securityStatusTracker?.recordBlockedInsecureConnection(streamUrl)
            return@withContext
        }
        val cacheKey = buildCacheKey(
            trackId = trackId,
            audioQuality = audioQuality,
            mimeType = mimeType,
            streamUrl = streamUrl
        )
        if (cacheKey in prefetchedCacheKeys && hasCachedAudioForKey(cacheKey)) return@withContext
        if (!activePrefetchKeys.add(cacheKey)) return@withContext

        try {
            val cacheDataSource = CacheDataSource.Factory()
                .setCache(simpleCache)
                .setCacheKeyFactory(stableTrackCacheKeyFactory)
                .setUpstreamDataSourceFactory(buildHttpUpstreamFactory())
                .createDataSource()

            val dataSpec = DataSpec.Builder()
                .setUri(streamUrl)
                .setKey(cacheKey)
                .setPosition(0L)
                .setLength(maxBytes.coerceAtLeast(256L * 1024L))
                .build()

            val writer = CacheWriter(cacheDataSource, dataSpec, null, null)
            writer.cache()
            if (hasCachedAudioForKey(cacheKey)) {
                prefetchedCacheKeys.add(cacheKey)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            // Remove tiny/corrupt header fragments if prefetch aborted early
            runCatching {
                if (simpleCache.getCachedBytes(cacheKey, 0L, MIN_CACHE_HIT_BYTES) < MIN_CACHE_HIT_BYTES) {
                    simpleCache.removeResource(cacheKey)
                }
            }
        } finally {
            activePrefetchKeys.remove(cacheKey)
        }
    }

    suspend fun removeCacheKey(cacheKey: String) = withContext(Dispatchers.IO) {
        val cleanKey = cacheKey.trim()
        if (cleanKey.isBlank()) return@withContext
        prefetchedCacheKeys.remove(cleanKey)
        runCatching { simpleCache.removeResource(cleanKey) }
        Unit
    }

    suspend fun removeTrackCaches(trackId: String) = withContext(Dispatchers.IO) {
        val cleanId = trackId.trim()
        if (cleanId.isBlank()) return@withContext
        val prefix = "$cleanId:"
        prefetchedCacheKeys.removeIf { it == cleanId || it.startsWith(prefix) }
        runCatching {
            simpleCache.keys
                .filter { it == cleanId || it.startsWith(prefix) }
                .forEach { key ->
                    runCatching { simpleCache.removeResource(key) }
                }
        }
        Unit
    }

    suspend fun getCacheSizeBytes(): Long = withContext(Dispatchers.IO) {
        simpleCache.cacheSpace
    }

    suspend fun clearCache() = withContext(Dispatchers.IO) {
        prefetchedCacheKeys.clear()
        simpleCache.keys.toList().forEach { key ->
            runCatching { simpleCache.removeResource(key) }
        }
    }

    companion object {
        const val MAX_CACHE_BYTES = 256L * 1024L * 1024L
        const val DEFAULT_PREFETCH_BYTES = 1_250_000L
        const val MIN_CACHE_HIT_BYTES = 32L * 1024L

        fun resolveFormatFamily(mimeType: String = "", streamUrl: String = ""): String {
            val combined = "$mimeType $streamUrl".lowercase()
            return when {
                combined.contains("webm") || combined.contains("opus") -> "webm"
                combined.contains("ogg") || combined.contains("vorbis") -> "ogg"
                combined.contains("mpeg") || combined.contains("mp3") -> "mp3"
                else -> "mp4"
            }
        }

        fun buildCacheKey(
            trackId: String,
            audioQuality: AudioQuality,
            mimeType: String = "",
            streamUrl: String = ""
        ): String {
            val cleanId = trackId.trim()
            if (cleanId.isBlank()) return ""
            val formatFamily = resolveFormatFamily(mimeType = mimeType, streamUrl = streamUrl)
            return "$cleanId:${audioQuality.name}:$formatFamily"
        }
    }
}
