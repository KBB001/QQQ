package com.example.ui.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.example.core.common.FriendlyErrorMapper
import com.example.data.local.TrackDownloadManager
import com.example.domain.model.PlaybackState
import com.example.domain.model.Playlist
import com.example.domain.model.Track
import com.example.domain.model.TrackDownloadProgress
import com.example.domain.repository.LibraryRepository
import com.example.domain.repository.YouTubeRepository
import com.example.playback.PlaybackManager
import com.example.ui.navigation.SonoraRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LibraryUiState(
    val favorites: List<Track> = emptyList(),
    val favoriteIds: Set<String> = emptySet(),
    val downloads: List<Track> = emptyList(),
    val downloadedIds: Set<String> = emptySet(),
    val downloadingIds: Set<String> = emptySet(),
    val downloadProgress: Map<String, TrackDownloadProgress> = emptyMap(),
    val history: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val playbackState: PlaybackState = PlaybackState(),
    val isImportingPlaylist: Boolean = false,
    val importError: String? = null
)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val youTubeRepository: YouTubeRepository,
    private val playbackManager: PlaybackManager,
    private val trackDownloadManager: TrackDownloadManager
) : ViewModel() {

    private val isImporting = MutableStateFlow(false)
    private val importError = MutableStateFlow<String?>(null)

    private val downloadSnapshotFlow = combine(
        libraryRepository.observeDownloadedTracks(),
        libraryRepository.observeDownloadedIds(),
        trackDownloadManager.downloadingIds,
        trackDownloadManager.downloadProgress
    ) { downloads, downloadedIds, downloadingIds, progress ->
        DownloadSnapshot(
            downloads = downloads,
            downloadedIds = downloadedIds,
            downloadingIds = downloadingIds,
            downloadProgress = progress
        )
    }

    val uiState: StateFlow<LibraryUiState> = combine(
        libraryRepository.observeFavorites(),
        libraryRepository.observeFavoriteIds(),
        downloadSnapshotFlow,
        libraryRepository.observeHistory(),
        libraryRepository.observePlaylists(),
        playbackManager.playbackState,
        isImporting,
        importError
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        run {
            val downloadSnap = values[2] as DownloadSnapshot
            LibraryUiState(
                favorites = values[0] as List<Track>,
                favoriteIds = values[1] as Set<String>,
                downloads = downloadSnap.downloads,
                downloadedIds = downloadSnap.downloadedIds,
                downloadingIds = downloadSnap.downloadingIds,
                downloadProgress = downloadSnap.downloadProgress,
                history = values[3] as List<Track>,
                playlists = values[4] as List<Playlist>,
                playbackState = values[5] as PlaybackState,
                isImportingPlaylist = values[6] as Boolean,
                importError = values[7] as String?
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LibraryUiState()
    )

    private data class DownloadSnapshot(
        val downloads: List<Track>,
        val downloadedIds: Set<String>,
        val downloadingIds: Set<String>,
        val downloadProgress: Map<String, TrackDownloadProgress>
    )

    fun playAll(tracks: List<Track>, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        val queue = if (shuffle) tracks.shuffled() else tracks
        playbackManager.playTrack(queue.first(), queue)
    }

    fun playTrack(track: Track, queue: List<Track>) {
        playbackManager.playTrack(track, queue)
    }

    fun playNext(track: Track) {
        playbackManager.playNext(track)
    }

    fun startTrackRadio(track: Track, onNotice: (String) -> Unit) {
        onNotice("Подбираем радио по треку...")
        playbackManager.startTrackRadio(track) { result ->
            result.onSuccess { added ->
                onNotice("Радио запущено: +$added треков")
            }.onFailure { err ->
                onNotice(FriendlyErrorMapper.map(err, "Не удалось запустить радио"))
            }
        }
    }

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

    fun createPlaylist(name: String, description: String) {
        viewModelScope.launch {
            libraryRepository.createPlaylist(name = name, description = description)
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch {
            libraryRepository.deletePlaylist(playlistId)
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

    fun clearHistory() {
        viewModelScope.launch {
            libraryRepository.clearHistory()
        }
    }

    fun clearImportError() {
        importError.value = null
    }

    fun importYouTubePlaylist(playlistUrl: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            isImporting.value = true
            importError.value = null
            youTubeRepository.getPlaylistWithTitle(playlistUrl).fold(
                onSuccess = { (title, tracks) ->
                    if (tracks.isEmpty()) {
                        importError.value = "В этом плейлисте не найдены доступные треки."
                    } else {
                        libraryRepository.createPlaylist(
                            name = title,
                            description = "Импортировано из YouTube",
                            initialTracks = tracks
                        )
                        onSuccess()
                    }
                    isImporting.value = false
                },
                onFailure = { throwable ->
                    importError.value = FriendlyErrorMapper.map(
                        throwable,
                        "Не удалось импортировать плейлист. Проверьте, что он открытый."
                    )
                    isImporting.value = false
                }
            )
        }
    }
}

data class PlaylistDetailUiState(
    val playlist: Playlist? = null,
    val tracks: List<Track> = emptyList(),
    val favoriteIds: Set<String> = emptySet(),
    val downloadedIds: Set<String> = emptySet(),
    val downloadingIds: Set<String> = emptySet(),
    val downloadProgress: Map<String, TrackDownloadProgress> = emptyMap(),
    val isBatchDownloading: Boolean = false,
    val playbackState: PlaybackState = PlaybackState()
)

@HiltViewModel
class PlaylistDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val libraryRepository: LibraryRepository,
    private val playbackManager: PlaybackManager,
    private val trackDownloadManager: TrackDownloadManager
) : ViewModel() {

    private val route = savedStateHandle.toRoute<SonoraRoute.PlaylistDetail>()
    private val playlistId = route.playlistId

    private val downloadSignalsFlow = combine(
        libraryRepository.observeDownloadedIds(),
        trackDownloadManager.downloadingIds,
        trackDownloadManager.downloadProgress,
        trackDownloadManager.isBatchDownloading
    ) { downloadedIds, downloadingIds, progress, isBatch ->
        PlaylistDownloadSignals(
            downloadedIds = downloadedIds,
            downloadingIds = downloadingIds,
            downloadProgress = progress,
            isBatchDownloading = isBatch
        )
    }

    val uiState: StateFlow<PlaylistDetailUiState> = combine(
        libraryRepository.observePlaylistById(playlistId),
        libraryRepository.observePlaylistTracks(playlistId),
        libraryRepository.observeFavoriteIds(),
        downloadSignalsFlow,
        playbackManager.playbackState
    ) { playlist, tracks, favoriteIds, dl, playbackState ->
        val playlistDownloading = tracks.any { it.id in dl.downloadingIds }
        PlaylistDetailUiState(
            playlist = playlist,
            tracks = tracks,
            favoriteIds = favoriteIds,
            downloadedIds = dl.downloadedIds,
            downloadingIds = dl.downloadingIds,
            downloadProgress = dl.downloadProgress,
            isBatchDownloading = playlistDownloading,
            playbackState = playbackState
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PlaylistDetailUiState()
    )

    private data class PlaylistDownloadSignals(
        val downloadedIds: Set<String>,
        val downloadingIds: Set<String>,
        val downloadProgress: Map<String, TrackDownloadProgress>,
        val isBatchDownloading: Boolean
    )

    fun playAll(shuffle: Boolean = false) {
        val tracks = uiState.value.tracks
        if (tracks.isEmpty()) return
        val queue = if (shuffle) tracks.shuffled() else tracks
        playbackManager.playTrack(queue.first(), queue)
    }

    fun addAllToQueue(onNotice: (String) -> Unit) {
        val tracks = uiState.value.tracks
        if (tracks.isEmpty()) return
        val added = playbackManager.addTracksToQueue(tracks)
        onNotice(
            if (added > 0) "В очередь добавлено треков: $added"
            else "Все треки уже в очереди"
        )
    }

    fun playTrack(track: Track) {
        playbackManager.playTrack(track, uiState.value.tracks)
    }

    fun playNext(track: Track) {
        playbackManager.playNext(track)
    }

    fun startTrackRadio(track: Track, onNotice: (String) -> Unit) {
        onNotice("Подбираем радио по треку...")
        playbackManager.startTrackRadio(track) { result ->
            result.onSuccess { added ->
                onNotice("Радио запущено: +$added треков")
            }.onFailure { err ->
                onNotice(FriendlyErrorMapper.map(err, "Не удалось запустить радио"))
            }
        }
    }

    fun updatePlaylistDetails(name: String, description: String) {
        viewModelScope.launch {
            libraryRepository.updatePlaylistDetails(playlistId, name, description)
        }
    }

    fun downloadAllMissing(onNotice: (String) -> Unit) {
        val state = uiState.value
        val pending = state.tracks.filter { it.id !in state.downloadedIds && it.id !in state.downloadingIds }
        if (pending.isEmpty()) {
            val activeCount = state.tracks.count { it.id in state.downloadingIds }
            onNotice(
                if (activeCount > 0) "Загрузка плейлиста уже выполняется ($activeCount)"
                else "Все треки уже сохранены офлайн"
            )
            return
        }
        val added = trackDownloadManager.enqueueBatch(pending)
        if (added > 0) {
            onNotice("Добавлено в фоновую очередь: $added треков")
        }
    }

    fun cancelAllDownloads(onNotice: (String) -> Unit) {
        val activeIds = uiState.value.tracks
            .map { it.id }
            .filter { it in uiState.value.downloadingIds }
        if (activeIds.isEmpty()) {
            trackDownloadManager.cancelAllDownloads()
        } else {
            activeIds.forEach { trackDownloadManager.cancelDownload(it) }
        }
        onNotice("Загрузка отменена")
    }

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

    fun removeTrack(trackId: String) {
        viewModelScope.launch {
            libraryRepository.removeTrackFromPlaylist(playlistId, trackId)
        }
    }
}
