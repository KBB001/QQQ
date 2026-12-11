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
    private val activePrefetchIds = ConcurrentHashMap.newKeySet<String>()
    private val prefetchedTrackIds = ConcurrentHashMap.newKeySet<String>()

    /**
     * Keys cached audio spans by `DataSpec.key` (set to `track.id` via `MediaItem.customCacheKey`
     * or prefetch `DataSpec.setKey`), keeping cached audio usable even after signed CDN URLs rotate.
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
        if (trackId.isBlank()) return false
        return runCatching {
            simpleCache.getCachedBytes(trackId, 0L, MIN_CACHE_HIT_BYTES) >= MIN_CACHE_HIT_BYTES
        }.getOrDefault(false)
    }

    /**
     * Prefetches the opening audio segment of [streamUrl] into [simpleCache] under [trackId].
     */
    suspend fun prefetchTrackSegment(
        trackId: String,
        streamUrl: String,
        maxBytes: Long = DEFAULT_PREFETCH_BYTES
    ) = withContext(Dispatchers.IO) {
        if (trackId.isBlank() || streamUrl.isBlank()) return@withContext
        if (!streamUrl.startsWith("https://", ignoreCase = true)) {
            securityStatusTracker?.recordBlockedInsecureConnection(streamUrl)
            return@withContext
        }
        if (trackId in prefetchedTrackIds && hasCachedAudio(trackId)) return@withContext
        if (!activePrefetchIds.add(trackId)) return@withContext

        try {
            val cacheDataSource = CacheDataSource.Factory()
                .setCache(simpleCache)
                .setCacheKeyFactory(stableTrackCacheKeyFactory)
                .setUpstreamDataSourceFactory(buildHttpUpstreamFactory())
                .createDataSource()

            val dataSpec = DataSpec.Builder()
                .setUri(streamUrl)
                .setKey(trackId)
                .setPosition(0L)
                .setLength(maxBytes.coerceAtLeast(256L * 1024L))
                .build()

            val writer = CacheWriter(cacheDataSource, dataSpec, null, null)
            writer.cache()
            prefetchedTrackIds.add(trackId)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            // Best-effort prefetch; playback will stream directly if prefetch fails
        } finally {
            activePrefetchIds.remove(trackId)
        }
    }

    suspend fun getCacheSizeBytes(): Long = withContext(Dispatchers.IO) {
        simpleCache.cacheSpace
    }

    suspend fun clearCache() = withContext(Dispatchers.IO) {
        prefetchedTrackIds.clear()
        simpleCache.keys.toList().forEach { key ->
            runCatching { simpleCache.removeResource(key) }
        }
    }

    private companion object {
        const val MAX_CACHE_BYTES = 256L * 1024L * 1024L
        const val DEFAULT_PREFETCH_BYTES = 1_250_000L
        const val MIN_CACHE_HIT_BYTES = 32L * 1024L
    }
}
