package com.example.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.common.DurationFormatter
import com.example.domain.model.PlaybackProgress
import com.example.domain.model.PlaybackState
import com.example.domain.model.Track
import com.example.domain.model.TrackDownloadProgress
import com.example.ui.components.SonoraFilterPill
import com.example.ui.components.SonoraIcons
import com.example.ui.components.TrackRowItem
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale
import kotlin.math.abs

@Composable
internal fun NowPlayingQueueSheetContent(
    playback: PlaybackState,
    favoriteIds: Set<String>,
    downloadedIds: Set<String>,
    downloadingIds: Set<String>,
    downloadProgress: Map<String, TrackDownloadProgress>,
    onShuffleUpcoming: () -> Unit,
    onClearUpcoming: () -> Unit,
    onPlayFromQueue: (Track) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onCancelDownload: (String) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit,
    onRemoveFromQueue: (Int) -> Unit
) {
    val hasUpcomingTracks = playback.currentIndex >= 0 &&
        playback.currentIndex < playback.queue.lastIndex

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Очередь (${playback.queue.size})",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )
            if (hasUpcomingTracks) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onShuffleUpcoming,
                        modifier = Modifier.testTag("queue_shuffle_upcoming_button")
                    ) {
                        Icon(
                            imageVector = SonoraIcons.Shuffle,
                            contentDescription = "Перемешать очередь"
                        )
                    }
                    IconButton(
                        onClick = onClearUpcoming,
                        modifier = Modifier.testTag("queue_clear_upcoming_button")
                    ) {
                        Icon(
                            imageVector = SonoraIcons.ClearAll,
                            contentDescription = "Очистить далее"
                        )
                    }
                }
            }
        }
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.height(360.dp)
        ) {
            itemsIndexed(
                items = playback.queue,
                key = { index, item -> "q_${index}_${item.id}" }
            ) { index, queueTrack ->
                val isCurrent = index == playback.currentIndex
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        TrackRowItem(
                            track = queueTrack,
                            isCurrentTrack = isCurrent,
                            isFavorite = queueTrack.id in favoriteIds,
                            isDownloaded = queueTrack.id in downloadedIds,
                            isDownloading = queueTrack.id in downloadingIds,
                            downloadProgress = downloadProgress[queueTrack.id]?.fraction,
                            onPlayClick = { onPlayFromQueue(queueTrack) },
                            onFavoriteClick = { onToggleFavorite(queueTrack) },
                            onCancelDownloadClick = { onCancelDownload(queueTrack.id) }
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        IconButton(
                            onClick = { onMoveQueueItem(index, index - 1) },
                            enabled = index > 0,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("queue_move_up_$index")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowUp,
                                contentDescription = "Вверх",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = { onMoveQueueItem(index, index + 1) },
                            enabled = index < playback.queue.lastIndex,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("queue_move_down_$index")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "Вниз",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    if (!isCurrent) {
                        IconButton(
                            onClick = { onRemoveFromQueue(index) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Убрать из очереди",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun LyricsSheetContent(
    trackKey: String?,
    lyricsState: LyricsUiState,
    defaultArtist: String,
    defaultTitle: String,
    progressFlow: StateFlow<PlaybackProgress>,
    onSeekTo: (Long) -> Unit,
    onRetry: () -> Unit,
    onManualSearch: (artist: String, title: String) -> Unit
) {
    val progress by progressFlow.collectAsStateWithLifecycle()
    val positionMs = progress.positionMs
    var showManualSearch by remember(trackKey) { mutableStateOf(false) }
    var artistInput by remember(trackKey, defaultArtist) { mutableStateOf(defaultArtist) }
    var titleInput by remember(trackKey, defaultTitle) { mutableStateOf(defaultTitle) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Текст песни",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )
            TextButton(
                onClick = { showManualSearch = !showManualSearch },
                modifier = Modifier.testTag("lyrics_manual_toggle")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (showManualSearch) "Скрыть" else "Уточнить запрос",
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
        }

        AnimatedVisibility(visible = showManualSearch || lyricsState is LyricsUiState.Error) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = artistInput,
                        onValueChange = { artistInput = it },
                        label = { Text("Исполнитель") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("lyrics_manual_artist_input")
                    )
                    OutlinedTextField(
                        value = titleInput,
                        onValueChange = { titleInput = it },
                        label = { Text("Название трека") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("lyrics_manual_title_input")
                    )
                }
                Button(
                    onClick = { onManualSearch(artistInput, titleInput) },
                    enabled = titleInput.isNotBlank() && lyricsState !is LyricsUiState.Loading,
                    shape = CircleShape,
                    modifier = Modifier
                        .align(Alignment.End)
                        .testTag("lyrics_manual_search_button")
                ) {
                    Text("Найти текст", fontWeight = FontWeight.SemiBold)
                }
            }
        }

        when (lyricsState) {
            LyricsUiState.Idle -> {
                Text(
                    text = "Включите трек для загрузки синхронизированного текста.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            LyricsUiState.Loading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            }

            is LyricsUiState.Error -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = lyricsState.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = onRetry) {
                        Text("Повторить автоматически")
                    }
                }
            }

            is LyricsUiState.Success -> {
                val result = lyricsState.result
                val activeIndex = if (result.isSynced) {
                    result.lines.indexOfLast { it.timeMs <= positionMs }
                } else {
                    -1
                }
                val listState = rememberLazyListState()

                LaunchedEffect(activeIndex) {
                    if (activeIndex >= 0) {
                        listState.animateScrollToItem((activeIndex - 2).coerceAtLeast(0))
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(result.lines) { index, line ->
                        val isActive = index == activeIndex
                        Text(
                            text = line.text,
                            style = if (isActive) {
                                MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            } else {
                                MaterialTheme.typography.bodyLarge
                            },
                            color = if (isActive) {
                                MaterialTheme.colorScheme.primary
                            } else if (result.isSynced && index < activeIndex) {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = result.isSynced) {
                                    onSeekTo(line.timeMs)
                                }
                                .padding(vertical = 4.dp, horizontal = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlaybackSpeedDialog(
    currentSpeed: Float,
    onSelectSpeed: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = { Text("Скорость воспроизведения") },
        text = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                speeds.forEach { speed ->
                    val selected = abs(currentSpeed - speed) < 0.05f
                    val label = String.format(Locale.US, "%.2fx", speed).replace(".00", "")
                    SonoraFilterPill(
                        label = label,
                        selected = selected,
                        onClick = {
                            onSelectSpeed(speed)
                            onDismiss()
                        }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Закрыть")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SleepTimerDialog(
    remainingMs: Long?,
    onSelectMinutes: (Int) -> Unit,
    onCancelTimer: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = { Text("Таймер сна") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                remainingMs?.let { rem ->
                    Text(
                        text = "Остановка через ${DurationFormatter.formatMillis(rem)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                } ?: Text(
                    text = "Плавное затухание громкости в последние 5 секунд перед паузой.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val options = listOf(0 to "Выкл", 15 to "15 мин", 30 to "30 мин", 45 to "45 мин", 60 to "60 мин")
                    options.forEach { (mins, label) ->
                        SonoraFilterPill(
                            label = label,
                            selected = mins == 0 && remainingMs == null,
                            onClick = {
                                if (mins == 0) {
                                    onCancelTimer()
                                } else {
                                    onSelectMinutes(mins)
                                }
                                onDismiss()
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Закрыть")
            }
        }
    )
}
