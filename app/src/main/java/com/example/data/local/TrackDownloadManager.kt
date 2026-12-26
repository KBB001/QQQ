package com.example.data.local

import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.core.common.FriendlyErrorMapper
import com.example.domain.model.DownloadQueueItem
import com.example.domain.model.DownloadQueueStatus
import com.example.domain.model.Track
import com.example.domain.model.TrackDownloadProgress
import com.example.domain.repository.LibraryRepository
import com.example.domain.repository.SettingsRepository
import com.example.domain.repository.YouTubeRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TrackDownloadManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val youTubeRepository: YouTubeRepository,
    private val libraryRepository: LibraryRepository,
    private val settingsRepository: SettingsRepository
) {
    private data class QueuedRequest(
        val track: Track,
        val attemptId: Long,
        val deferred: CompletableDeferred<Result<Unit>>
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val requestQueue = Channel<QueuedRequest>(Channel.UNLIMITED)
    private val cancelledIds = ConcurrentHashMap.newKeySet<String>()
    private val pendingWaiters = ConcurrentHashMap<String, CompletableDeferred<Result<Unit>>>()
    private val activeAttemptIds = ConcurrentHashMap<String, Long>()
    private val attemptSequence = AtomicLong(0L)
    private val queueStateLock = Any()

    @Volatile
    private var activeTrackId: String? = null
    @Volatile
    private var activeDownloadJob: Job? = null

    private val _downloadingIds = MutableStateFlow<Set<String>>(emptySet())
    val downloadingIds: StateFlow<Set<String>> = _downloadingIds.asStateFlow()

    private val _downloadProgress = MutableStateFlow<Map<String, TrackDownloadProgress>>(emptyMap())
    val downloadProgress: StateFlow<Map<String, TrackDownloadProgress>> = _downloadProgress.asStateFlow()

    private val _isBatchDownloading = MutableStateFlow(false)
    val isBatchDownloading: StateFlow<Boolean> = _isBatchDownloading.asStateFlow()

    private val _queueItems = MutableStateFlow<List<DownloadQueueItem>>(emptyList())
    val queueItems: StateFlow<List<DownloadQueueItem>> = _queueItems.asStateFlow()

    private val offlineDir: File
        get() = File(context.filesDir, "offline_tracks").apply { mkdirs() }

    init {
        scope.launch {
            cleanupOrphanedTempFiles()
            for (req in requestQueue) {
                val track = req.track
                val isCancelledOrSuperseded = synchronized(queueStateLock) {
                    val activeToken = activeAttemptIds[track.id]
                    val cancelled = track.id in cancelledIds
                    if (cancelled || activeToken != req.attemptId) {
                        if (activeToken == req.attemptId) {
                            activeAttemptIds.remove(track.id, req.attemptId)
                            cancelledIds.remove(track.id)
                            pendingWaiters.remove(track.id, req.deferred)
                            cleanupQueuedState(track.id)
                        }
                        true
                    } else {
                        false
                    }
                }
                if (isCancelledOrSuperseded) {
                    req.deferred.complete(Result.failure(CancellationException("Загрузка отменена")))
                    updateBatchFlag()
                    continue
                }

                val job = scope.launch {
                    val result = executeDownload(track, req.attemptId)
                    req.deferred.complete(result)
                }
                activeTrackId = track.id
                activeDownloadJob = job
                job.join()
                if (activeTrackId == track.id && activeDownloadJob === job) {
                    activeTrackId = null
                    activeDownloadJob = null
                }
                pendingWaiters.remove(track.id, req.deferred)
                updateBatchFlag()
            }
        }
    }

    private fun cleanupOrphanedTempFiles() {
        runCatching {
            offlineDir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".tmp") }
                ?.forEach { it.delete() }
        }
    }

    suspend fun downloadTrack(track: Track): Result<Unit> {
        val deferred = enqueueInternal(track)
        return deferred.await()
    }

    fun enqueueTrack(track: Track) {
        enqueueInternal(track)
    }

    fun enqueueBatch(tracks: List<Track>): Int {
        var added = 0
        tracks.distinctBy { it.id }.forEach { track ->
            val createdNew = enqueueIfAbsent(track, startService = false)
            if (createdNew) added++
        }
        if (added > 0) {
            updateBatchFlag()
            startForegroundServiceSafe()
        }
        return added
    }

    fun cancelDownload(trackId: String) {
        if (trackId.isBlank()) return
        val waiterToCancel = synchronized(queueStateLock) {
            cancelledIds.add(trackId)
            activeAttemptIds.remove(trackId)
            cleanupQueuedState(trackId)
            pendingWaiters.remove(trackId)
        }
        if (activeTrackId == trackId) {
            activeDownloadJob?.cancel(CancellationException("Загрузка отменена пользователем"))
        }
        waiterToCancel?.complete(
            Result.failure(CancellationException("Загрузка отменена"))
        )
        _queueItems.update { list -> list.filterNot { it.track.id == trackId && it.status != DownloadQueueStatus.COMPLETED } }
        updateBatchFlag()
    }

    fun cancelAllDownloads() {
        val waitersToCancel = synchronized(queueStateLock) {
            val ids = (_downloadingIds.value + pendingWaiters.keys + activeAttemptIds.keys).distinct()
            ids.forEach { id ->
                cancelledIds.add(id)
                activeAttemptIds.remove(id)
                cleanupQueuedState(id)
            }
            val removed = pendingWaiters.values.toList()
            pendingWaiters.clear()
            removed
        }
        activeDownloadJob?.cancel(CancellationException("Все загрузки отменены"))
        waitersToCancel.forEach { waiter ->
            waiter.complete(Result.failure(CancellationException("Загрузка отменена")))
        }
        _queueItems.update { list -> list.filter { it.status == DownloadQueueStatus.COMPLETED } }
        updateBatchFlag()
    }

    fun retryFailed(trackId: String) {
        val failed = _queueItems.value.firstOrNull {
            it.track.id == trackId && (it.status == DownloadQueueStatus.FAILED || it.status == DownloadQueueStatus.CANCELLED)
        } ?: return
        enqueueTrack(failed.track)
    }

    fun retryAllFailed(): Int {
        val failedTracks = _queueItems.value
            .filter { it.status == DownloadQueueStatus.FAILED || it.status == DownloadQueueStatus.CANCELLED }
            .map { it.track }
        return if (failedTracks.isEmpty()) 0 else enqueueBatch(failedTracks)
    }

    fun clearFinishedItems() {
        _queueItems.update { list ->
            list.filter {
                it.status == DownloadQueueStatus.QUEUED || it.status == DownloadQueueStatus.DOWNLOADING
            }
        }
    }

    private fun enqueueIfAbsent(track: Track, startService: Boolean): Boolean {
        val added = synchronized(queueStateLock) {
            val existing = pendingWaiters[track.id]
            if (existing != null && !existing.isCompleted) {
                false
            } else {
                enqueueLocked(track).let { req ->
                    requestQueue.trySend(req)
                }
                true
            }
        }
        if (added && startService) {
            updateBatchFlag()
            startForegroundServiceSafe()
        }
        return added
    }

    private fun enqueueInternal(track: Track): CompletableDeferred<Result<Unit>> {
        val (deferred, isNew) = synchronized(queueStateLock) {
            val existing = pendingWaiters[track.id]
            if (existing != null && !existing.isCompleted) {
                existing to false
            } else {
                val req = enqueueLocked(track)
                requestQueue.trySend(req)
                req.deferred to true
            }
        }
        if (isNew) {
            updateBatchFlag()
            startForegroundServiceSafe()
        }
        return deferred
    }

    private fun enqueueLocked(track: Track): QueuedRequest {
        cancelledIds.remove(track.id)
        val attemptId = attemptSequence.incrementAndGet()
        activeAttemptIds[track.id] = attemptId
        val deferred = CompletableDeferred<Result<Unit>>()
        pendingWaiters[track.id] = deferred

        _downloadingIds.update { it + track.id }
        _downloadProgress.update { map ->
            map + (track.id to TrackDownloadProgress(trackId = track.id, title = track.title))
        }
        upsertQueueItem(
            DownloadQueueItem(
                track = track,
                status = DownloadQueueStatus.QUEUED,
                fraction = 0f,
                downloadedBytes = 0L,
                totalBytes = -1L,
                errorMessage = null
            )
        )
        return QueuedRequest(track, attemptId, deferred)
    }

    private fun upsertQueueItem(item: DownloadQueueItem) {
        _queueItems.update { current ->
            val idx = current.indexOfFirst { it.track.id == item.track.id }
            if (idx >= 0) {
                current.toMutableList().apply { set(idx, item) }
            } else {
                (listOf(item) + current).take(MAX_QUEUE_HISTORY_ITEMS)
            }
        }
    }

    private fun updateQueueItem(
        trackId: String,
        transform: (DownloadQueueItem) -> DownloadQueueItem
    ) {
        _queueItems.update { current ->
            val idx = current.indexOfFirst { it.track.id == trackId }
            if (idx < 0) {
                current
            } else {
                current.toMutableList().apply { set(idx, transform(get(idx))) }
            }
        }
    }

    private fun updateBatchFlag() {
        _isBatchDownloading.value = _downloadingIds.value.size > 1
    }

    private fun cleanupQueuedState(trackId: String) {
        _downloadingIds.update { it - trackId }
        _downloadProgress.update { it - trackId }
    }

    private fun isAttemptCancelled(trackId: String, attemptId: Long): Boolean {
        return trackId in cancelledIds || activeAttemptIds[trackId] != attemptId
    }

    private fun startForegroundServiceSafe() {
        runCatching {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = DownloadForegroundService.ACTION_START_OR_SYNC
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    private suspend fun executeDownload(track: Track, attemptId: Long): Result<Unit> {
        var tempFile: File? = null
        try {
            updateQueueItem(track.id) {
                it.copy(
                    status = DownloadQueueStatus.DOWNLOADING,
                    errorMessage = null,
                    updatedAtMs = System.currentTimeMillis()
                )
            }
            val quality = settingsRepository.settings.first().audioQuality
            val cachedUrl = track.streamUrl?.takeIf { it.startsWith("https://", ignoreCase = true) }
            val candidates = if (cachedUrl != null) {
                listOf(cachedUrl)
            } else {
                youTubeRepository.getAudioStreamCandidates(track.id, quality)
                    .getOrThrow()
                    .map { it.url }
            }

            val safeTrackId = track.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
                .ifBlank { "track_${track.id.hashCode()}" }
            val dir = offlineDir
            val baseCanonical = dir.canonicalPath + File.separator
            tempFile = File(dir, "${safeTrackId}_${attemptId}.tmp")
            require(tempFile.canonicalPath.startsWith(baseCanonical)) {
                "Некорректный путь сохранения трека"
            }

            var detectedExtension = "m4a"
            var downloadedSuccessfully = false
            var lastError: Exception? = null

            for (url in candidates) {
                if (isAttemptCancelled(track.id, attemptId)) {
                    throw CancellationException("Загрузка отменена")
                }
                try {
                    detectedExtension = downloadToTempFile(
                        trackId = track.id,
                        attemptId = attemptId,
                        trackTitle = track.title,
                        streamUrl = url,
                        tempFile = tempFile
                    )
                    downloadedSuccessfully = true
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    youTubeRepository.reportFailedStreamUrl(track.id, url)
                    lastError = e
                    if (tempFile.exists()) tempFile.delete()
                }
            }

            if (!downloadedSuccessfully && cachedUrl != null) {
                val freshCandidates = youTubeRepository
                    .getAudioStreamCandidates(track.id, quality, forceRefresh = true)
                    .getOrThrow()
                    .map { it.url }
                for (url in freshCandidates) {
                    if (isAttemptCancelled(track.id, attemptId)) {
                        throw CancellationException("Загрузка отменена")
                    }
                    try {
                        detectedExtension = downloadToTempFile(
                            trackId = track.id,
                            attemptId = attemptId,
                            trackTitle = track.title,
                            streamUrl = url,
                            tempFile = tempFile
                        )
                        downloadedSuccessfully = true
                        break
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        youTubeRepository.reportFailedStreamUrl(track.id, url)
                        lastError = e
                        if (tempFile.exists()) tempFile.delete()
                    }
                }
            }

            if (!downloadedSuccessfully) {
                throw lastError ?: IOException("Не удалось скачать аудиопоток")
            }

            if (!tempFile.exists() || tempFile.length() < MIN_VALID_AUDIO_BYTES) {
                throw IOException("Скачанный аудиофайл пуст или повреждён")
            }

            if (isAttemptCancelled(track.id, attemptId)) {
                throw CancellationException("Загрузка отменена")
            }

            val targetFile = File(dir, "$safeTrackId.$detectedExtension")
            require(targetFile.canonicalPath.startsWith(baseCanonical)) {
                "Некорректный путь сохранения трека"
            }

            // Clean up any stale file with old extension before finalizing
            SUPPORTED_AUDIO_EXTENSIONS.forEach { ext ->
                if (ext != detectedExtension) {
                    val stale = File(dir, "$safeTrackId.$ext")
                    if (stale.exists()) stale.delete()
                }
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            val savedSize = targetFile.length()
            if (!targetFile.exists() || savedSize < MIN_VALID_AUDIO_BYTES) {
                targetFile.delete()
                throw IOException("Не удалось сохранить аудиофайл на устройство")
            }

            libraryRepository.saveDownloadedTrack(
                track = track,
                filePath = targetFile.absolutePath,
                fileSizeBytes = savedSize
            )
            updateQueueItem(track.id) {
                it.copy(
                    status = DownloadQueueStatus.COMPLETED,
                    fraction = 1f,
                    downloadedBytes = savedSize,
                    totalBytes = savedSize,
                    errorMessage = null,
                    updatedAtMs = System.currentTimeMillis()
                )
            }
            return Result.success(Unit)
        } catch (e: CancellationException) {
            updateQueueItem(track.id) {
                it.copy(
                    status = DownloadQueueStatus.CANCELLED,
                    updatedAtMs = System.currentTimeMillis()
                )
            }
            return Result.failure(e)
        } catch (e: Exception) {
            val friendly = FriendlyErrorMapper.map(e, "Не удалось скачать трек")
            updateQueueItem(track.id) {
                it.copy(
                    status = DownloadQueueStatus.FAILED,
                    errorMessage = friendly,
                    updatedAtMs = System.currentTimeMillis()
                )
            }
            return Result.failure(IOException(friendly, e))
        } finally {
            if (tempFile?.exists() == true) {
                tempFile.delete()
            }
            synchronized(queueStateLock) {
                if (activeAttemptIds[track.id] == attemptId) {
                    activeAttemptIds.remove(track.id, attemptId)
                    cancelledIds.remove(track.id)
                    cleanupQueuedState(track.id)
                }
            }
        }
    }

    private fun downloadToTempFile(
        trackId: String,
        attemptId: Long,
        trackTitle: String,
        streamUrl: String,
        tempFile: File
    ): String {
        require(streamUrl.startsWith("https://", ignoreCase = true)) {
            "Небезопасная ссылка на аудиопоток"
        }
        val request = Request.Builder().url(streamUrl).build()
        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw DownloadHttpException(
                    response.code,
                    "Ошибка загрузки (HTTP ${response.code})"
                )
            }
            val contentType = response.header("Content-Type")
            if (!isValidAudioContentType(contentType)) {
                throw IOException("Сервер вернул некорректный формат файла")
            }
            val extension = determineExtensionFromContentType(contentType)
            val body = response.body ?: throw IOException("Сервер вернул пустой аудиопоток")
            val totalBytes = body.contentLength()
            var downloadedBytes = 0L
            var lastEmittedMs = 0L
            val buffer = ByteArray(8192)

            body.byteStream().use { input ->
                tempFile.outputStream().use { output ->
                    while (true) {
                        if (isAttemptCancelled(trackId, attemptId)) {
                            throw CancellationException("Загрузка отменена")
                        }
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloadedBytes += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmittedMs >= PROGRESS_EMIT_INTERVAL_MS ||
                            (totalBytes > 0L && downloadedBytes >= totalBytes)
                        ) {
                            lastEmittedMs = now
                            val fraction = if (totalBytes > 0L) {
                                (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            if (!isAttemptCancelled(trackId, attemptId)) {
                                _downloadProgress.update { map ->
                                    map + (
                                        trackId to TrackDownloadProgress(
                                            trackId = trackId,
                                            title = trackTitle,
                                            fraction = fraction,
                                            downloadedBytes = downloadedBytes,
                                            totalBytes = totalBytes
                                        )
                                        )
                                }
                                updateQueueItem(trackId) {
                                    it.copy(
                                        status = DownloadQueueStatus.DOWNLOADING,
                                        fraction = fraction,
                                        downloadedBytes = downloadedBytes,
                                        totalBytes = totalBytes,
                                        updatedAtMs = now
                                    )
                                }
                            }
                        }
                    }
                    output.flush()
                }
            }
            if (!isDownloadComplete(downloadedBytes = downloadedBytes, expectedTotalBytes = totalBytes)) {
                throw IOException("Загрузка прервана до завершения передачи файла")
            }
            return extension
        }
    }

    private class DownloadHttpException(val code: Int, message: String) : IOException(message)

    suspend fun removeDownload(trackId: String) {
        cancelDownload(trackId)
        libraryRepository.deleteDownloadedTrack(trackId)
    }

    companion object {
        internal const val MIN_VALID_AUDIO_BYTES = 16L * 1024L
        private const val PROGRESS_EMIT_INTERVAL_MS = 180L
        private const val MAX_QUEUE_HISTORY_ITEMS = 120
        internal val SUPPORTED_AUDIO_EXTENSIONS = listOf("m4a", "webm", "mp3", "ogg")

        internal fun isDownloadComplete(downloadedBytes: Long, expectedTotalBytes: Long): Boolean {
            if (downloadedBytes < MIN_VALID_AUDIO_BYTES) return false
            if (expectedTotalBytes > 0L && downloadedBytes < expectedTotalBytes) return false
            return true
        }

        internal fun isValidAudioContentType(contentType: String?): Boolean {
            val clean = contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
            if (clean.isBlank()) return true
            if (clean.startsWith("audio/") || clean == "application/octet-stream") return true
            if (clean.startsWith("video/webm") || clean.startsWith("video/mp4")) return true
            return false
        }

        internal fun determineExtensionFromContentType(contentType: String?): String {
            val clean = contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
            return when {
                clean.contains("webm") -> "webm"
                clean.contains("mpeg") || clean.contains("mp3") -> "mp3"
                clean.contains("ogg") || clean.contains("opus") -> "ogg"
                else -> "m4a"
            }
        }
    }
}
