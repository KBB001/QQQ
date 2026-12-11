package com.example.playback

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.example.MainActivity
import com.example.domain.model.Track
import com.example.domain.repository.LibraryRepository
import com.example.domain.repository.SettingsRepository
import com.example.domain.repository.YouTubeRepository
import com.example.widget.SonoraWidget
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

@AndroidEntryPoint
class SonoraPlaybackService : MediaLibraryService() {

    @Inject
    lateinit var audioCacheProvider: AudioCacheProvider

    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var libraryRepository: LibraryRepository

    @Inject
    lateinit var equalizerManager: SonoraEqualizerManager

    @Inject
    lateinit var playbackManager: PlaybackManager

    @Inject
    lateinit var youTubeRepository: YouTubeRepository

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaLibrarySession: MediaLibrarySession? = null
    private var lastWidgetSnapshot: WidgetSnapshot? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val mediaSourceFactory = DefaultMediaSourceFactory(
            audioCacheProvider.buildCacheDataSourceFactory()
        )

        // Audio-tuned LoadControl: faster playback start (1.5s) and battery-friendly buffering
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                15_000, // minBufferMs
                45_000, // maxBufferMs
                1_500,  // bufferForPlaybackMs
                3_000   // bufferForPlaybackAfterRebufferMs
            )
            .setBackBuffer(15_000, false)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val exoPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .apply {
                pauseAtEndOfMediaItems = false
            }

        val forwardingPlayer = SonoraForwardingPlayer(exoPlayer)

        serviceScope.launch {
            settingsRepository.settings
                .map { it.skipSilenceEnabled }
                .distinctUntilChanged()
                .collect { skipSilence ->
                    exoPlayer.skipSilenceEnabled = skipSilence
                }
        }

        // Enable DSP hardware audio offload when Equalizer is off to allow CPU sleep during playback
        serviceScope.launch {
            equalizerManager.state
                .map { it.isEnabled }
                .distinctUntilChanged()
                .collect { eqEnabled ->
                    val offloadPrefs = AudioOffloadPreferences.Builder()
                        .setAudioOffloadMode(
                            if (eqEnabled) {
                                AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
                            } else {
                                AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
                            }
                        )
                        .build()
                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                        .buildUpon()
                        .setAudioOffloadPreferences(offloadPrefs)
                        .build()
                    if (eqEnabled && exoPlayer.audioSessionId > 0) {
                        equalizerManager.attachToSession(exoPlayer.audioSessionId, forceReattach = true)
                    }
                }
        }

        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                syncWidgetFromPlayer(exoPlayer)
            }

            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                syncWidgetFromPlayer(exoPlayer)
            }
        })

        serviceScope.launch {
            playbackManager.playbackState
                .map { state ->
                    WidgetSnapshot(
                        title = state.currentTrack?.title?.takeIf { it.isNotBlank() } ?: "Sonora",
                        artist = state.currentTrack?.artist?.takeIf { it.isNotBlank() }
                            ?: "Нажмите для воспроизведения",
                        artworkUrl = state.currentTrack?.thumbnailUrl.orEmpty(),
                        isPlaying = state.isPlaying
                    )
                }
                .distinctUntilChanged()
                .collect { snapshot ->
                    pushWidgetSnapshot(snapshot)
                }
        }

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaLibrarySession = MediaLibrarySession.Builder(
            this,
            forwardingPlayer,
            SonoraLibraryCallback()
        )
            .setSessionActivity(sessionActivityPendingIntent)
            .build()
    }

    private fun syncWidgetFromPlayer(player: Player) {
        val state = playbackManager.playbackState.value
        val metadata = player.mediaMetadata
        val title = state.currentTrack?.title?.takeIf { it.isNotBlank() }
            ?: metadata.title?.toString()?.takeIf { it.isNotBlank() }
            ?: "Sonora"
        val artist = state.currentTrack?.artist?.takeIf { it.isNotBlank() }
            ?: metadata.artist?.toString()?.takeIf { it.isNotBlank() }
            ?: "Нажмите для воспроизведения"
        val artworkUrl = state.currentTrack?.thumbnailUrl?.takeIf { it.isNotBlank() }
            ?: metadata.artworkUri?.toString().orEmpty()
        val isPlaying = player.isPlaying
        pushWidgetSnapshot(
            WidgetSnapshot(
                title = title,
                artist = artist,
                artworkUrl = artworkUrl,
                isPlaying = isPlaying
            )
        )
    }

    private fun pushWidgetSnapshot(snapshot: WidgetSnapshot) {
        if (snapshot == lastWidgetSnapshot) return
        lastWidgetSnapshot = snapshot

        serviceScope.launch(Dispatchers.IO) {
            SonoraWidget.updateAllWidgets(
                context = this@SonoraPlaybackService,
                title = snapshot.title,
                artist = snapshot.artist,
                artworkUrl = snapshot.artworkUrl,
                isPlaying = snapshot.isPlaying
            )
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaLibrarySession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaLibrarySession?.player
        if (player == null || !player.playWhenReady || player.playbackState == Player.STATE_ENDED) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        equalizerManager.release()
        mediaLibrarySession?.run {
            player.release()
            release()
            mediaLibrarySession = null
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    @UnstableApi
    private inner class SonoraForwardingPlayer(
        private val exoPlayer: ExoPlayer
    ) : ForwardingPlayer(exoPlayer) {

        private fun hasActiveQueue(): Boolean {
            val state = playbackManager.playbackState.value
            return state.queue.isNotEmpty() || state.currentTrack != null
        }

        override fun getAvailableCommands(): Player.Commands {
            val base = super.getAvailableCommands()
            if (!hasActiveQueue()) return base
            return base.buildUpon()
                .addAll(
                    Player.COMMAND_PLAY_PAUSE,
                    Player.COMMAND_PREPARE,
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_DEFAULT_POSITION
                )
                .build()
        }

        override fun isCommandAvailable(command: Int): Boolean {
            if (hasActiveQueue() && command in QUEUE_DELEGATED_COMMANDS) {
                return true
            }
            return super.isCommandAvailable(command)
        }

        override fun play() {
            if (exoPlayer.mediaItemCount == 0) {
                serviceScope.launch {
                    playbackManager.awaitReadyAndTogglePlayPause()
                }
            } else {
                super.play()
            }
        }

        override fun seekToNext() {
            serviceScope.launch {
                playbackManager.awaitReadyAndSkipNext()
            }
        }

        override fun seekToNextMediaItem() {
            serviceScope.launch {
                playbackManager.awaitReadyAndSkipNext()
            }
        }

        override fun seekToPrevious() {
            serviceScope.launch {
                playbackManager.awaitReadyAndSkipPrevious()
            }
        }

        override fun seekToPreviousMediaItem() {
            serviceScope.launch {
                playbackManager.awaitReadyAndSkipPrevious()
            }
        }
    }

    @OptIn(UnstableApi::class)
    private inner class SonoraLibraryCallback : MediaLibrarySession.Callback {

        private val cachedSearchResults = ConcurrentHashMap<String, List<Track>>()

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val root = MediaItem.Builder()
                .setMediaId(ROOT_ID)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle("Sonora")
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .build()
                )
                .build()
            return Futures.immediateFuture(LibraryResult.ofItem(root, params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            if (parentId == ROOT_ID) {
                val rootChildren = listOf(
                    browsableNode(NODE_DOWNLOADS, "Офлайн-загрузки"),
                    browsableNode(NODE_FAVORITES, "Избранное"),
                    browsableNode(NODE_HISTORY, "Недавние")
                )
                return Futures.immediateFuture(
                    LibraryResult.ofItemList(ImmutableList.copyOf(rootChildren), params)
                )
            }

            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            serviceScope.launch(Dispatchers.IO) {
                runCatching {
                    val tracks = when (parentId) {
                        NODE_DOWNLOADS -> libraryRepository.observeDownloadedTracks().first()
                        NODE_FAVORITES -> libraryRepository.observeFavorites().first()
                        NODE_HISTORY -> libraryRepository.observeHistory().first()
                        else -> emptyList()
                    }
                    val safePageSize = pageSize.coerceAtLeast(1)
                    val fromIndex = (page.coerceAtLeast(0) * safePageSize).coerceAtMost(tracks.size)
                    val toIndex = (fromIndex + safePageSize).coerceAtMost(tracks.size)
                    val items = tracks.subList(fromIndex, toIndex).map { it.toMediaItem() }
                    future.set(LibraryResult.ofItemList(ImmutableList.copyOf(items), params))
                }.onFailure {
                    future.set(LibraryResult.ofItemList(ImmutableList.of(), params))
                }
            }
            return future
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val future = SettableFuture.create<LibraryResult<MediaItem>>()
            serviceScope.launch(Dispatchers.IO) {
                val track = findKnownTrack(mediaId)
                if (track != null) {
                    future.set(LibraryResult.ofItem(track.toMediaItem(), null))
                } else {
                    future.set(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
                }
            }
            return future
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> {
            val future = SettableFuture.create<LibraryResult<Void>>()
            serviceScope.launch(Dispatchers.IO) {
                val tracks = searchKnownAndRemoteTracks(query)
                cachedSearchResults[query] = tracks
                session.notifySearchResultChanged(browser, query, tracks.size, params)
                future.set(LibraryResult.ofVoid(params))
            }
            return future
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            serviceScope.launch(Dispatchers.IO) {
                val tracks = cachedSearchResults[query] ?: searchKnownAndRemoteTracks(query).also {
                    cachedSearchResults[query] = it
                }
                val safePageSize = pageSize.coerceAtLeast(1)
                val fromIndex = (page.coerceAtLeast(0) * safePageSize).coerceAtMost(tracks.size)
                val toIndex = (fromIndex + safePageSize).coerceAtMost(tracks.size)
                val items = tracks.subList(fromIndex, toIndex).map { it.toMediaItem() }
                future.set(LibraryResult.ofItemList(ImmutableList.copyOf(items), params))
            }
            return future
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            serviceScope.launch(Dispatchers.IO) {
                runCatching {
                    val state = playbackManager.playbackState.value
                    val queue = state.queue.ifEmpty {
                        libraryRepository.observeHistory().first().ifEmpty {
                            libraryRepository.observeDownloadedTracks().first()
                        }
                    }
                    val startIndex = if (state.queue.isNotEmpty() && state.currentIndex in queue.indices) {
                        state.currentIndex
                    } else {
                        0
                    }
                    val startPos = if (state.queue.isNotEmpty()) state.positionMs.coerceAtLeast(0L) else 0L
                    val items = queue.map { it.toMediaItem() }
                    future.set(MediaSession.MediaItemsWithStartPosition(items, startIndex, startPos))
                }.onFailure {
                    future.set(MediaSession.MediaItemsWithStartPosition(emptyList(), 0, 0L))
                }
            }
            return future
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>
        ): ListenableFuture<List<MediaItem>> {
            val future = SettableFuture.create<List<MediaItem>>()
            serviceScope.launch(Dispatchers.IO) {
                runCatching {
                    val quality = settingsRepository.settings.first().audioQuality
                    val resolvedItems = mediaItems.map { item ->
                        if (item.localConfiguration?.uri != null) {
                            item
                        } else {
                            val track = findKnownTrack(item.mediaId)
                            val localPath = track?.localFilePath?.takeIf { File(it).exists() }
                                ?: libraryRepository.getDownloadedFilePath(item.mediaId)?.takeIf { File(it).exists() }
                            val resolvedUri = when {
                                localPath != null -> Uri.fromFile(File(localPath))
                                item.mediaId.isNotBlank() -> youTubeRepository
                                    .getAudioStreamUrl(item.mediaId, quality)
                                    .getOrNull()
                                    ?.let { Uri.parse(it) }
                                else -> null
                            }
                            if (resolvedUri != null) {
                                item.buildUpon()
                                    .setUri(resolvedUri)
                                    .apply {
                                        if (localPath == null && item.mediaId.isNotBlank()) {
                                            setCustomCacheKey(item.mediaId)
                                        }
                                    }
                                    .build()
                            } else {
                                item
                            }
                        }
                    }
                    future.set(resolvedItems)
                }.onFailure {
                    future.set(mediaItems)
                }
            }
            return future
        }

        private suspend fun findKnownTrack(mediaId: String): Track? {
            if (mediaId.isBlank()) return null
            val queueMatch = playbackManager.playbackState.value.queue.firstOrNull { it.id == mediaId }
            if (queueMatch != null) return queueMatch
            cachedSearchResults.values.forEach { list ->
                list.firstOrNull { it.id == mediaId }?.let { return it }
            }
            val downloads = libraryRepository.observeDownloadedTracks().first()
            downloads.firstOrNull { it.id == mediaId }?.let { return it }
            val favorites = libraryRepository.observeFavorites().first()
            favorites.firstOrNull { it.id == mediaId }?.let { return it }
            val history = libraryRepository.observeHistory().first()
            return history.firstOrNull { it.id == mediaId }
        }

        private suspend fun searchKnownAndRemoteTracks(query: String): List<Track> {
            val normalized = query.trim()
            if (normalized.isEmpty()) return emptyList()
            val remote = youTubeRepository.searchTracks(normalized).getOrNull().orEmpty()
            if (remote.isNotEmpty()) return remote
            val localPool = (
                libraryRepository.observeDownloadedTracks().first() +
                    libraryRepository.observeFavorites().first() +
                    libraryRepository.observeHistory().first()
                ).distinctBy { it.id }
            return localPool.filter {
                it.title.contains(normalized, ignoreCase = true) ||
                    it.artist.contains(normalized, ignoreCase = true)
            }
        }

        private fun browsableNode(id: String, title: String): MediaItem {
            return MediaItem.Builder()
                .setMediaId(id)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(title)
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .build()
                )
                .build()
        }

        private fun Track.toMediaItem(): MediaItem {
            val uri = localFilePath?.takeIf { File(it).exists() }?.let { Uri.fromFile(File(it)) }
            val artworkUri = thumbnailUrl.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
            return MediaItem.Builder()
                .setMediaId(id)
                .apply {
                    if (uri != null) setUri(uri)
                    else if (id.isNotBlank()) setCustomCacheKey(id)
                }
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(title)
                        .setArtist(artist)
                        .apply { if (artworkUri != null) setArtworkUri(artworkUri) }
                        .setIsBrowsable(false)
                        .setIsPlayable(true)
                        .build()
                )
                .build()
        }
    }

    private data class WidgetSnapshot(
        val title: String,
        val artist: String,
        val artworkUrl: String,
        val isPlaying: Boolean
    )

    private companion object {
        const val ROOT_ID = "sonora_root"
        const val NODE_DOWNLOADS = "sonora_downloads"
        const val NODE_FAVORITES = "sonora_favorites"
        const val NODE_HISTORY = "sonora_history"
        val QUEUE_DELEGATED_COMMANDS = setOf(
            Player.COMMAND_PLAY_PAUSE,
            Player.COMMAND_PREPARE,
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_DEFAULT_POSITION
        )
    }
}
