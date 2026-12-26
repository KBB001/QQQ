package com.example.ui.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.example.R
import com.example.core.common.DurationFormatter
import com.example.data.local.TrackDownloadManager
import com.example.domain.model.DownloadQueueItem
import com.example.domain.model.DownloadQueueStatus
import com.example.domain.repository.LibraryRepository
import com.example.ui.components.SonoraCard
import com.example.ui.components.SonoraIcons
import com.example.ui.components.SonoraPillBadge
import com.example.ui.components.SonoraSectionTitle
import com.example.ui.settings.SonoraSubScreenTopBar
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@Immutable
data class DownloadsQueueUiState(
    val items: List<DownloadQueueItem> = emptyList(),
    val offlineBytes: Long = 0L,
    val offlineTracksCount: Int = 0
) {
    val activeCount: Int get() = items.count { it.status == DownloadQueueStatus.DOWNLOADING }
    val queuedCount: Int get() = items.count { it.status == DownloadQueueStatus.QUEUED }
    val failedCount: Int
        get() = items.count { it.status == DownloadQueueStatus.FAILED || it.status == DownloadQueueStatus.CANCELLED }
    val completedCount: Int get() = items.count { it.status == DownloadQueueStatus.COMPLETED }
    val hasActiveOrQueued: Boolean get() = activeCount > 0 || queuedCount > 0
    val hasFinished: Boolean get() = failedCount > 0 || completedCount > 0
}

@HiltViewModel
class DownloadsQueueViewModel @Inject constructor(
    private val trackDownloadManager: TrackDownloadManager,
    libraryRepository: LibraryRepository
) : ViewModel() {

    val uiState: StateFlow<DownloadsQueueUiState> = combine(
        trackDownloadManager.queueItems,
        libraryRepository.observeDownloadedBytes(),
        libraryRepository.observeDownloadedIds().map { it.size }
    ) { items, bytes, count ->
        val sorted = items.sortedWith(
            compareBy<DownloadQueueItem> {
                when (it.status) {
                    DownloadQueueStatus.DOWNLOADING -> 0
                    DownloadQueueStatus.QUEUED -> 1
                    DownloadQueueStatus.FAILED -> 2
                    DownloadQueueStatus.CANCELLED -> 3
                    DownloadQueueStatus.COMPLETED -> 4
                }
            }.thenByDescending { it.updatedAtMs }
        )
        DownloadsQueueUiState(
            items = sorted,
            offlineBytes = bytes,
            offlineTracksCount = count
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DownloadsQueueUiState()
    )

    fun cancelDownload(trackId: String) {
        trackDownloadManager.cancelDownload(trackId)
    }

    fun cancelAll() {
        trackDownloadManager.cancelAllDownloads()
    }

    fun retryFailed(trackId: String) {
        trackDownloadManager.retryFailed(trackId)
    }

    fun retryAllFailed(): Int = trackDownloadManager.retryAllFailed()

    fun clearFinished() {
        trackDownloadManager.clearFinishedItems()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadsQueueScreen(
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
    viewModel: DownloadsQueueViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val storageLabel = remember(uiState.offlineBytes) {
        DurationFormatter.formatBytes(uiState.offlineBytes)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        SonoraSubScreenTopBar(
            title = "Очередь загрузок",
            onBack = onBack,
            backTestTag = "downloads_queue_back_button",
            actions = {
                if (uiState.hasFinished) {
                    TextButton(
                        onClick = {
                            viewModel.clearFinished()
                            onShowMessage("Завершённые записи очищены")
                        },
                        modifier = Modifier.testTag("downloads_queue_clear_finished_button")
                    ) {
                        Text("Очистить")
                    }
                }
            }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "downloads_queue_summary") {
                SonoraCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = SonoraIcons.DownloadForOffline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = "Офлайн-хранилище",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = DurationFormatter.formatTrackCount(uiState.offlineTracksCount),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Text(
                                text = storageLabel,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            QueueStatTile(
                                label = "Активные",
                                value = uiState.activeCount + uiState.queuedCount,
                                modifier = Modifier.weight(1f)
                            )
                            QueueStatTile(
                                label = "Ошибки",
                                value = uiState.failedCount,
                                highlightError = uiState.failedCount > 0,
                                modifier = Modifier.weight(1f)
                            )
                            QueueStatTile(
                                label = "Готово",
                                value = uiState.completedCount,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (uiState.hasActiveOrQueued || uiState.failedCount > 0) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (uiState.failedCount > 0) {
                                    Button(
                                        onClick = {
                                            val count = viewModel.retryAllFailed()
                                            onShowMessage("Повторно добавлено в очередь: $count")
                                        },
                                        shape = CircleShape,
                                        modifier = Modifier.testTag("downloads_queue_retry_all_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Повторить ошибки", fontWeight = FontWeight.Bold)
                                    }
                                }
                                if (uiState.hasActiveOrQueued) {
                                    OutlinedButton(
                                        onClick = {
                                            viewModel.cancelAll()
                                            onShowMessage("Все активные загрузки отменены")
                                        },
                                        shape = CircleShape,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = MaterialTheme.colorScheme.error
                                        ),
                                        modifier = Modifier.testTag("downloads_queue_cancel_all_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Отменить все")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (uiState.items.isEmpty()) {
                item(key = "downloads_queue_empty") {
                    SonoraCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = SonoraIcons.DownloadDone,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                text = "Очередь загрузок пуста",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Скачивайте треки и плейлисты из медиатеки или поиска — прогресс и ошибки появятся здесь.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                item(key = "downloads_queue_header") {
                    SonoraSectionTitle(title = "ЭЛЕМЕНТЫ ОЧЕРЕДИ (${uiState.items.size})")
                }

                items(
                    items = uiState.items,
                    key = { it.track.id }
                ) { item ->
                    DownloadQueueRowCard(
                        item = item,
                        onCancel = {
                            viewModel.cancelDownload(item.track.id)
                            onShowMessage("Загрузка «${item.track.title}» отменена")
                        },
                        onRetry = {
                            viewModel.retryFailed(item.track.id)
                            onShowMessage("Повтор загрузки: «${item.track.title}»")
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueStatTile(
    label: String,
    value: Int,
    modifier: Modifier = Modifier,
    highlightError: Boolean = false
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = if (highlightError) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value.toString(),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontFeatureSettings = "tnum"
                ),
                color = if (highlightError) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (highlightError) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1
            )
        }
    }
}

@Composable
private fun DownloadQueueRowCard(
    item: DownloadQueueItem,
    onCancel: () -> Unit,
    onRetry: () -> Unit
) {
    val badgeText = when (item.status) {
        DownloadQueueStatus.QUEUED -> "В ОЧЕРЕДИ"
        DownloadQueueStatus.DOWNLOADING -> if (item.percent > 0) "${item.percent}%" else "ЗАГРУЗКА"
        DownloadQueueStatus.COMPLETED -> "ГОТОВО"
        DownloadQueueStatus.FAILED -> "ОШИБКА"
        DownloadQueueStatus.CANCELLED -> "ОТМЕНЕНО"
    }
    val badgeBg = when (item.status) {
        DownloadQueueStatus.QUEUED -> MaterialTheme.colorScheme.surfaceContainerHighest
        DownloadQueueStatus.DOWNLOADING -> MaterialTheme.colorScheme.primaryContainer
        DownloadQueueStatus.COMPLETED -> MaterialTheme.colorScheme.primaryContainer
        DownloadQueueStatus.FAILED -> MaterialTheme.colorScheme.errorContainer
        DownloadQueueStatus.CANCELLED -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val badgeFg = when (item.status) {
        DownloadQueueStatus.QUEUED -> MaterialTheme.colorScheme.onSurfaceVariant
        DownloadQueueStatus.DOWNLOADING -> MaterialTheme.colorScheme.onPrimaryContainer
        DownloadQueueStatus.COMPLETED -> MaterialTheme.colorScheme.onPrimaryContainer
        DownloadQueueStatus.FAILED -> MaterialTheme.colorScheme.onErrorContainer
        DownloadQueueStatus.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    SonoraCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("download_queue_item_${item.track.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AsyncImage(
                    model = item.track.thumbnailUrl,
                    contentDescription = item.track.title,
                    placeholder = painterResource(R.drawable.img_default_cover),
                    error = painterResource(R.drawable.img_default_cover),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = item.track.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = item.track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    SonoraPillBadge(
                        text = badgeText,
                        containerColor = badgeBg,
                        contentColor = badgeFg
                    )
                }

                when (item.status) {
                    DownloadQueueStatus.QUEUED,
                    DownloadQueueStatus.DOWNLOADING -> {
                        IconButton(
                            onClick = onCancel,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("download_queue_cancel_${item.track.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Отменить загрузку",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    DownloadQueueStatus.FAILED,
                    DownloadQueueStatus.CANCELLED -> {
                        IconButton(
                            onClick = onRetry,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("download_queue_retry_${item.track.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Повторить загрузку",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    DownloadQueueStatus.COMPLETED -> {
                        Icon(
                            imageVector = SonoraIcons.DownloadDone,
                            contentDescription = "Загружено",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(12.dp)
                                .size(22.dp)
                        )
                    }
                }
            }

            if (item.status == DownloadQueueStatus.DOWNLOADING) {
                if (item.fraction > 0f) {
                    LinearProgressIndicator(
                        progress = { item.fraction.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape)
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape)
                    )
                }
                if (item.downloadedBytes > 0L) {
                    val sizeText = if (item.totalBytes > 0L) {
                        "${DurationFormatter.formatBytes(item.downloadedBytes)} / ${DurationFormatter.formatBytes(item.totalBytes)}"
                    } else {
                        DurationFormatter.formatBytes(item.downloadedBytes)
                    }
                    Text(
                        text = sizeText,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (item.status == DownloadQueueStatus.FAILED && !item.errorMessage.isNullOrBlank()) {
                Text(
                    text = item.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
