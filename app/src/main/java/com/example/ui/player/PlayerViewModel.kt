package com.example.ui.player

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.FriendlyErrorMapper
import com.example.core.common.NetworkMonitor
import com.example.data.local.TrackDownloadManager
import com.example.data.remote.LyricsRepository
import com.example.domain.model.AppSettings
import com.example.domain.model.LyricsResult
import com.example.domain.model.PlaybackProgress
import com.example.domain.model.PlaybackState
import com.example.domain.model.Playlist
import com.example.domain.model.Track
import com.example.domain.model.TrackDownloadProgress
import com.example.domain.repository.LibraryRepository
import com.example.domain.repository.SettingsRepository
import com.example.domain.repository.YouTubeAccountRepository
import com.example.playback.EqualizerState
import com.example.playback.PlaybackManager
import com.example.playback.SonoraEqualizerManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface LyricsUiState {
    data object Idle : LyricsUiState
    data object Loading : LyricsUiState
    data class Success(val result: LyricsResult) : LyricsUiState
    data class Error(val message: String) : LyricsUiState
}

@Immutable
data class PlayerUiState(
    val playbackState: PlaybackState = PlaybackState(),
    val favoriteIds: Set<String> = emptySet(),
    val downloadedIds: Set<String> = emptySet(),
    val downloadingIds: Set<String> = emptySet(),
    val downloadProgress: Map<String, TrackDownloadProgress> = emptyMap(),
    val playlists: List<Playlist> = emptyList(),
    val lyricsState: LyricsUiState = LyricsUiState.Idle,
    val equalizerState: EqualizerState = EqualizerState(),
    val isOnline: Boolean = true,
    val settings: AppSettings = AppSettings()
)

@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val playbackManager: PlaybackManager,
    private val libraryRepository: LibraryRepository,
    private val lyricsRepository: LyricsRepository,
    private val equalizerManager: SonoraEqualizerManager,
    private val trackDownloadManager: TrackDownloadManager,
    private val networkMonitor: NetworkMonitor,
    private val settingsRepository: SettingsRepository,
    private val youTubeAccountRepository: YouTubeAccountRepository
) : ViewModel() {

    private val lyricsFlow = MutableStateFlow<LyricsUiState>(LyricsUiState.Idle)
    private var lyricsJob: Job? = null

    val playbackProgress: StateFlow<PlaybackProgress> = playbackManager.playbackProgress
    val youtubeSessionExpiredMessage: StateFlow<String?> = youTubeAccountRepository.sessionExpiredMessage

    private val librarySignalsFlow = combine(
        libraryRepository.observeFavoriteIds(),
        libraryRepository.observeDownloadedIds(),
        trackDownloadManager.downloadingIds,
        trackDownloadManager.downloadProgress,
        libraryRepository.observePlaylists()
    ) { favoriteIds, downloadedIds, downloadingIds, progress, playlists ->
        PlayerLibrarySignals(
            favoriteIds = favoriteIds,
            downloadedIds = downloadedIds,
            downloadingIds = downloadingIds,
            downloadProgress = progress,
            playlists = playlists
        )
    }

    val uiState: StateFlow<PlayerUiState> = combine(
        playbackManager.playbackState,
        librarySignalsFlow,
        lyricsFlow,
        equalizerManager.state,
        networkMonitor.isOnline,
        settingsRepository.settings
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val signals = values[1] as PlayerLibrarySignals
        PlayerUiState(
            playbackState = values[0] as PlaybackState,
            favoriteIds = signals.favoriteIds,
            downloadedIds = signals.downloadedIds,
            downloadingIds = signals.downloadingIds,
            downloadProgress = signals.downloadProgress,
            playlists = signals.playlists,
            lyricsState = values[2] as LyricsUiState,
            equalizerState = values[3] as EqualizerState,
            isOnline = values[4] as Boolean,
            settings = values[5] as AppSettings
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PlayerUiState()
    )

    private data class PlayerLibrarySignals(
        val favoriteIds: Set<String>,
        val downloadedIds: Set<String>,
        val downloadingIds: Set<String>,
        val downloadProgress: Map<String, TrackDownloadProgress>,
        val playlists: List<Playlist>
    )

    init {
        viewModelScope.launch {
            playbackManager.playbackState
                .distinctUntilChangedBy { it.currentTrack?.id }
                .collect { state ->
                    val track = state.currentTrack
                    if (track == null) {
                        lyricsJob?.cancel()
                        lyricsFlow.value = LyricsUiState.Idle
                    } else {
                        loadLyricsForTrack(track)
                    }
                }
        }
    }

    fun retryLyrics() {
        val track = uiState.value.playbackState.currentTrack ?: return
        loadLyricsForTrack(track, forceRefresh = true)
    }

    fun searchLyricsManually(artist: String, title: String) {
        val track = uiState.value.playbackState.currentTrack ?: return
        loadLyricsForTrack(
            track = track,
            overrideArtist = artist.trim(),
            overrideTitle = title.trim(),
            forceRefresh = true
        )
    }

    fun resolveDefaultLyricsFields(track: Track): Pair<String, String> =
        lyricsRepository.resolveSearchArtistAndTitle(track.title, track.artist)

    fun dismissYouTubeSessionExpired() {
        youTubeAccountRepository.dismissSessionExpiredNotice()
    }

    private fun loadLyricsForTrack(
        track: Track,
        overrideArtist: String? = null,
        overrideTitle: String? = null,
        forceRefresh: Boolean = false
    ) {
        lyricsJob?.cancel()
        lyricsJob = viewModelScope.launch {
            lyricsFlow.value = LyricsUiState.Loading
            lyricsRepository.fetchLyrics(
                title = track.title,
                artist = track.artist,
                durationSeconds = track.durationSeconds,
                overrideArtist = overrideArtist,
                overrideTitle = overrideTitle,
                videoId = track.id,
                forceRefresh = forceRefresh
            ).fold(
                onSuccess = { result ->
                    lyricsFlow.value = LyricsUiState.Success(result)
                },
                onFailure = { err ->
                    lyricsFlow.value = LyricsUiState.Error(
                        FriendlyErrorMapper.map(err, "Текст песни недоступен.")
                    )
                }
            )
        }
    }

    fun togglePlayPause() = playbackManager.togglePlayPause()

    fun seekTo(positionMs: Long) = playbackManager.seekTo(positionMs)

    fun skipNext() = playbackManager.skipNext()

    fun skipPrevious() = playbackManager.skipPrevious()

    fun toggleShuffle() = playbackManager.toggleShuffle()

    fun cycleRepeatMode() = playbackManager.cycleRepeatMode()

    fun setPlaybackSpeed(speed: Float) = playbackManager.setPlaybackSpeed(speed)

    fun playFromQueue(track: Track) {
        playbackManager.playTrack(track, uiState.value.playbackState.queue)
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        playbackManager.moveQueueItem(fromIndex, toIndex)
    }

    fun removeFromQueue(index: Int) {
        playbackManager.removeFromQueue(index)
    }

    fun shuffleUpcomingQueue() = playbackManager.shuffleUpcomingQueue()

    fun clearUpcomingQueue() = playbackManager.clearUpcomingQueue()

    fun startRadioFromCurrentTrack(onNotice: (String) -> Unit) {
        val track = uiState.value.playbackState.currentTrack ?: return
        onNotice("Подбираем радио по треку...")
        playbackManager.startTrackRadio(track) { result ->
            result.onSuccess { added ->
                onNotice("Радио запущено: добавлено $added треков")
            }.onFailure { err ->
                onNotice(FriendlyErrorMapper.map(err, "Не удалось запустить радио"))
            }
        }
    }

    fun startSleepTimer(minutes: Int) = playbackManager.startSleepTimer(minutes)

    fun cancelSleepTimer() = playbackManager.cancelSleepTimer()

    fun setEqualizerEnabled(enabled: Boolean) = equalizerManager.setEnabled(enabled)

    fun selectEqualizerPreset(index: Int) = equalizerManager.selectPreset(index)

    fun setEqualizerBand(bandIndex: Int, levelMb: Short) =
        equalizerManager.setBandLevel(bandIndex, levelMb)

    fun setBassBoostStrength(strength: Int) = equalizerManager.setBassBoostStrength(strength)

    fun setVirtualizerEnabled(enabled: Boolean) = equalizerManager.setVirtualizerEnabled(enabled)

    fun resetEqualizer() = equalizerManager.resetToFlat()

    fun toggleFavorite(track: Track) {
        viewModelScope.launch {
            libraryRepository.toggleFavorite(track)
        }
    }

    fun cancelDownload(trackId: String, onNotice: ((String) -> Unit)? = null) {
        trackDownloadManager.cancelDownload(trackId)
        onNotice?.invoke("Загрузка отменена")
    }

    fun toggleDownload(track: Track, onNotice: (String) -> Unit) {
        viewModelScope.launch {
            when (track.id) {
                in uiState.value.downloadingIds -> {
                    trackDownloadManager.cancelDownload(track.id)
                    onNotice("Загрузка отменена")
                }
                in uiState.value.downloadedIds -> {
                    trackDownloadManager.removeDownload(track.id)
                    onNotice("Офлайн-копия удалена")
                }
                else -> {
                    onNotice("Добавлено в очередь загрузки: «${track.title}»")
                    trackDownloadManager.downloadTrack(track).onSuccess {
                        onNotice("Сохранено для офлайн-прослушивания")
                    }.onFailure { err ->
                        if (err !is kotlinx.coroutines.CancellationException) {
                            onNotice(FriendlyErrorMapper.map(err, "Ошибка загрузки"))
                        }
                    }
                }
            }
        }
    }

    fun addTrackToPlaylist(playlistId: Long, track: Track) {
        viewModelScope.launch {
            libraryRepository.addTrackToPlaylist(playlistId, track)
        }
    }

    fun createPlaylistAndAddTrack(name: String, track: Track) {
        viewModelScope.launch {
            libraryRepository.createPlaylist(name = name, initialTracks = listOf(track))
        }
    }

    fun setVinylModeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setVinylModeEnabled(enabled)
        }
    }

    fun retryCurrentTrack() = playbackManager.retryCurrentTrack()

    fun clearError() = playbackManager.clearError()
}
