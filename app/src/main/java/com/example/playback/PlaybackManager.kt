package com.example.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.core.common.FriendlyErrorMapper
import com.example.core.common.NetworkMonitor
import com.example.core.security.SecurityStatusTracker
import com.example.data.repository.PlaybackPersistenceStore
import com.example.domain.model.ImplicitSignalType
import com.example.domain.model.PersistedPlaybackState
import com.example.domain.model.PlaybackAudioSource
import com.example.domain.model.PlaybackProgress
import com.example.domain.model.PlaybackState
import com.example.domain.model.RepeatMode
import com.example.domain.model.StreamCandidate
import com.example.domain.model.Track
import com.example.domain.recommendation.SmartRecommendationEngine
import com.example.domain.recommendation.TasteSignalTracker
import com.example.domain.repository.LibraryRepository
import com.example.domain.repository.SettingsRepository
import com.example.domain.repository.YouTubeRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI
import kotlin.math.cos

@Singleton
class PlaybackManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val youTubeRepository: YouTubeRepository,
    private val libraryRepository: LibraryRepository,
    private val settingsRepository: SettingsRepository,
    private val networkMonitor: NetworkMonitor,
    private val equalizerManager: SonoraEqualizerManager,
    private val playbackPersistenceStore: PlaybackPersistenceStore? = null,
    private val audioCacheProvider: AudioCacheProvider? = null,
    private val tasteSignalTracker: TasteSignalTracker? = null,
    private val smartRecommendationEngine: SmartRecommendationEngine? = null,
    private val securityStatusTracker: SecurityStatusTracker? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _playbackState = MutableStateFlow(PlaybackState())
    val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    private val _playbackProgress = MutableStateFlow(PlaybackProgress())
    val playbackProgress: StateFlow<PlaybackProgress> = _playbackProgress.asStateFlow()

    private var mediaController: MediaController? = null
    private var isConnectingController = false
    private var pendingMediaItem: Pair<MediaItem, Long>? = null
    private var retriedExpiredStreamTrackId: String? = null
    private var resolveJob: Job? = null
    private var progressJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var transitionVolumeJob: Job? = null
    private var persistJob: Job? = null
    private var initialRestoreJob: Job? = null
    private var autoplayJob: Job? = null
    private var prefetchJob: Job? = null
    private var infiniteQueueJob: Job? = null
    private var stalledOnNetwork = false
    private var hasUserPlaybackStarted = false
    private var pendingRestorePositionMs: Long = 0L
    private var lastPersistedPositionAtMs: Long = 0L

    @Volatile
    private var gaplessEnabled: Boolean = true
    private var currentEnvelopeVolume: Float = 1f
    private var currentSleepFadeVolume: Float = 1f

    // Implicit feedback & real-time adaptation state
    private var recordedCompletionTrackId: String? = null
    private var replaySignalRecordedForCurrentTrack = false
    private var consecutiveQuickSkips = 0
    private val recentQuickSkippedTracks = ArrayDeque<Track>()

    // Non-repeating shuffle & per-track candidate failover state
    private val shuffleBag = ShuffleBagQueue()
    private var activeTrackIdForCandidates: String? = null
    private var activeStreamCandidates: List<StreamCandidate> = emptyList()
    private var activeCandidateIndex: Int = 0

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val currentPos = mediaController?.currentPosition?.coerceAtLeast(0L)
            _playbackState.update { state ->
                state.copy(
                    isPlaying = isPlaying,
                    positionMs = currentPos ?: state.positionMs
                )
            }
            if (currentPos != null) {
                val dur = _playbackProgress.value.durationMs.takeIf { it > 0L }
                    ?: _playbackState.value.durationMs
                _playbackProgress.value = PlaybackProgress(positionMs = currentPos, durationMs = dur)
            }
            if (isPlaying) {
                startProgressLoop()
            } else {
                stopProgressLoop()
                schedulePersistPlaybackState()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val isBuffering = playbackState == Player.STATE_BUFFERING
            val controllerDur = mediaController?.duration?.takeIf { it > 0 }
            val currentPos = mediaController?.currentPosition?.coerceAtLeast(0L)
            _playbackState.update { state ->
                state.copy(
                    isBuffering = isBuffering,
                    durationMs = controllerDur ?: state.durationMs,
                    positionMs = currentPos ?: state.positionMs
                )
            }
            if (controllerDur != null) {
                val pos = currentPos ?: _playbackProgress.value.positionMs
                _playbackProgress.value = PlaybackProgress(positionMs = pos, durationMs = controllerDur)
            }
            if (playbackState == Player.STATE_READY) {
                stalledOnNetwork = false
                retriedExpiredStreamTrackId = null
            }
            if (playbackState == Player.STATE_ENDED) {
                onTrackCompleted()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val state = _playbackState.value
            when (reason) {
                Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> {
                    val repeatedTrack = state.currentTrack ?: return
                    tasteSignalTracker?.recordSignalAsync(repeatedTrack, ImplicitSignalType.REPEAT_PLAY)
                    recordedCompletionTrackId = null
                    replaySignalRecordedForCurrentTrack = false
                    consecutiveQuickSkips = 0
                    recentQuickSkippedTracks.clear()
                    val dur = mediaController?.duration?.takeIf { it > 0L } ?: state.durationMs
                    _playbackProgress.value = PlaybackProgress(positionMs = 0L, durationMs = dur)
                    _playbackState.update { it.copy(positionMs = 0L, durationMs = dur) }
                }

                Player.MEDIA_ITEM_TRANSITION_REASON_AUTO -> {
                    val previousTrack = state.currentTrack
                    if (previousTrack != null && recordedCompletionTrackId != previousTrack.id) {
                        recordedCompletionTrackId = previousTrack.id
                        tasteSignalTracker?.recordSignalAsync(previousTrack, ImplicitSignalType.COMPLETE_PLAY)
                    }
                    consecutiveQuickSkips = 0
                    recentQuickSkippedTracks.clear()

                    val targetId = mediaItem?.mediaId ?: return
                    val nextIndex = findTransitionedTrackIndex(state, targetId) ?: return
                    val nextTrack = state.queue[nextIndex]
                    recordedCompletionTrackId = null
                    replaySignalRecordedForCurrentTrack = false
                    retriedExpiredStreamTrackId = null
                    smartRecommendationEngine?.markHeardInSession(nextTrack.id)

                    val dur = mediaController?.duration?.takeIf { it > 0L }
                        ?: (nextTrack.durationSeconds * 1000L)
                    _playbackProgress.value = PlaybackProgress(positionMs = 0L, durationMs = dur)
                    _playbackState.update {
                        it.copy(
                            currentTrack = nextTrack,
                            currentIndex = nextIndex,
                            isLoadingStream = false,
                            positionMs = 0L,
                            durationMs = dur,
                            errorMessage = null
                        )
                    }
                    scope.launch { libraryRepository.recordPlayback(nextTrack) }
                    schedulePersistPlaybackState()
                    schedulePrefetchWindow()
                    ensureInfiniteQueueAhead()
                }
            }
        }

        @OptIn(UnstableApi::class)
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            if (audioSessionId > 0) {
                equalizerManager.attachToSession(audioSessionId)
                _playbackState.update { it.copy(audioSessionId = audioSessionId) }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            stalledOnNetwork = !networkMonitor.isOnline.value
            val state = _playbackState.value
            val track = state.currentTrack
            val failingUrl = track?.streamUrl

            if (!failingUrl.isNullOrBlank() && track != null) {
                youTubeRepository.reportFailedStreamUrl(track.id, failingUrl)
            }

            if (!stalledOnNetwork &&
                track != null &&
                track.localFilePath.isNullOrBlank() &&
                state.currentIndex in state.queue.indices
            ) {
                val resumePos = (mediaController?.currentPosition ?: state.positionMs).coerceAtLeast(0L)

                // 1. Instant failover across pre-resolved alternative candidates for the SAME track
                if (activeTrackIdForCandidates == track.id &&
                    activeCandidateIndex + 1 < activeStreamCandidates.size
                ) {
                    activeCandidateIndex++
                    val nextCandidate = activeStreamCandidates[activeCandidateIndex]
                    val updatedTrack = track.copy(streamUrl = nextCandidate.url)
                    val updatedQueue = state.queue.mapIndexed { idx, item ->
                        if (idx == state.currentIndex || item.id == track.id) updatedTrack else item
                    }
                    _playbackState.update {
                        it.copy(
                            currentTrack = updatedTrack,
                            queue = updatedQueue,
                            isPlaying = false,
                            isBuffering = true,
                            isLoadingStream = false,
                            errorMessage = null
                        )
                    }
                    resolveJob?.cancel()
                    resolveJob = scope.launch {
                        playResolvedMedia(
                            track = updatedTrack,
                            index = state.currentIndex,
                            mediaUri = Uri.parse(nextCandidate.url),
                            startPosMs = resumePos,
                            audioSource = resolveRemoteAudioSource(updatedTrack.id)
                        )
                    }
                    return
                }

                // 2. Fresh extraction retry once for the SAME track
                if (retriedExpiredStreamTrackId != track.id) {
                    retriedExpiredStreamTrackId = track.id
                    val clearedQueue = state.queue.map {
                        if (it.id == track.id) it.copy(streamUrl = null) else it
                    }
                    _playbackState.update {
                        it.copy(
                            currentTrack = track.copy(streamUrl = null),
                            queue = clearedQueue,
                            isPlaying = false,
                            isBuffering = false,
                            isLoadingStream = true,
                            errorMessage = null
                        )
                    }
                    loadAndPlayAtIndex(state.currentIndex, resumePos, forceRefreshStream = true)
                    return
                }
            }

            // 3. Stop cleanly on this track (never skip to another track) and surface Retry UI
            _playbackState.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    isLoadingStream = false,
                    errorMessage = if (stalledOnNetwork) {
                        "Нет сети. Воспроизведение продолжится при подключении."
                    } else {
                        FriendlyErrorMapper.map(error, "Ошибка воспроизведения")
                    }
                )
            }
        }
    }

    init {
        restorePersistedStateOnInit()
        connectController()
        observeNetworkRecovery()
        observeNetworkMetering()
        observeGaplessSetting()
    }

    private fun restorePersistedStateOnInit() {
        val store = playbackPersistenceStore ?: return
        initialRestoreJob = scope.launch {
            val restored = store.readPlaybackState() ?: return@launch
            if (hasUserPlaybackStarted || _playbackState.value.currentTrack != null) {
                return@launch
            }
            applyRestoredStateInternal(restored)
        }
    }

    private fun applyRestoredStateInternal(restored: PersistedPlaybackState) {
        if (restored.queue.isEmpty() || restored.currentIndex !in restored.queue.indices) {
            _playbackState.update {
                it.copy(
                    shuffleEnabled = restored.shuffleEnabled,
                    repeatMode = restored.repeatMode,
                    playbackSpeed = restored.playbackSpeed
                )
            }
            mediaController?.setPlaybackSpeed(restored.playbackSpeed)
            syncRepeatModeToController(restored.repeatMode)
            return
        }
        val track = restored.queue[restored.currentIndex]
        val durationMs = (track.durationSeconds * 1000L).coerceAtLeast(0L)
        val clampedPos = if (durationMs > 0L) {
            restored.positionMs.coerceIn(0L, durationMs)
        } else {
            restored.positionMs.coerceAtLeast(0L)
        }
        val restoredSource = when {
            !track.localFilePath.isNullOrBlank() && File(track.localFilePath).exists() -> PlaybackAudioSource.OFFLINE
            audioCacheProvider?.hasCachedAudio(track.id) == true -> PlaybackAudioSource.CACHE
            else -> PlaybackAudioSource.NONE
        }
        shuffleBag.reset(restored.queue.size, restored.currentIndex)
        pendingRestorePositionMs = clampedPos
        _playbackProgress.value = PlaybackProgress(positionMs = clampedPos, durationMs = durationMs)
        _playbackState.update {
            it.copy(
                currentTrack = track,
                queue = restored.queue,
                currentIndex = restored.currentIndex,
                isPlaying = false,
                isBuffering = false,
                isLoadingStream = false,
                positionMs = clampedPos,
                durationMs = durationMs,
                shuffleEnabled = restored.shuffleEnabled,
                repeatMode = restored.repeatMode,
                playbackSpeed = restored.playbackSpeed,
                audioSource = restoredSource,
                errorMessage = null
            )
        }
        mediaController?.setPlaybackSpeed(restored.playbackSpeed)
        syncRepeatModeToController(restored.repeatMode)
    }

    private fun observeNetworkRecovery() {
        scope.launch {
            networkMonitor.isOnline
                .collect { online ->
                    if (online && stalledOnNetwork) {
                        stalledOnNetwork = false
                        val state = _playbackState.value
                        val idx = state.currentIndex
                        if (idx in state.queue.indices) {
                            val resumePos = (mediaController?.currentPosition ?: state.positionMs).coerceAtLeast(0L)
                            _playbackState.update { it.copy(errorMessage = null) }
                            loadAndPlayAtIndex(idx, resumePos, forceRefreshStream = true)
                        }
                    } else if (online && _playbackState.value.currentTrack != null) {
                        schedulePrefetchWindow()
                        ensureInfiniteQueueAhead()
                    }
                }
        }
    }

    private fun observeNetworkMetering() {
        scope.launch {
            networkMonitor.isMetered
                .collect {
                    if (_playbackState.value.currentTrack != null && networkMonitor.isOnline.value) {
                        schedulePrefetchWindow()
                    }
                }
        }
    }

    private fun observeGaplessSetting() {
        scope.launch {
            settingsRepository.settings
                .map { it.gaplessPlaybackEnabled }
                .distinctUntilChanged()
                .collect { enabled ->
                    gaplessEnabled = enabled
                    syncUpcomingMediaItemsToController()
                    if (enabled && _playbackState.value.currentTrack != null) {
                        schedulePrefetchWindow()
                    }
                }
        }
    }

    private fun applyEffectiveVolume(controller: MediaController? = mediaController) {
        controller?.volume = (currentEnvelopeVolume * currentSleepFadeVolume).coerceIn(0f, 1f)
    }

    private fun fadeInEnvelope(durationMs: Long = TRACK_FADE_IN_MS) {
        transitionVolumeJob?.cancel()
        val controller = mediaController
        if (!gaplessEnabled || controller == null) {
            currentEnvelopeVolume = 1f
            applyEffectiveVolume(controller)
            return
        }
        currentEnvelopeVolume = 0f
        applyEffectiveVolume(controller)
        transitionVolumeJob = scope.launch {
            val steps = (durationMs / VOLUME_RAMP_STEP_MS).toInt().coerceAtLeast(1)
            for (step in 1..steps) {
                if (!isActive) break
                val progress = step.toFloat() / steps.toFloat()
                currentEnvelopeVolume = ((1.0 - cos(progress * PI)) * 0.5).toFloat().coerceIn(0f, 1f)
                applyEffectiveVolume(mediaController)
                delay(VOLUME_RAMP_STEP_MS)
            }
            currentEnvelopeVolume = 1f
            applyEffectiveVolume(mediaController)
        }
    }

    private suspend fun fadeOutEnvelopeIfPlaying(durationMs: Long = TRACK_FADE_OUT_MS) {
        transitionVolumeJob?.cancel()
        val controller = mediaController ?: return
        if (!gaplessEnabled || !controller.isPlaying || currentEnvelopeVolume <= 0.05f) {
            return
        }
        val startVol = currentEnvelopeVolume
        val steps = (durationMs / VOLUME_RAMP_STEP_MS).toInt().coerceAtLeast(1)
        for (step in 1..steps) {
            if (!currentCoroutineContext().isActive) break
            val progress = step.toFloat() / steps.toFloat()
            val curve = ((1.0 + cos(progress * PI)) * 0.5).toFloat().coerceIn(0f, 1f)
            currentEnvelopeVolume = (startVol * curve).coerceIn(0f, 1f)
            applyEffectiveVolume(mediaController)
            delay(VOLUME_RAMP_STEP_MS)
        }
        currentEnvelopeVolume = 0f
        applyEffectiveVolume(mediaController)
    }

    private fun connectController() {
        if (mediaController != null || isConnectingController) return
        isConnectingController = true
        val sessionToken = SessionToken(
            context,
            ComponentName(context, SonoraPlaybackService::class.java)
        )
        val controllerFuture = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture.addListener(
            {
                isConnectingController = false
                runCatching {
                    val controller = controllerFuture.get()
                    mediaController = controller
                    controller.addListener(playerListener)
                    controller.setPlaybackSpeed(_playbackState.value.playbackSpeed)
                    syncRepeatModeToController(_playbackState.value.repeatMode)
                    pendingMediaItem?.let { (item, startPos) ->
                        pendingMediaItem = null
                        currentEnvelopeVolume = 1f
                        applyEffectiveVolume(controller)
                        if (startPos > 0L) {
                            controller.setMediaItem(item, startPos)
                        } else {
                            controller.setMediaItem(item)
                        }
                        controller.prepare()
                        controller.play()
                        schedulePrefetchWindow()
                    }
                }.onFailure {
                    pendingMediaItem = null
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    fun playTrack(track: Track, queue: List<Track> = listOf(track)) {
        autoplayJob?.cancel()
        prefetchJob?.cancel()
        infiniteQueueJob?.cancel()

        val previousTrack = _playbackState.value.currentTrack
        if (previousTrack?.id == track.id || smartRecommendationEngine?.isHeardInSession(track.id) == true) {
            tasteSignalTracker?.recordSignalAsync(track, ImplicitSignalType.REPEAT_PLAY)
        }
        smartRecommendationEngine?.markHeardInSession(track.id)

        hasUserPlaybackStarted = true
        pendingRestorePositionMs = 0L
        pendingMediaItem = null
        retriedExpiredStreamTrackId = null
        activeTrackIdForCandidates = null
        activeStreamCandidates = emptyList()
        activeCandidateIndex = 0
        consecutiveQuickSkips = 0
        recentQuickSkippedTracks.clear()

        val normalizedQueue = if (queue.any { it.id == track.id }) queue else listOf(track) + queue
        val targetIndex = normalizedQueue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        shuffleBag.reset(normalizedQueue.size, targetIndex)

        val initialDur = track.durationSeconds * 1000L
        _playbackProgress.value = PlaybackProgress(positionMs = 0L, durationMs = initialDur)
        _playbackState.update {
            it.copy(
                currentTrack = track,
                queue = normalizedQueue,
                currentIndex = targetIndex,
                isLoadingStream = true,
                positionMs = 0L,
                durationMs = initialDur,
                errorMessage = null
            )
        }

        schedulePersistPlaybackState()
        loadAndPlayAtIndex(targetIndex)
    }

    fun playNext(track: Track) {
        val state = _playbackState.value
        if (state.currentTrack == null || state.queue.isEmpty()) {
            playTrack(track)
            return
        }
        val filtered = state.queue.filterNot { it.id == track.id }.toMutableList()
        val currentIdx = filtered.indexOfFirst { it.id == state.currentTrack.id }.coerceAtLeast(0)
        val insertIdx = (currentIdx + 1).coerceAtMost(filtered.size)
        filtered.add(insertIdx, track)
        shuffleBag.onQueueModified(filtered.size, currentIdx)
        _playbackState.update {
            it.copy(
                queue = filtered,
                currentIndex = currentIdx
            )
        }
        schedulePersistPlaybackState()
        syncUpcomingMediaItemsToController()
        schedulePrefetchWindow()
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val state = _playbackState.value
        if (fromIndex !in state.queue.indices || toIndex !in state.queue.indices || fromIndex == toIndex) {
            return
        }
        val mutable = state.queue.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        val newCurrentIdx = when {
            state.currentIndex == fromIndex -> toIndex
            fromIndex < state.currentIndex && toIndex >= state.currentIndex -> state.currentIndex - 1
            fromIndex > state.currentIndex && toIndex <= state.currentIndex -> state.currentIndex + 1
            else -> state.currentIndex
        }
        shuffleBag.onQueueModified(mutable.size, newCurrentIdx)
        _playbackState.update {
            it.copy(queue = mutable, currentIndex = newCurrentIdx)
        }
        schedulePersistPlaybackState()
        syncUpcomingMediaItemsToController()
        schedulePrefetchWindow()
    }

    fun removeFromQueue(index: Int) {
        val state = _playbackState.value
        if (index !in state.queue.indices || index == state.currentIndex) return
        val mutable = state.queue.toMutableList().apply { removeAt(index) }
        val newCurrentIdx = when {
            state.currentIndex > index -> state.currentIndex - 1
            else -> state.currentIndex
        }
        shuffleBag.onQueueModified(mutable.size, newCurrentIdx)
        _playbackState.update {
            it.copy(queue = mutable, currentIndex = newCurrentIdx)
        }
        schedulePersistPlaybackState()
        syncUpcomingMediaItemsToController()
        schedulePrefetchWindow()
    }

    fun addTracksToQueue(tracks: List<Track>): Int {
        if (tracks.isEmpty()) return 0
        val state = _playbackState.value
        if (state.currentTrack == null || state.queue.isEmpty()) {
            playTrack(tracks.first(), tracks)
            return tracks.size
        }
        val existingIds = state.queue.map { it.id }.toSet()
        val toAdd = tracks.filterNot { it.id in existingIds }
        if (toAdd.isEmpty()) return 0
        val nextQueue = state.queue + toAdd
        shuffleBag.onQueueModified(nextQueue.size, state.currentIndex)
        _playbackState.update {
            it.copy(queue = nextQueue)
        }
        schedulePersistPlaybackState()
        syncUpcomingMediaItemsToController()
        schedulePrefetchWindow()
        return toAdd.size
    }

    fun shuffleUpcomingQueue() {
        val state = _playbackState.value
        val curIdx = state.currentIndex
        if (curIdx !in state.queue.indices || curIdx >= state.queue.lastIndex - 1) return
        val beforeAndCurrent = state.queue.subList(0, curIdx + 1)
        val upcoming = state.queue.subList(curIdx + 1, state.queue.size).shuffled()
        val nextQueue = beforeAndCurrent + upcoming
        shuffleBag.onQueueModified(nextQueue.size, curIdx)
        _playbackState.update {
            it.copy(queue = nextQueue)
        }
        schedulePersistPlaybackState()
        syncUpcomingMediaItemsToController()
        schedulePrefetchWindow()
    }

    fun clearUpcomingQueue() {
        val state = _playbackState.value
        val curIdx = state.currentIndex
        if (curIdx !in state.queue.indices || curIdx >= state.queue.lastIndex) return
        val kept = state.queue.subList(0, curIdx + 1).toList()
        shuffleBag.onQueueModified(kept.size, curIdx)
        _playbackState.update {
            it.copy(queue = kept)
        }
        schedulePersistPlaybackState()
        syncUpcomingMediaItemsToController()
    }

    fun startTrackRadio(
        track: Track,
        onResult: ((Result<Int>) -> Unit)? = null
    ) {
        scope.launch {
            if (!networkMonitor.isOnline.value) {
                onResult?.invoke(Result.failure(IllegalStateException("Радио требует подключения к интернету")))
                return@launch
            }
            val relatedResult = if (smartRecommendationEngine != null) {
                val smart = smartRecommendationEngine.generateNextQueueTracks(
                    seedTrack = track,
                    targetCount = 20,
                    excludeIds = setOf(track.id),
                    recentSkippedTracks = recentQuickSkippedTracks.toList()
                )
                if (smart.isNotEmpty()) {
                    Result.success(smart)
                } else {
                    youTubeRepository.getRelatedTracks(track.id)
                }
            } else {
                youTubeRepository.getRelatedTracks(track.id)
            }

            relatedResult.fold(
                onSuccess = { related ->
                    val uniqueRelated = related.filterNot { it.id == track.id }.distinctBy { it.id }.take(20)
                    if (uniqueRelated.isEmpty()) {
                        onResult?.invoke(Result.failure(IllegalStateException("Похожие треки не найдены")))
                        return@fold
                    }
                    val currentId = _playbackState.value.currentTrack?.id
                    if (currentId == track.id) {
                        val curIdx = _playbackState.value.currentIndex.coerceAtLeast(0)
                        val prefix = _playbackState.value.queue.take(curIdx + 1)
                        val prefixIds = prefix.map { it.id }.toSet()
                        val tail = uniqueRelated.filterNot { it.id in prefixIds }
                        _playbackState.update {
                            it.copy(
                                queue = prefix + tail,
                                currentIndex = curIdx
                            )
                        }
                        schedulePersistPlaybackState()
                        syncUpcomingMediaItemsToController()
                        schedulePrefetchWindow()
                        onResult?.invoke(Result.success(tail.size))
                    } else {
                        playTrack(track, listOf(track) + uniqueRelated)
                        onResult?.invoke(Result.success(uniqueRelated.size))
                    }
                },
                onFailure = { err ->
                    onResult?.invoke(Result.failure(err))
                }
            )
        }
    }

    private fun resolveRemoteAudioSource(trackId: String): PlaybackAudioSource =
        if (audioCacheProvider?.hasCachedAudio(trackId) == true) {
            PlaybackAudioSource.CACHE
        } else {
            PlaybackAudioSource.STREAM
        }

    private suspend fun playResolvedMedia(
        track: Track,
        index: Int,
        mediaUri: Uri,
        startPosMs: Long,
        audioSource: PlaybackAudioSource
    ) {
        val updatedQueue = _playbackState.value.queue.toMutableList()
        if (index in updatedQueue.indices && updatedQueue[index].id == track.id) {
            updatedQueue[index] = track
        }
        _playbackState.update {
            it.copy(
                currentTrack = track,
                queue = updatedQueue,
                isLoadingStream = false,
                audioSource = audioSource
            )
        }

        val mediaItem = buildMediaItem(track, mediaUri)
        val controller = mediaController
        if (controller != null) {
            pendingMediaItem = null
            fadeOutEnvelopeIfPlaying()
            controller.setPlaybackSpeed(_playbackState.value.playbackSpeed)
            syncRepeatModeToController(_playbackState.value.repeatMode)
            if (startPosMs > 0L) {
                controller.setMediaItem(mediaItem, startPosMs)
            } else {
                controller.setMediaItem(mediaItem)
            }
            controller.prepare()
            controller.play()
            fadeInEnvelope()
            syncUpcomingMediaItemsToController()
            schedulePrefetchWindow()
        } else {
            pendingMediaItem = mediaItem to startPosMs
            pendingRestorePositionMs = startPosMs
            connectController()
        }
    }

    private fun loadAndPlayAtIndex(
        index: Int,
        startPositionMs: Long = 0L,
        forceRefreshStream: Boolean = false
    ) {
        autoplayJob?.cancel()
        prefetchJob?.cancel()
        hasUserPlaybackStarted = true
        val queue = _playbackState.value.queue
        val track = queue.getOrNull(index) ?: return
        if (!forceRefreshStream && retriedExpiredStreamTrackId != null && retriedExpiredStreamTrackId != track.id) {
            retriedExpiredStreamTrackId = null
        }
        if (forceRefreshStream || activeTrackIdForCandidates != track.id) {
            activeTrackIdForCandidates = track.id
            activeStreamCandidates = emptyList()
            activeCandidateIndex = 0
        }

        recordedCompletionTrackId = null
        replaySignalRecordedForCurrentTrack = false
        smartRecommendationEngine?.markHeardInSession(track.id)

        resolveJob?.cancel()
        resolveJob = scope.launch {
            val initialDur = track.durationSeconds * 1000L
            val clampedStartPos = startPositionMs.coerceAtLeast(0L)
            _playbackProgress.value = PlaybackProgress(positionMs = clampedStartPos, durationMs = initialDur)
            _playbackState.update {
                it.copy(
                    currentTrack = track,
                    currentIndex = index,
                    isLoadingStream = true,
                    positionMs = clampedStartPos,
                    durationMs = initialDur,
                    errorMessage = null
                )
            }
            schedulePersistPlaybackState()

            val offlinePath = track.localFilePath?.takeIf { File(it).exists() }
                ?: libraryRepository.getDownloadedFilePath(track.id)

            val cachedRemoteUrl = track.streamUrl
                ?.takeIf { it.isNotBlank() }
                ?.also { candidate ->
                    if (!isAllowedRemoteStreamUrl(candidate)) {
                        securityStatusTracker?.recordBlockedInsecureConnection(candidate)
                    }
                }
                ?.takeIf(::isAllowedRemoteStreamUrl)

            val playableResult: Result<Pair<Uri, PlaybackAudioSource>> = if (!offlinePath.isNullOrBlank()) {
                Result.success(Uri.fromFile(File(offlinePath)) to PlaybackAudioSource.OFFLINE)
            } else if (!forceRefreshStream && cachedRemoteUrl != null) {
                if (activeStreamCandidates.isEmpty()) {
                    activeStreamCandidates = listOf(StreamCandidate(url = cachedRemoteUrl, source = "cached"))
                    activeCandidateIndex = 0
                }
                Result.success(Uri.parse(cachedRemoteUrl) to resolveRemoteAudioSource(track.id))
            } else {
                val quality = settingsRepository.settings.first().audioQuality
                youTubeRepository.getAudioStreamCandidates(
                    videoId = track.id,
                    audioQuality = quality,
                    forceRefresh = forceRefreshStream
                ).fold(
                    onSuccess = { rawCandidates ->
                        val safeCandidates = rawCandidates.filter { candidate ->
                            val allowed = isAllowedRemoteStreamUrl(candidate.url)
                            if (!allowed) securityStatusTracker?.recordBlockedInsecureConnection(candidate.url)
                            allowed
                        }
                        if (safeCandidates.isNotEmpty()) {
                            activeTrackIdForCandidates = track.id
                            activeStreamCandidates = safeCandidates
                            activeCandidateIndex = 0
                            Result.success(Uri.parse(safeCandidates.first().url) to resolveRemoteAudioSource(track.id))
                        } else {
                            Result.failure(
                                javax.net.ssl.SSLPeerUnverifiedException(
                                    "Заблокирован небезопасный аудиопоток без HTTPS"
                                )
                            )
                        }
                    },
                    onFailure = { Result.failure(it) }
                )
            }

            playableResult.fold(
                onSuccess = { (mediaUri, audioSource) ->
                    val resolvedTrack = track.copy(
                        localFilePath = offlinePath ?: track.localFilePath,
                        streamUrl = if (offlinePath == null) mediaUri.toString() else track.streamUrl
                    )
                    playResolvedMedia(
                        track = resolvedTrack,
                        index = index,
                        mediaUri = mediaUri,
                        startPosMs = clampedStartPos,
                        audioSource = audioSource
                    )
                    ensureInfiniteQueueAhead()
                    scope.launch {
                        libraryRepository.recordPlayback(resolvedTrack)
                    }
                },
                onFailure = { throwable ->
                    stalledOnNetwork = !networkMonitor.isOnline.value
                    _playbackState.update {
                        it.copy(
                            isLoadingStream = false,
                            isBuffering = false,
                            isPlaying = false,
                            errorMessage = if (stalledOnNetwork) {
                                "Офлайн: скачайте треки для прослушивания без сети."
                            } else {
                                FriendlyErrorMapper.map(throwable, "Не удалось загрузить аудиопоток")
                            }
                        )
                    }
                }
            )
        }
    }

    fun retryCurrentTrack() {
        val state = _playbackState.value
        val idx = state.currentIndex
        val track = state.currentTrack
        if (idx !in state.queue.indices || track == null) {
            if (track != null) playTrack(track, state.queue.ifEmpty { listOf(track) })
            return
        }
        val resumePos = (mediaController?.currentPosition?.takeIf { it > 0L }
            ?: pendingRestorePositionMs.takeIf { it > 0L }
            ?: state.positionMs).coerceAtLeast(0L)
        pendingRestorePositionMs = 0L
        retriedExpiredStreamTrackId = null
        activeTrackIdForCandidates = track.id
        activeStreamCandidates = emptyList()
        activeCandidateIndex = 0
        track.streamUrl?.let { youTubeRepository.reportFailedStreamUrl(track.id, it) }
        val clearedQueue = state.queue.map {
            if (it.id == track.id) it.copy(streamUrl = null) else it
        }
        _playbackState.update {
            it.copy(
                currentTrack = track.copy(streamUrl = null),
                queue = clearedQueue,
                errorMessage = null
            )
        }
        loadAndPlayAtIndex(idx, resumePos, forceRefreshStream = true)
    }

    suspend fun awaitReadyAndTogglePlayPause() {
        initialRestoreJob?.join()
        togglePlayPause()
    }

    suspend fun awaitReadyAndSkipNext() {
        initialRestoreJob?.join()
        skipNext()
    }

    suspend fun awaitReadyAndSkipPrevious() {
        initialRestoreJob?.join()
        skipPrevious()
    }

    fun togglePlayPause() {
        val controller = mediaController
        val state = _playbackState.value
        if (controller == null) {
            val idx = state.currentIndex
            if (idx in state.queue.indices) {
                val resumePos = pendingRestorePositionMs.takeIf { it > 0L } ?: state.positionMs
                pendingRestorePositionMs = 0L
                retriedExpiredStreamTrackId = null
                loadAndPlayAtIndex(idx, resumePos, forceRefreshStream = state.errorMessage != null)
            } else {
                connectController()
            }
            return
        }
        if (controller.isPlaying) {
            autoplayJob?.cancel()
            transitionVolumeJob?.cancel()
            controller.pause()
        } else if (state.errorMessage != null ||
            controller.playerError != null ||
            (controller.playbackState == Player.STATE_IDLE && state.currentIndex in state.queue.indices)
        ) {
            val idx = state.currentIndex
            if (idx in state.queue.indices) {
                val resumePos = (controller.currentPosition.takeIf { it > 0L }
                    ?: pendingRestorePositionMs.takeIf { it > 0L }
                    ?: state.positionMs).coerceAtLeast(0L)
                pendingRestorePositionMs = 0L
                retriedExpiredStreamTrackId = null
                loadAndPlayAtIndex(idx, resumePos, forceRefreshStream = true)
            } else {
                val current = state.currentTrack ?: return
                playTrack(current, state.queue)
            }
        } else if (controller.mediaItemCount > 0) {
            controller.play()
            fadeInEnvelope(durationMs = 160L)
        } else {
            val idx = state.currentIndex
            if (idx in state.queue.indices) {
                val resumePos = pendingRestorePositionMs.takeIf { it > 0L } ?: state.positionMs
                pendingRestorePositionMs = 0L
                loadAndPlayAtIndex(idx, resumePos)
            } else {
                val current = state.currentTrack ?: return
                playTrack(current, state.queue)
            }
        }
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceAtLeast(0L)
        pendingRestorePositionMs = if (mediaController?.mediaItemCount == 0) clamped else 0L
        mediaController?.seekTo(clamped)
        val dur = _playbackProgress.value.durationMs.takeIf { it > 0L } ?: _playbackState.value.durationMs
        _playbackProgress.value = PlaybackProgress(positionMs = clamped, durationMs = dur)
        _playbackState.update { it.copy(positionMs = clamped) }
        schedulePersistPlaybackState()
    }

    fun skipNext() {
        recordManualSkipFeedbackAndSoftRerankIfNeeded()

        val state = _playbackState.value
        if (state.queue.isEmpty()) return

        val nextIndex = when {
            state.shuffleEnabled && state.queue.size > 1 -> {
                shuffleBag.nextIndex(state.queue.size, state.currentIndex, state.repeatMode) ?: run {
                    triggerAutoplayRadio()
                    return
                }
            }
            state.currentIndex + 1 < state.queue.size -> state.currentIndex + 1
            state.repeatMode == RepeatMode.ALL -> 0
            else -> {
                triggerAutoplayRadio()
                return
            }
        }
        loadAndPlayAtIndex(nextIndex)
    }

    fun skipPrevious() {
        val state = _playbackState.value
        val currentPos = mediaController?.currentPosition ?: state.positionMs
        if (currentPos > 3000L) {
            seekTo(0L)
            val track = state.currentTrack
            if (track != null && !replaySignalRecordedForCurrentTrack) {
                replaySignalRecordedForCurrentTrack = true
                tasteSignalTracker?.recordSignalAsync(track, ImplicitSignalType.REPEAT_PLAY)
            }
            return
        }
        if (state.queue.isEmpty()) return
        val prevIndex = if (state.shuffleEnabled && state.queue.size > 1) {
            shuffleBag.previousIndex(state.queue.size, state.currentIndex, state.repeatMode) ?: 0
        } else {
            when {
                state.currentIndex - 1 >= 0 -> state.currentIndex - 1
                state.repeatMode == RepeatMode.ALL -> state.queue.lastIndex
                else -> 0
            }
        }
        loadAndPlayAtIndex(prevIndex)
    }

    fun toggleShuffle() {
        val state = _playbackState.value
        val nextShuffle = !state.shuffleEnabled
        if (nextShuffle) {
            shuffleBag.reset(state.queue.size, state.currentIndex)
        }
        _playbackState.update { it.copy(shuffleEnabled = nextShuffle) }
        schedulePersistPlaybackState()
        syncUpcomingMediaItemsToController()
    }

    fun cycleRepeatMode() {
        var newMode = RepeatMode.OFF
        _playbackState.update { state ->
            newMode = when (state.repeatMode) {
                RepeatMode.OFF -> RepeatMode.ALL
                RepeatMode.ALL -> RepeatMode.ONE
                RepeatMode.ONE -> RepeatMode.OFF
            }
            state.copy(repeatMode = newMode)
        }
        syncRepeatModeToController(newMode)
        syncUpcomingMediaItemsToController()
        schedulePersistPlaybackState()
        if (newMode == RepeatMode.OFF) {
            ensureInfiniteQueueAhead()
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        mediaController?.setPlaybackSpeed(clamped)
        _playbackState.update { it.copy(playbackSpeed = clamped) }
        schedulePersistPlaybackState()
    }

    fun startSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        if (minutes <= 0) {
            cancelSleepTimer()
            return
        }
        currentSleepFadeVolume = 1f
        applyEffectiveVolume()
        val totalMs = minutes * 60_000L
        val fadeWindowMs = SLEEP_FADE_DURATION_MS
        sleepTimerJob = scope.launch {
            var remainingMs = totalMs
            var lastReportedSec = -1L
            while (remainingMs > 0L && isActive) {
                val sec = (remainingMs + 999L) / 1_000L
                if (sec != lastReportedSec) {
                    lastReportedSec = sec
                    _playbackState.update { it.copy(sleepTimerRemainingMs = remainingMs) }
                }
                if (remainingMs <= fadeWindowMs) {
                    val tickDelay = remainingMs.coerceAtMost(VOLUME_RAMP_STEP_MS * 4)
                    val progress = (remainingMs.toFloat() / fadeWindowMs.toFloat()).coerceIn(0f, 1f)
                    currentSleepFadeVolume = (progress * progress).coerceIn(0f, 1f)
                    applyEffectiveVolume()
                    delay(tickDelay)
                    remainingMs -= tickDelay
                } else {
                    if (currentSleepFadeVolume < 1f) {
                        currentSleepFadeVolume = 1f
                        applyEffectiveVolume()
                    }
                    val tickDelay = (remainingMs - fadeWindowMs).coerceAtMost(1_000L)
                    delay(tickDelay)
                    remainingMs -= tickDelay
                }
            }
            transitionVolumeJob?.cancel()
            mediaController?.pause()
            currentSleepFadeVolume = 1f
            currentEnvelopeVolume = 1f
            applyEffectiveVolume()
            _playbackState.update { it.copy(sleepTimerRemainingMs = null) }
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        currentSleepFadeVolume = 1f
        applyEffectiveVolume()
        _playbackState.update { it.copy(sleepTimerRemainingMs = null) }
    }

    fun clearError() {
        _playbackState.update { it.copy(errorMessage = null) }
    }

    private fun recordManualSkipFeedbackAndSoftRerankIfNeeded() {
        val state = _playbackState.value
        val currentTrack = state.currentTrack ?: return
        if (state.errorMessage != null) return

        val pos = (mediaController?.currentPosition ?: state.positionMs).coerceAtLeast(0L)
        val dur = (mediaController?.duration?.takeIf { it > 0L } ?: state.durationMs).coerceAtLeast(0L)
        val isQuickSkip = pos < QUICK_SKIP_THRESHOLD_MS ||
            (dur > 0L && pos < (dur * QUICK_SKIP_RATIO).toLong())

        when {
            isQuickSkip -> {
                tasteSignalTracker?.recordSignalAsync(currentTrack, ImplicitSignalType.QUICK_SKIP)
                smartRecommendationEngine?.markHeardInSession(currentTrack.id)
                consecutiveQuickSkips++
                recentQuickSkippedTracks.addLast(currentTrack)
                while (recentQuickSkippedTracks.size > MAX_RECENT_SKIP_HISTORY) {
                    recentQuickSkippedTracks.removeFirst()
                }
                if (consecutiveQuickSkips >= SOFT_RERANK_SKIP_THRESHOLD) {
                    applySoftRealtimeRerank(seedTrack = currentTrack)
                }
            }
            dur > 0L && pos < (dur * COMPLETE_PLAY_RATIO).toLong() -> {
                tasteSignalTracker?.recordSignalAsync(currentTrack, ImplicitSignalType.PARTIAL_SKIP)
                smartRecommendationEngine?.markHeardInSession(currentTrack.id)
                consecutiveQuickSkips = 0
                recentQuickSkippedTracks.clear()
            }
            else -> {
                if (dur > 0L && recordedCompletionTrackId != currentTrack.id) {
                    recordedCompletionTrackId = currentTrack.id
                    tasteSignalTracker?.recordSignalAsync(currentTrack, ImplicitSignalType.COMPLETE_PLAY)
                }
                consecutiveQuickSkips = 0
                recentQuickSkippedTracks.clear()
            }
        }
    }

    private fun applySoftRealtimeRerank(seedTrack: Track) {
        val engine = smartRecommendationEngine ?: return
        val state = _playbackState.value
        val curIdx = state.currentIndex
        if (curIdx !in state.queue.indices || curIdx >= state.queue.lastIndex) {
            ensureInfiniteQueueAhead(forceContrast = true)
            return
        }
        val prefix = state.queue.subList(0, curIdx + 1)
        val upcoming = state.queue.subList(curIdx + 1, state.queue.size)
        val shiftedUpcoming = engine.softRerankUpcoming(
            upcomingTracks = upcoming,
            seedTrack = seedTrack,
            recentSkippedTracks = recentQuickSkippedTracks.toList()
        )
        if (shiftedUpcoming != upcoming) {
            _playbackState.update {
                it.copy(queue = prefix + shiftedUpcoming)
            }
            schedulePersistPlaybackState()
            syncUpcomingMediaItemsToController()
            schedulePrefetchWindow()
        }
        if (state.repeatMode == RepeatMode.OFF && networkMonitor.isOnline.value) {
            ensureInfiniteQueueAhead(forceContrast = true)
        }
    }

    private fun onTrackCompleted() {
        val state = _playbackState.value
        val finishedTrack = state.currentTrack
        if (finishedTrack != null && recordedCompletionTrackId != finishedTrack.id) {
            recordedCompletionTrackId = finishedTrack.id
            tasteSignalTracker?.recordSignalAsync(finishedTrack, ImplicitSignalType.COMPLETE_PLAY)
        }
        consecutiveQuickSkips = 0
        recentQuickSkippedTracks.clear()

        if (state.repeatMode == RepeatMode.ONE) {
            seekTo(0L)
            mediaController?.play()
            if (finishedTrack != null) {
                tasteSignalTracker?.recordSignalAsync(finishedTrack, ImplicitSignalType.REPEAT_PLAY)
            }
            return
        }
        val nextIndex = when {
            state.shuffleEnabled && state.queue.size > 1 ->
                shuffleBag.nextIndex(state.queue.size, state.currentIndex, state.repeatMode)
            state.currentIndex + 1 < state.queue.size -> state.currentIndex + 1
            state.repeatMode == RepeatMode.ALL && state.queue.isNotEmpty() -> 0
            else -> null
        }
        if (nextIndex != null) {
            loadAndPlayAtIndex(nextIndex)
        } else {
            triggerAutoplayRadio()
        }
    }

    private fun ensureInfiniteQueueAhead(forceContrast: Boolean = false) {
        val engine = smartRecommendationEngine ?: return
        val state = _playbackState.value
        val currentTrack = state.currentTrack ?: return
        if (state.repeatMode != RepeatMode.OFF) return
        if (!networkMonitor.isOnline.value) return

        val remaining = (state.queue.size - 1 - state.currentIndex).coerceAtLeast(0)
        if (remaining > INFINITE_QUEUE_TRIGGER_REMAINING && !forceContrast) return
        if (infiniteQueueJob?.isActive == true && !forceContrast) return

        infiniteQueueJob?.cancel()
        infiniteQueueJob = scope.launch {
            val autoplay = settingsRepository.settings.first().autoplayEnabled
            if (!autoplay || !networkMonitor.isOnline.value) return@launch

            val excludeIds = _playbackState.value.queue.map { it.id }.toSet()
            val generated = engine.generateNextQueueTracks(
                seedTrack = currentTrack,
                targetCount = INFINITE_BATCH_SIZE,
                excludeIds = excludeIds,
                recentSkippedTracks = recentQuickSkippedTracks.toList()
            )
            if (generated.isEmpty()) return@launch

            var addedAny = false
            _playbackState.update { latest ->
                if (latest.currentTrack?.id != currentTrack.id &&
                    latest.queue.none { it.id == currentTrack.id }
                ) {
                    return@update latest
                }
                val latestIds = latest.queue.map { it.id }.toSet()
                val fresh = generated.filterNot { it.id in latestIds }
                if (fresh.isEmpty()) return@update latest
                addedAny = true
                latest.copy(queue = latest.queue + fresh)
            }
            if (addedAny) {
                schedulePersistPlaybackState()
                schedulePrefetchWindow()
            }
        }
    }

    private fun triggerAutoplayRadio() {
        val currentTrack = _playbackState.value.currentTrack
        if (currentTrack == null) {
            _playbackState.update { it.copy(isPlaying = false, positionMs = 0L) }
            return
        }
        autoplayJob?.cancel()
        autoplayJob = scope.launch {
            val autoplay = settingsRepository.settings.first().autoplayEnabled
            if (!autoplay || !networkMonitor.isOnline.value) {
                _playbackState.update { it.copy(isPlaying = false, positionMs = 0L) }
                return@launch
            }
            val latestState = _playbackState.value
            val existingIds = latestState.queue.map { it.id }.toSet()
            val freshTracks = if (smartRecommendationEngine != null) {
                smartRecommendationEngine.generateNextQueueTracks(
                    seedTrack = currentTrack,
                    targetCount = INFINITE_BATCH_SIZE,
                    excludeIds = existingIds,
                    recentSkippedTracks = recentQuickSkippedTracks.toList()
                )
            } else {
                youTubeRepository.getRelatedTracks(currentTrack.id)
                    .getOrDefault(emptyList())
                    .filterNot { it.id in existingIds }
                    .take(INFINITE_BATCH_SIZE)
            }

            val updatedState = _playbackState.value
            if (updatedState.currentTrack?.id != currentTrack.id) return@launch
            val dedupedFresh = freshTracks.filterNot { track -> updatedState.queue.any { it.id == track.id } }
            if (dedupedFresh.isNotEmpty()) {
                val oldSize = updatedState.queue.size
                val expandedQueue = updatedState.queue + dedupedFresh
                _playbackState.update { it.copy(queue = expandedQueue) }
                loadAndPlayAtIndex(oldSize)
            } else {
                _playbackState.update { it.copy(isPlaying = false, positionMs = 0L) }
            }
        }
    }

    private fun currentPrefetchDepth(): Int =
        if (networkMonitor.isMetered.value) PREFETCH_COUNT_METERED else PREFETCH_COUNT_WIFI

    private fun schedulePrefetchWindow() {
        if (!networkMonitor.isOnline.value && audioCacheProvider == null) return
        prefetchJob?.cancel()
        prefetchJob = scope.launch {
            val state = _playbackState.value
            val curIdx = state.currentIndex
            if (curIdx !in state.queue.indices) return@launch
            val depth = currentPrefetchDepth()
            if (depth <= 0) return@launch

            val targetTrackIds = buildList {
                for (offset in 1..depth) {
                    val idx = curIdx + offset
                    if (idx in state.queue.indices) {
                        add(state.queue[idx].id)
                    }
                }
            }
            if (targetTrackIds.isEmpty()) return@launch

            val quality = settingsRepository.settings.first().audioQuality
            for (targetId in targetTrackIds) {
                if (!isActive) return@launch
                val currentSnapshot = _playbackState.value
                val track = currentSnapshot.queue.firstOrNull { it.id == targetId } ?: continue

                val offlinePath = track.localFilePath?.takeIf { File(it).exists() }
                    ?: libraryRepository.getDownloadedFilePath(track.id)

                if (!offlinePath.isNullOrBlank()) {
                    if (track.localFilePath != offlinePath) {
                        updateQueuedTrack(track.copy(localFilePath = offlinePath))
                    }
                    syncUpcomingMediaItemsToController()
                    continue
                }

                if (!networkMonitor.isOnline.value) continue

                val streamUrl = track.streamUrl?.takeIf { isAllowedRemoteStreamUrl(it) }
                    ?: youTubeRepository.getAudioStreamUrl(
                        videoId = track.id,
                        audioQuality = quality,
                        forceRefresh = false
                    ).getOrNull()?.takeIf { candidate ->
                        val allowed = isAllowedRemoteStreamUrl(candidate)
                        if (!allowed) securityStatusTracker?.recordBlockedInsecureConnection(candidate)
                        allowed
                    }
                    ?: continue

                if (track.streamUrl != streamUrl) {
                    updateQueuedTrack(track.copy(streamUrl = streamUrl))
                }
                audioCacheProvider?.prefetchTrackSegment(track.id, streamUrl)
                syncUpcomingMediaItemsToController()
            }
        }
    }

    private fun updateQueuedTrack(updatedTrack: Track) {
        _playbackState.update { state ->
            var changed = false
            val nextQueue = state.queue.map { existing ->
                if (existing.id == updatedTrack.id) {
                    changed = true
                    updatedTrack
                } else {
                    existing
                }
            }
            if (!changed) return@update state
            val nextCurrent = if (state.currentTrack?.id == updatedTrack.id) updatedTrack else state.currentTrack
            state.copy(currentTrack = nextCurrent, queue = nextQueue)
        }
    }

    private fun syncUpcomingMediaItemsToController() {
        val controller = mediaController ?: return
        if (controller.mediaItemCount == 0) return
        val state = _playbackState.value
        val curPlayerIdx = controller.currentMediaItemIndex
        if (curPlayerIdx < 0 || curPlayerIdx >= controller.mediaItemCount) return
        if (controller.getMediaItemAt(curPlayerIdx).mediaId != state.currentTrack?.id) return

        // Only pre-attach sequential upcoming MediaItems to ExoPlayer when gapless is enabled and not shuffling or looping one
        if (!gaplessEnabled || state.shuffleEnabled || state.repeatMode == RepeatMode.ONE) {
            if (controller.mediaItemCount > curPlayerIdx + 1) {
                controller.removeMediaItems(curPlayerIdx + 1, controller.mediaItemCount)
            }
            return
        }

        val depth = currentPrefetchDepth()
        val desiredItems = buildList {
            for (offset in 1..depth) {
                val upcomingTrack = state.queue.getOrNull(state.currentIndex + offset) ?: break
                val localUri = upcomingTrack.localFilePath
                    ?.takeIf { File(it).exists() }
                    ?.let { Uri.fromFile(File(it)) }
                val remoteUri = upcomingTrack.streamUrl
                    ?.takeIf { isAllowedRemoteStreamUrl(it) }
                    ?.let { Uri.parse(it) }
                val resolvedUri = localUri ?: remoteUri ?: break
                add(buildMediaItem(upcomingTrack, resolvedUri))
            }
        }

        val existingCount = controller.mediaItemCount - (curPlayerIdx + 1)
        val alreadyMatches = existingCount == desiredItems.size &&
            desiredItems.indices.all { i ->
                val existingItem = controller.getMediaItemAt(curPlayerIdx + 1 + i)
                val targetItem = desiredItems[i]
                existingItem.mediaId == targetItem.mediaId &&
                    existingItem.localConfiguration?.uri == targetItem.localConfiguration?.uri
            }
        if (alreadyMatches) return

        if (controller.mediaItemCount > curPlayerIdx + 1) {
            controller.removeMediaItems(curPlayerIdx + 1, controller.mediaItemCount)
        }
        if (desiredItems.isNotEmpty()) {
            controller.addMediaItems(desiredItems)
        }
    }

    private fun syncRepeatModeToController(repeatMode: RepeatMode) {
        val controller = mediaController ?: return
        controller.repeatMode = if (repeatMode == RepeatMode.ONE) {
            Player.REPEAT_MODE_ONE
        } else {
            Player.REPEAT_MODE_OFF
        }
    }

    private fun findTransitionedTrackIndex(state: PlaybackState, targetMediaId: String): Int? {
        val next = state.currentIndex + 1
        if (next in state.queue.indices && state.queue[next].id == targetMediaId) {
            return next
        }
        for (i in (state.currentIndex + 1).coerceAtLeast(0) until state.queue.size) {
            if (state.queue[i].id == targetMediaId) return i
        }
        val fallback = state.queue.indexOfFirst { it.id == targetMediaId }
        return fallback.takeIf { it >= 0 }
    }

    private fun isAllowedRemoteStreamUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return false
        val uri = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
    }

    private fun buildMediaItem(track: Track, mediaUri: Uri): MediaItem {
        val artworkUri = track.thumbnailUrl
            .takeIf { it.isNotBlank() && isAllowedRemoteStreamUrl(it) }
            ?.let { Uri.parse(it) }
        val mediaMetadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .apply { if (artworkUri != null) setArtworkUri(artworkUri) }
            .build()
        return MediaItem.Builder()
            .setMediaId(track.id)
            .setCustomCacheKey(track.id)
            .setUri(mediaUri)
            .setMediaMetadata(mediaMetadata)
            .build()
    }

    private fun startProgressLoop() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                val controller = mediaController
                if (controller != null) {
                    val pos = controller.currentPosition.coerceAtLeast(0L)
                    val dur = controller.duration.takeIf { it > 0 } ?: _playbackState.value.durationMs
                    val next = PlaybackProgress(positionMs = pos, durationMs = dur)
                    if (_playbackProgress.value != next) {
                        _playbackProgress.value = next
                    }
                    _playbackState.update { it.copy(positionMs = pos, durationMs = dur) }

                    val activeTrack = _playbackState.value.currentTrack
                    if (activeTrack != null &&
                        dur >= MIN_COMPLETION_DURATION_MS &&
                        pos >= (dur * COMPLETE_PLAY_RATIO).toLong() &&
                        recordedCompletionTrackId != activeTrack.id
                    ) {
                        recordedCompletionTrackId = activeTrack.id
                        consecutiveQuickSkips = 0
                        recentQuickSkippedTracks.clear()
                        tasteSignalTracker?.recordSignalAsync(activeTrack, ImplicitSignalType.COMPLETE_PLAY)
                    }

                    val now = System.currentTimeMillis()
                    if (now - lastPersistedPositionAtMs >= 5_000L) {
                        lastPersistedPositionAtMs = now
                        persistNow()
                    }
                }
                delay(500L)
            }
        }
    }

    private fun stopProgressLoop() {
        progressJob?.cancel()
    }

    private fun schedulePersistPlaybackState() {
        if (playbackPersistenceStore == null) return
        persistJob?.cancel()
        persistJob = scope.launch {
            delay(250L)
            persistNow()
        }
    }

    private suspend fun persistNow() {
        val store = playbackPersistenceStore ?: return
        val snapshot = buildPersistedSnapshot()
        store.savePlaybackState(snapshot)
    }

    private fun buildPersistedSnapshot(): PersistedPlaybackState {
        val state = _playbackState.value
        val currentPos = mediaController?.currentPosition?.coerceAtLeast(0L) ?: state.positionMs
        return PersistedPlaybackState(
            queue = state.queue,
            currentIndex = state.currentIndex,
            positionMs = currentPos,
            shuffleEnabled = state.shuffleEnabled,
            repeatMode = state.repeatMode,
            playbackSpeed = state.playbackSpeed
        )
    }

    suspend fun getPersistedStateSnapshot(): PersistedPlaybackState {
        initialRestoreJob?.join()
        return buildPersistedSnapshot()
    }

    suspend fun applyRestoredState(restored: PersistedPlaybackState) {
        hasUserPlaybackStarted = true
        mediaController?.stop()
        mediaController?.clearMediaItems()
        applyRestoredStateInternal(restored)
        playbackPersistenceStore?.savePlaybackState(buildPersistedSnapshot())
    }

    private companion object {
        const val PREFETCH_COUNT_WIFI = 3
        const val PREFETCH_COUNT_METERED = 1
        const val INFINITE_QUEUE_TRIGGER_REMAINING = 2
        const val INFINITE_BATCH_SIZE = 10
        const val QUICK_SKIP_THRESHOLD_MS = 15_000L
        const val QUICK_SKIP_RATIO = 0.15f
        const val COMPLETE_PLAY_RATIO = 0.75f
        const val MIN_COMPLETION_DURATION_MS = 15_000L
        const val SOFT_RERANK_SKIP_THRESHOLD = 2
        const val MAX_RECENT_SKIP_HISTORY = 4
        const val TRACK_FADE_OUT_MS = 140L
        const val TRACK_FADE_IN_MS = 240L
        const val VOLUME_RAMP_STEP_MS = 25L
        const val SLEEP_FADE_DURATION_MS = 8_000L
    }
}
