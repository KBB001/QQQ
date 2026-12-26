package com.example.data.repository

import com.example.data.local.dao.PlaylistDao
import com.example.data.remote.YouTubeAuthExpiredException
import com.example.data.remote.YouTubeMusicAccountApi
import com.example.domain.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class YouTubeWriteThroughSync @Inject constructor(
    private val accountStore: YouTubeAccountStore,
    private val api: YouTubeMusicAccountApi,
    private val playlistDao: PlaylistDao
) {
    private sealed interface PendingOp {
        data class Favorite(val trackId: String, val isFavorite: Boolean) : PendingOp
        data class AddTrack(val localPlaylistId: Long, val trackId: String) : PendingOp
        data class RemoveTrack(val localPlaylistId: Long, val trackId: String) : PendingOp
    }

    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlightPlaylistCreations = ConcurrentHashMap<Long, CompletableDeferred<String?>>()
    private val pendingQueue = ConcurrentLinkedQueue<PendingOp>()

    fun onFavoriteChanged(trackId: String, isFavorite: Boolean) {
        if (!accountStore.isAutoSyncEnabledSnapshot()) return
        val account = accountStore.getActiveAccountSnapshot() ?: return
        syncScope.launch {
            executeOrQueue(PendingOp.Favorite(trackId, isFavorite)) {
                api.setLikeStatus(account, trackId, isFavorite).getOrThrow()
            }
        }
    }

    fun onPlaylistCreated(
        localPlaylistId: Long,
        name: String,
        description: String,
        initialTracks: List<Track>
    ) {
        if (!accountStore.isAutoSyncEnabledSnapshot()) return
        val account = accountStore.getActiveAccountSnapshot() ?: return
        val deferred = CompletableDeferred<String?>()
        inFlightPlaylistCreations[localPlaylistId] = deferred
        syncScope.launch {
            try {
                val result = api.createPlaylist(
                    account = account,
                    title = name,
                    description = description,
                    videoIds = initialTracks.map { it.id }
                )
                val remoteId = result.getOrNull()
                if (!remoteId.isNullOrBlank()) {
                    playlistDao.updateYoutubePlaylistId(localPlaylistId, remoteId)
                    deferred.complete(remoteId)
                } else {
                    handleAuthError(result.exceptionOrNull())
                    deferred.complete(null)
                }
            } catch (ce: CancellationException) {
                deferred.cancel(ce)
                throw ce
            } catch (e: Exception) {
                handleAuthError(e)
                deferred.complete(null)
            } finally {
                inFlightPlaylistCreations.remove(localPlaylistId, deferred)
            }
        }
    }

    fun onTrackAddedToPlaylist(localPlaylistId: Long, track: Track) {
        if (!accountStore.isAutoSyncEnabledSnapshot()) return
        val account = accountStore.getActiveAccountSnapshot() ?: return
        syncScope.launch {
            val remoteId = awaitRemotePlaylistId(localPlaylistId) ?: return@launch
            executeOrQueue(PendingOp.AddTrack(localPlaylistId, track.id)) {
                api.addTracksToPlaylist(account, remoteId, listOf(track.id)).getOrThrow()
            }
        }
    }

    fun onTrackRemovedFromPlaylist(localPlaylistId: Long, trackId: String) {
        if (!accountStore.isAutoSyncEnabledSnapshot()) return
        val account = accountStore.getActiveAccountSnapshot() ?: return
        syncScope.launch {
            val remoteId = awaitRemotePlaylistId(localPlaylistId) ?: return@launch
            executeOrQueue(PendingOp.RemoveTrack(localPlaylistId, trackId)) {
                api.removeTrackFromPlaylist(account, remoteId, trackId).getOrThrow()
            }
        }
    }

    fun flushPendingOps() {
        if (!accountStore.isAutoSyncEnabledSnapshot()) return
        val account = accountStore.getActiveAccountSnapshot() ?: return
        syncScope.launch {
            val batchSize = pendingQueue.size
            repeat(batchSize) {
                val op = pendingQueue.poll() ?: return@launch
                try {
                    when (op) {
                        is PendingOp.Favorite ->
                            api.setLikeStatus(account, op.trackId, op.isFavorite).getOrThrow()
                        is PendingOp.AddTrack -> {
                            val remoteId = awaitRemotePlaylistId(op.localPlaylistId) ?: return@repeat
                            api.addTracksToPlaylist(account, remoteId, listOf(op.trackId)).getOrThrow()
                        }
                        is PendingOp.RemoveTrack -> {
                            val remoteId = awaitRemotePlaylistId(op.localPlaylistId) ?: return@repeat
                            api.removeTrackFromPlaylist(account, remoteId, op.trackId).getOrThrow()
                        }
                    }
                } catch (ce: CancellationException) {
                    enqueuePending(op)
                    throw ce
                } catch (e: Exception) {
                    if (e is YouTubeAuthExpiredException) {
                        handleAuthError(e)
                        return@launch
                    } else if (e is IOException) {
                        enqueuePending(op)
                    }
                }
            }
        }
    }

    private suspend fun awaitRemotePlaylistId(localPlaylistId: Long): String? {
        val inFlight = inFlightPlaylistCreations[localPlaylistId]
        val fromCreation = if (inFlight != null) {
            runCatching { inFlight.await() }.getOrNull()
        } else {
            null
        }
        return fromCreation?.takeIf { it.isNotBlank() }
            ?: runCatching { playlistDao.getYoutubePlaylistId(localPlaylistId) }.getOrNull()
                ?.takeIf { it.isNotBlank() }
    }

    private suspend fun executeOrQueue(op: PendingOp, block: suspend () -> Unit) {
        try {
            block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (e is YouTubeAuthExpiredException) {
                handleAuthError(e)
            } else if (e is IOException) {
                enqueuePending(op)
            }
        }
    }

    private fun enqueuePending(op: PendingOp) {
        while (pendingQueue.size >= MAX_PENDING_OPS) {
            pendingQueue.poll()
        }
        pendingQueue.offer(op)
    }

    private fun handleAuthError(error: Throwable?) {
        if (error is YouTubeAuthExpiredException) {
            accountStore.markSessionExpired(
                error.message ?: "Сессия YouTube истекла. Войдите в аккаунт заново."
            )
        }
    }

    private companion object {
        const val MAX_PENDING_OPS = 60
    }
}
