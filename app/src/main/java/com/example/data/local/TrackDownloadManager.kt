package com.example.data.local

import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.core.common.FriendlyErrorMapper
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
        val deferred: CompletableDeferred<Result<Unit>>
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val requestQueue = Channel<QueuedRequest>(Channel.UNLIMITED)
    private val cancelledIds = ConcurrentHashMap.newKeySet<String>()
    private val pendingWaiters = ConcurrentHashMap<String, CompletableDeferred<Result<Unit>>>()
    private var activeTrackId: String? = null
    private var activeDownloadJob: Job? = null

    private val _downloadingIds = MutableStateFlow<Set<String>>(emptySet())
    val downloadingIds: StateFlow<Set<String>> = _downloadingIds.asStateFlow()

    private val _downloadProgress = MutableStateFlow<Map<String, TrackDownloadProgress>>(emptyMap())
    val downloadProgress: StateFlow<Map<String, TrackDownloadProgress>> = _downloadProgress.asStateFlow()

    private val _isBatchDownloading = MutableStateFlow(false)
    val isBatchDownloading: StateFlow<Boolean> = _isBatchDownloading.asStateFlow()

    private val offlineDir: File
        get() = File(context.filesDir, "offline_tracks").apply { mkdirs() }

    init {
        scope.launch {
            for (req in requestQueue) {
                val track = req.track
                if (cancelledIds.remove(track.id)) {
                    cleanupQueuedState(track.id)
                    req.deferred.complete(Result.failure(CancellationException("Загрузка отменена")))
                    updateBatchFlag()
                    continue
                }
                val job = scope.launch {
                    val result = executeDownload(track)
                    req.deferred.complete(result)
                }
                activeTrackId = track.id
                activeDownloadJob = job
                job.join()
                if (activeTrackId == track.id) {
                    activeTrackId = null
                    activeDownloadJob = null
                }
                pendingWaiters.remove(track.id)
                updateBatchFlag()
            }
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
            if (!_downloadingIds.value.contains(track.id)) {
                enqueueInternal(track)
                added++
            }
        }
        updateBatchFlag()
        return added
    }

    fun cancelDownload(trackId: String) {
        if (trackId.isBlank()) return
        cancelledIds.add(trackId)
        if (activeTrackId == trackId) {
            activeDownloadJob?.cancel(CancellationException("Загрузка отменена пользователем"))
        }
        pendingWaiters.remove(trackId)?.complete(
            Result.failure(CancellationException("Загрузка отменена"))
        )
        cleanupQueuedState(trackId)
        updateBatchFlag()
    }

    fun cancelAllDownloads() {
        val ids = _downloadingIds.value.toList()
        ids.forEach { cancelledIds.add(it) }
        activeDownloadJob?.cancel(CancellationException("Все загрузки отменены"))
        ids.forEach { id ->
            pendingWaiters.remove(id)?.complete(
                Result.failure(CancellationException("Загрузка отменена"))
            )
            cleanupQueuedState(id)
        }
        updateBatchFlag()
    }

    private fun enqueueInternal(track: Track): CompletableDeferred<Result<Unit>> {
        pendingWaiters[track.id]?.let { existing ->
            if (!existing.isCompleted) return existing
        }
        cancelledIds.remove(track.id)
        val deferred = CompletableDeferred<Result<Unit>>()
        pendingWaiters[track.id] = deferred

        _downloadingIds.update { it + track.id }
        _downloadProgress.update { map ->
            map + (track.id to TrackDownloadProgress(trackId = track.id, title = track.title))
        }
        updateBatchFlag()
        startForegroundServiceSafe()
        requestQueue.trySend(QueuedRequest(track, deferred))
        return deferred
    }

    private fun updateBatchFlag() {
        _isBatchDownloading.value = _downloadingIds.value.size > 1
    }

    private fun cleanupQueuedState(trackId: String) {
        _downloadingIds.update { it - trackId }
        _downloadProgress.update { it - trackId }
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

    private suspend fun executeDownload(track: Track): Result<Unit> {
        var tempFile: File? = null
        try {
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
            tempFile = File(dir, "$safeTrackId.tmp")
            require(tempFile.canonicalPath.startsWith(baseCanonical)) {
                "Некорректный путь сохранения трека"
            }

            var detectedExtension = "m4a"
            var downloadedSuccessfully = false
            var lastError: Exception? = null

            for (url in candidates) {
                if (track.id in cancelledIds) {
                    throw CancellationException("Загрузка отменена")
                }
                try {
                    detectedExtension = downloadToTempFile(
                        trackId = track.id,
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
                    if (track.id in cancelledIds) {
                        throw CancellationException("Загрузка отменена")
                    }
                    try {
                        detectedExtension = downloadToTempFile(
                            trackId = track.id,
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
            return Result.success(Unit)
        } catch (e: CancellationException) {
            return Result.failure(e)
        } catch (e: Exception) {
            return Result.failure(IOException(FriendlyErrorMapper.map(e, "Не удалось скачать трек"), e))
        } finally {
            cancelledIds.remove(track.id)
            if (tempFile?.exists() == true) {
                tempFile.delete()
            }
            cleanupQueuedState(track.id)
        }
    }

    private fun downloadToTempFile(
        trackId: String,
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
                        if (trackId in cancelledIds) {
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
                        }
                    }
                }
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
        internal val SUPPORTED_AUDIO_EXTENSIONS = listOf("m4a", "webm", "mp3", "ogg")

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
