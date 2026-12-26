package com.example.data.remote

import com.example.core.common.NetworkMonitor
import com.example.data.repository.YouTubeAccountStore
import com.example.domain.model.AudioQuality
import com.example.domain.model.StreamCandidate
import com.example.domain.model.Track
import com.example.domain.model.YouTubeArtistSummary
import com.example.domain.model.YouTubePlaylistSummary
import com.example.domain.repository.YouTubeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class YouTubeRepositoryImpl @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val networkMonitor: NetworkMonitor? = null,
    private val accountStore: YouTubeAccountStore? = null,
    private val youTubeMusicAccountApi: YouTubeMusicAccountApi? = null
) : YouTubeRepository {

    constructor(okHttpClient: OkHttpClient) : this(okHttpClient, null, null, null)

    private val youtubeService = ServiceList.YouTube
    private val searchTracksCache = TtlLruCache<String, List<Track>>(maxEntries = 30, ttlMs = SEARCH_CACHE_TTL_MS)
    private val searchPlaylistsCache = TtlLruCache<String, List<YouTubePlaylistSummary>>(maxEntries = 20, ttlMs = SEARCH_CACHE_TTL_MS)
    private val searchArtistsCache = TtlLruCache<String, List<YouTubeArtistSummary>>(maxEntries = 20, ttlMs = SEARCH_CACHE_TTL_MS)
    private val suggestionsCache = TtlLruCache<String, List<String>>(maxEntries = 60, ttlMs = SUGGESTIONS_CACHE_TTL_MS)
    private val playlistCache = TtlLruCache<String, Pair<String, List<Track>>>(maxEntries = 20, ttlMs = SEARCH_CACHE_TTL_MS)
    private val artistTracksCache = TtlLruCache<String, List<Track>>(maxEntries = 20, ttlMs = SEARCH_CACHE_TTL_MS)
    private val relatedTracksCache = TtlLruCache<String, List<Track>>(maxEntries = 32, ttlMs = RELATED_CACHE_TTL_MS)
    private val streamCandidatesCache = TtlLruCache<String, List<StreamCandidate>>(maxEntries = 64, ttlMs = STREAM_URL_TTL_MS)
    private val inFlightStreams = ConcurrentHashMap<String, CompletableDeferred<Result<List<StreamCandidate>>>>()

    private val streamResolver by lazy {
        YouTubeStreamResolver(
            okHttpClient = okHttpClient,
            accountStore = accountStore,
            youTubeMusicAccountApi = youTubeMusicAccountApi,
            trackMapper = { it.toTrackOrNull() },
            onRelatedDiscovered = { vid, related -> relatedTracksCache.put(vid, related) }
        )
    }

    private fun isOffline(): Boolean = networkMonitor?.isOnline?.value == false

    override suspend fun searchTracks(query: String): Result<List<Track>> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) {
                return@withContext Result.success(emptyList())
            }
            val cacheKey = trimmed.lowercase()
            searchTracksCache.get(cacheKey)?.let { cached ->
                return@withContext Result.success(cached)
            }
            if (isOffline()) {
                return@withContext Result.failure(IOException("Нет подключения к интернету"))
            }
            try {
                val queryHandler = youtubeService.searchQHFactory.fromQuery(trimmed)
                val searchInfo = SearchInfo.getInfo(youtubeService, queryHandler)
                val tracks = searchInfo.relatedItems
                    .orEmpty()
                    .filterIsInstance<StreamInfoItem>()
                    .filter {
                        it.streamType == StreamType.VIDEO_STREAM ||
                            it.streamType == StreamType.AUDIO_STREAM
                    }
                    .mapNotNull { it.toTrackOrNull() }
                    .distinctBy { it.id }
                searchTracksCache.put(cacheKey, tracks)
                Result.success(tracks)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    override suspend fun searchPlaylists(query: String): Result<List<YouTubePlaylistSummary>> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return@withContext Result.success(emptyList())
            val cacheKey = trimmed.lowercase()
            searchPlaylistsCache.get(cacheKey)?.let { cached ->
                return@withContext Result.success(cached)
            }
            if (isOffline()) {
                return@withContext Result.failure(IOException("Нет подключения к интернету"))
            }
            try {
                val queryHandler = youtubeService.searchQHFactory.fromQuery(
                    trimmed,
                    listOf("playlists"),
                    ""
                )
                val searchInfo = SearchInfo.getInfo(youtubeService, queryHandler)
                val playlists = searchInfo.relatedItems
                    .orEmpty()
                    .filterIsInstance<PlaylistInfoItem>()
                    .map { item ->
                        YouTubePlaylistSummary(
                            url = item.url.orEmpty(),
                            name = item.name.orEmpty().ifBlank { "Плейлист YouTube" },
                            uploaderName = item.uploaderName.orEmpty(),
                            trackCount = item.streamCount.coerceAtLeast(0L),
                            thumbnailUrl = normalizeThumbnailUrl(
                                item.thumbnails.orEmpty().maxByOrNull {
                                    it.width.coerceAtLeast(0) * it.height.coerceAtLeast(0)
                                }?.url.orEmpty()
                            )
                        )
                    }
                    .filter { it.url.isNotBlank() }
                    .distinctBy { it.url }
                searchPlaylistsCache.put(cacheKey, playlists)
                Result.success(playlists)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    override suspend fun searchArtists(query: String): Result<List<YouTubeArtistSummary>> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return@withContext Result.success(emptyList())
            val cacheKey = trimmed.lowercase()
            searchArtistsCache.get(cacheKey)?.let { cached ->
                return@withContext Result.success(cached)
            }
            if (isOffline()) {
                return@withContext Result.failure(IOException("Нет подключения к интернету"))
            }
            try {
                val queryHandler = youtubeService.searchQHFactory.fromQuery(
                    trimmed,
                    listOf("channels"),
                    ""
                )
                val searchInfo = SearchInfo.getInfo(youtubeService, queryHandler)
                val artists = searchInfo.relatedItems
                    .orEmpty()
                    .filterIsInstance<ChannelInfoItem>()
                    .map { item ->
                        YouTubeArtistSummary(
                            url = item.url.orEmpty(),
                            name = item.name.orEmpty().ifBlank { "Исполнитель" },
                            subscriberCount = item.subscriberCount.coerceAtLeast(0L),
                            thumbnailUrl = normalizeThumbnailUrl(
                                item.thumbnails.orEmpty().maxByOrNull {
                                    it.width.coerceAtLeast(0) * it.height.coerceAtLeast(0)
                                }?.url.orEmpty()
                            )
                        )
                    }
                    .filter { it.url.isNotBlank() }
                    .distinctBy { it.url }
                searchArtistsCache.put(cacheKey, artists)
                Result.success(artists)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    override suspend fun getArtistTracks(channelUrl: String): Result<List<Track>> =
        withContext(Dispatchers.IO) {
            val trimmed = channelUrl.trim()
            if (trimmed.isEmpty()) return@withContext Result.success(emptyList())
            artistTracksCache.get(trimmed)?.let { cached ->
                return@withContext Result.success(cached)
            }
            if (isOffline()) {
                return@withContext Result.failure(IOException("Нет подключения к интернету"))
            }
            try {
                val channelInfo = ChannelInfo.getInfo(youtubeService, trimmed)
                val videoTab = channelInfo.tabs.orEmpty().firstOrNull()
                    ?: return@withContext Result.success(emptyList())
                val tabInfo = ChannelTabInfo.getInfo(youtubeService, videoTab)
                val tracks = tabInfo.relatedItems
                    .orEmpty()
                    .filterIsInstance<StreamInfoItem>()
                    .mapNotNull { it.toTrackOrNull() }
                    .distinctBy { it.id }
                artistTracksCache.put(trimmed, tracks)
                Result.success(tracks)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    override suspend fun getSearchSuggestions(query: String): List<String> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            if (trimmed.length < 2) return@withContext emptyList()
            val cacheKey = trimmed.lowercase()
            suggestionsCache.get(cacheKey)?.let { return@withContext it }
            if (isOffline()) return@withContext emptyList()
            runCatching {
                youtubeService.suggestionExtractor
                    .suggestionList(trimmed)
                    .orEmpty()
                    .distinct()
                    .take(8)
                    .also { list ->
                        if (list.isNotEmpty()) suggestionsCache.put(cacheKey, list)
                    }
            }.getOrDefault(emptyList())
        }

    override suspend fun getAudioStreamUrl(
        videoId: String,
        audioQuality: AudioQuality,
        forceRefresh: Boolean
    ): Result<String> = getAudioStreamCandidates(videoId, audioQuality, forceRefresh)
        .mapCatching { candidates ->
            candidates.firstOrNull()?.url
                ?: throw IllegalStateException("Не удалось найти доступный аудиопоток")
        }

    override suspend fun getAudioStreamCandidates(
        videoId: String,
        audioQuality: AudioQuality,
        forceRefresh: Boolean
    ): Result<List<StreamCandidate>> = withContext(Dispatchers.IO) {
        val cleanId = extractVideoId(videoId)
        if (cleanId.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Некорректный ID трека"))
        }

        val cacheKey = "$cleanId:${audioQuality.name}"
        if (forceRefresh) {
            streamCandidatesCache.remove(cacheKey)
        } else {
            streamCandidatesCache.get(cacheKey)?.let { cachedCandidates ->
                val fresh = cachedCandidates.filterNot { YouTubeStreamResolver.isStreamUrlExpired(it.url) }
                if (fresh.isNotEmpty()) {
                    if (fresh.size != cachedCandidates.size) {
                        streamCandidatesCache.put(cacheKey, fresh)
                    }
                    return@withContext Result.success(fresh)
                } else {
                    streamCandidatesCache.remove(cacheKey)
                }
            }
        }

        if (isOffline()) {
            return@withContext Result.failure(
                IOException("Нет подключения к интернету. Скачайте трек для прослушивания офлайн.")
            )
        }

        val newDeferred = CompletableDeferred<Result<List<StreamCandidate>>>()
        val existingDeferred = inFlightStreams.putIfAbsent(cacheKey, newDeferred)
        if (existingDeferred != null) {
            return@withContext existingDeferred.await()
        }

        try {
            val resolved = streamResolver.resolveCandidates(cleanId, audioQuality)
            resolved.onSuccess { candidates ->
                if (candidates.isNotEmpty()) {
                    streamCandidatesCache.put(cacheKey, candidates)
                }
            }
            newDeferred.complete(resolved)
            resolved
        } catch (e: CancellationException) {
            newDeferred.cancel(e)
            throw e
        } catch (e: Exception) {
            val failure = Result.failure<List<StreamCandidate>>(e)
            newDeferred.complete(failure)
            failure
        } finally {
            inFlightStreams.remove(cacheKey, newDeferred)
        }
    }

    override fun reportFailedStreamUrl(videoId: String, url: String) {
        val cleanId = extractVideoId(videoId)
        val trimmedUrl = url.trim()
        if (cleanId.isBlank() || trimmedUrl.isBlank()) return
        AudioQuality.entries.forEach { quality ->
            val key = "$cleanId:${quality.name}"
            val current = streamCandidatesCache.get(key) ?: return@forEach
            val filtered = current.filterNot { it.url == trimmedUrl }
            if (filtered.isEmpty()) {
                streamCandidatesCache.remove(key)
            } else if (filtered.size != current.size) {
                streamCandidatesCache.put(key, filtered)
            }
        }
    }

    override suspend fun getRelatedTracks(videoId: String): Result<List<Track>> =
        withContext(Dispatchers.IO) {
            val cleanId = extractVideoId(videoId)
            if (cleanId.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Некорректный ID видео"))
            }
            relatedTracksCache.get(cleanId)?.let { cached ->
                return@withContext Result.success(cached)
            }
            if (isOffline()) {
                return@withContext Result.failure(IOException("Нет подключения к интернету"))
            }
            try {
                val watchUrl = "https://www.youtube.com/watch?v=$cleanId"
                val streamInfo = StreamInfo.getInfo(youtubeService, watchUrl)
                val related = streamInfo.relatedItems
                    .orEmpty()
                    .filterIsInstance<StreamInfoItem>()
                    .filter {
                        it.streamType == StreamType.VIDEO_STREAM ||
                            it.streamType == StreamType.AUDIO_STREAM
                    }
                    .mapNotNull { it.toTrackOrNull() }
                    .distinctBy { it.id }
                relatedTracksCache.put(cleanId, related)
                Result.success(related)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    override suspend fun getPlaylistTracks(playlistUrl: String): Result<List<Track>> =
        getPlaylistWithTitle(playlistUrl).map { it.second }

    override suspend fun getPlaylistWithTitle(playlistUrl: String): Result<Pair<String, List<Track>>> =
        withContext(Dispatchers.IO) {
            val trimmedUrl = playlistUrl.trim()
            if (trimmedUrl.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Ссылка на плейлист не может быть пустой"))
            }
            playlistCache.get(trimmedUrl)?.let { cached ->
                return@withContext Result.success(cached)
            }
            if (isOffline()) {
                return@withContext Result.failure(IOException("Нет подключения к интернету"))
            }
            try {
                val playlistInfo = PlaylistInfo.getInfo(youtubeService, trimmedUrl)
                val collected = mutableListOf<Track>()

                playlistInfo.relatedItems
                    .orEmpty()
                    .filterIsInstance<StreamInfoItem>()
                    .mapNotNullTo(collected) { it.toTrackOrNull() }

                var currentPage = playlistInfo.nextPage
                var pageCount = 0
                while (currentPage != null && pageCount < MAX_PLAYLIST_PAGES) {
                    val moreItems = PlaylistInfo.getMoreItems(youtubeService, trimmedUrl, currentPage)
                    moreItems.items
                        .orEmpty()
                        .filterIsInstance<StreamInfoItem>()
                        .mapNotNullTo(collected) { it.toTrackOrNull() }
                    currentPage = if (moreItems.hasNextPage()) moreItems.nextPage else null
                    pageCount++
                }

                val playlistTitle = playlistInfo.name.orEmpty().takeIf { it.isNotBlank() } ?: "Плейлист YouTube"
                val resultPair = playlistTitle to collected.distinctBy { it.id }
                playlistCache.put(trimmedUrl, resultPair)
                Result.success(resultPair)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }



    private fun StreamInfoItem.toTrackOrNull(): Track? {
        val videoId = extractVideoId(url.orEmpty())
        if (videoId.isBlank()) return null
        val bestThumbnail = selectBestThumbnail(thumbnails.orEmpty(), videoId)
        return Track(
            id = videoId,
            title = name.orEmpty().ifBlank { "Без названия" },
            artist = uploaderName.orEmpty().ifBlank { "Неизвестный исполнитель" },
            durationSeconds = duration.coerceAtLeast(0L),
            thumbnailUrl = bestThumbnail
        )
    }

    private fun selectBestThumbnail(thumbnails: List<Image>, videoId: String): String {
        val bestFromExtractor = thumbnails
            .mapNotNull { image ->
                val normalized = normalizeThumbnailUrl(image.url.orEmpty())
                normalized.takeIf { it.isNotBlank() }?.let { url -> image to url }
            }
            .maxByOrNull { (image, _) ->
                val width = image.width.takeIf { it > 0 } ?: 0
                val height = image.height.takeIf { it > 0 } ?: 0
                width * height
            }
            ?.second
        return bestFromExtractor ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
    }

    private fun normalizeThumbnailUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return ""
        val normalized = if (trimmed.startsWith("//")) "https:$trimmed" else trimmed
        return if (normalized.startsWith("https://", ignoreCase = true)) normalized else ""
    }

    private fun extractVideoId(rawUrlOrId: String): String {
        val trimmed = rawUrlOrId.trim()
        if (trimmed.matches(VIDEO_ID_REGEX)) {
            return trimmed
        }
        return runCatching {
            youtubeService.streamLHFactory.getId(trimmed)
        }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: VIDEO_URL_REGEX
                .find(trimmed)
                ?.groupValues
                ?.getOrNull(1)
                .orEmpty()
    }

    private class TtlLruCache<K : Any, V : Any>(
        private val maxEntries: Int,
        private val ttlMs: Long
    ) {
        private data class Entry<V>(val value: V, val expiresAtMs: Long)

        private val map = object : LinkedHashMap<K, Entry<V>>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, Entry<V>>?): Boolean {
                return size > maxEntries
            }
        }

        @Synchronized
        fun get(key: K): V? {
            val entry = map[key] ?: return null
            if (System.currentTimeMillis() > entry.expiresAtMs) {
                map.remove(key)
                return null
            }
            return entry.value
        }

        @Synchronized
        fun put(key: K, value: V) {
            map[key] = Entry(value, System.currentTimeMillis() + ttlMs)
        }

        @Synchronized
        fun remove(key: K) {
            map.remove(key)
        }
    }

    private companion object {
        const val MAX_PLAYLIST_PAGES = 4
        const val SEARCH_CACHE_TTL_MS = 5L * 60L * 1000L
        const val SUGGESTIONS_CACHE_TTL_MS = 10L * 60L * 1000L
        const val RELATED_CACHE_TTL_MS = 15L * 60L * 1000L
        const val STREAM_URL_TTL_MS = 45L * 60L * 1000L
        val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")
        val VIDEO_URL_REGEX = Regex("(?:v=|youtu\\.be/|shorts/)([A-Za-z0-9_-]{11})")
    }
}
