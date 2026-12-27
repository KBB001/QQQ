package com.example.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.core.common.DurationFormatter
import com.example.domain.model.PlaybackAudioSource
import com.example.domain.model.PlaybackProgress
import com.example.domain.model.PlaybackState
import com.example.domain.model.Track
import com.example.domain.model.TrackDownloadProgress
import com.example.ui.components.SonoraFilterPill
import com.example.ui.components.SonoraIcons
import com.example.ui.components.sonoraAmbientGlow
import com.example.ui.theme.AcidLime
import com.example.ui.theme.AcidLimeContainer
import com.example.ui.theme.AcidLimeOnPrimary
import com.example.ui.theme.LavenderAccent
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.ObsidianSurfaceLow
import com.example.ui.theme.OutlineSubtle
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmCream
import com.example.ui.theme.WarmCreamCard
import com.example.ui.theme.WarmCreamInk
import com.example.ui.theme.WarmCreamSubtle
import com.example.ui.theme.tabularNums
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
    onRemoveFromQueue: (Int) -> Unit,
    onDismiss: () -> Unit = {},
    onOpenLyrics: () -> Unit = {},
    onTogglePlayPause: () -> Unit = {},
    onSkipPrevious: () -> Unit = {},
    onSkipNext: () -> Unit = {}
) {
    val hasUpcomingTracks = playback.currentIndex >= 0 &&
        playback.currentIndex < playback.queue.lastIndex
    val currentTrack = playback.currentTrack
    val indexedQueue = remember(playback.queue, playback.currentIndex) {
        playback.queue.mapIndexed { index, track -> index to track }
            .filter { (index, _) -> index != playback.currentIndex }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.92f)
            .background(ObsidianBackground)
            .sonoraAmbientGlow(topLeftGlow = LavenderAccent, topRightGlow = AcidLime)
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(top = 12.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("queue_close_button")
            ) {
                Surface(
                    shape = CircleShape,
                    color = ObsidianSurfaceHigh,
                    border = BorderStroke(1.dp, OutlineSubtle),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Закрыть очередь",
                            tint = TextPrimary
                        )
                    }
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = "ВИНИЛОВЫЙ ЭФИР",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.4.sp
                    ),
                    color = LavenderAccent
                )
                Text(
                    text = "Очередь",
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
            }

            IconButton(
                onClick = onOpenLyrics,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("queue_open_lyrics_button")
            ) {
                Surface(
                    shape = CircleShape,
                    color = ObsidianSurfaceHigh,
                    border = BorderStroke(1.dp, OutlineSubtle),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = SonoraIcons.Lyrics,
                            contentDescription = "Текст песни",
                            tint = AcidLime,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }

        if (currentTrack != null) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "СЕЙЧАС ИГРАЕТ",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.2.sp
                    ),
                    color = TextSecondary,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = AcidLimeContainer,
                    border = BorderStroke(1.dp, AcidLime.copy(alpha = 0.85f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AsyncImage(
                            model = currentTrack.thumbnailUrl,
                            contentDescription = currentTrack.title,
                            placeholder = painterResource(R.drawable.img_default_cover),
                            error = painterResource(R.drawable.img_default_cover),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = currentTrack.title,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val sourceTag = when {
                                currentTrack.id in downloadedIds || playback.audioSource == PlaybackAudioSource.OFFLINE -> "Офлайн"
                                playback.audioSource == PlaybackAudioSource.CACHE -> "Кэш"
                                else -> "Поток"
                            }
                            Text(
                                text = "${currentTrack.artist} · $sourceTag",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = SonoraIcons.GraphicEq,
                            contentDescription = "Сейчас играет",
                            tint = AcidLime,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "ДАЛЕЕ В ОЧЕРЕДИ (${indexedQueue.size})",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.2.sp
                ),
                color = TextSecondary
            )
            if (hasUpcomingTracks) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = ObsidianSurfaceHigh,
                        border = BorderStroke(1.dp, OutlineSubtle),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .clickable(onClick = onShuffleUpcoming)
                            .testTag("queue_shuffle_upcoming_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = SonoraIcons.Shuffle,
                                contentDescription = "Перемешать очередь",
                                tint = AcidLime,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Перемешать",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = TextPrimary
                            )
                        }
                    }

                    IconButton(
                        onClick = onClearUpcoming,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("queue_clear_upcoming_button")
                    ) {
                        Icon(
                            imageVector = SonoraIcons.ClearAll,
                            contentDescription = "Очистить далее",
                            tint = TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            if (indexedQueue.isEmpty()) {
                item(key = "queue_empty") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = ObsidianSurfaceLow,
                        border = BorderStroke(1.dp, OutlineSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "В очереди больше нет треков. Выберите следующую пластинку или включите радио.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(24.dp)
                        )
                    }
                }
            } else {
                itemsIndexed(
                    items = indexedQueue,
                    key = { _, (index, item) -> "q_${index}_${item.id}" }
                ) { _, (index, queueTrack) ->
                    val isDownloading = queueTrack.id in downloadingIds
                    val dlProgress = downloadProgress[queueTrack.id]?.fraction
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = ObsidianSurfaceLow,
                        border = BorderStroke(1.dp, OutlineSubtle),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { onPlayFromQueue(queueTrack) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = SonoraIcons.DragHandle,
                                contentDescription = null,
                                tint = TextSecondary.copy(alpha = 0.75f),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Box(contentAlignment = Alignment.Center) {
                                AsyncImage(
                                    model = queueTrack.thumbnailUrl,
                                    contentDescription = queueTrack.title,
                                    placeholder = painterResource(R.drawable.img_default_cover),
                                    error = painterResource(R.drawable.img_default_cover),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                )
                                if (isDownloading) {
                                    Box(
                                        modifier = Modifier
                                            .size(46.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color(0xA60D0E10)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (dlProgress != null && dlProgress > 0f) {
                                            CircularProgressIndicator(
                                                progress = { dlProgress },
                                                color = AcidLime,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        } else {
                                            CircularProgressIndicator(
                                                color = AcidLime,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = queueTrack.title,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val duration = DurationFormatter.formatSeconds(queueTrack.durationSeconds)
                                Text(
                                    text = if (duration.isNotBlank()) "${queueTrack.artist} · $duration" else queueTrack.artist,
                                    style = MaterialTheme.typography.bodySmall.tabularNums(),
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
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
                                        tint = if (index > 0) TextSecondary else TextSecondary.copy(alpha = 0.25f),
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
                                        tint = if (index < playback.queue.lastIndex) TextSecondary else TextSecondary.copy(alpha = 0.25f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    if (isDownloading) onCancelDownload(queueTrack.id)
                                    onRemoveFromQueue(index)
                                },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Убрать из очереди",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom floating capsule player controls
        Surface(
            shape = CircleShape,
            color = ObsidianSurface,
            border = BorderStroke(1.dp, OutlineSubtle),
            shadowElevation = 12.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onSkipPrevious,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = SonoraIcons.SkipPrevious,
                        contentDescription = "Предыдущий трек",
                        tint = TextPrimary,
                        modifier = Modifier.size(28.dp)
                    )
                }

                FilledIconButton(
                    onClick = onTogglePlayPause,
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = AcidLime,
                        contentColor = AcidLimeOnPrimary
                    ),
                    modifier = Modifier.size(54.dp)
                ) {
                    Icon(
                        imageVector = if (playback.isPlaying) SonoraIcons.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playback.isPlaying) "Пауза" else "Воспроизвести",
                        modifier = Modifier.size(28.dp)
                    )
                }

                IconButton(
                    onClick = onSkipNext,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = SonoraIcons.SkipNext,
                        contentDescription = "Следующий трек",
                        tint = TextPrimary,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun LyricsSheetContent(
    track: Track?,
    trackKey: String?,
    lyricsState: LyricsUiState,
    playback: PlaybackState,
    defaultArtist: String,
    defaultTitle: String,
    progressFlow: StateFlow<PlaybackProgress>,
    vinylModeEnabled: Boolean,
    onSeekTo: (Long) -> Unit,
    onRetry: () -> Unit,
    onManualSearch: (artist: String, title: String) -> Unit,
    onDismiss: () -> Unit = {},
    onOpenQueue: () -> Unit = {},
    onToggleVinylMode: () -> Unit = {},
    onTogglePlayPause: () -> Unit = {},
    onSkipPrevious: () -> Unit = {},
    onSkipNext: () -> Unit = {}
) {
    val progress by progressFlow.collectAsStateWithLifecycle()
    val positionMs = progress.positionMs
    val effectiveDurationMs = progress.durationMs.takeIf { it > 0L } ?: playback.durationMs
    val progressFraction = if (effectiveDurationMs > 0L) {
        (positionMs.toFloat() / effectiveDurationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    var showManualSearch by remember(trackKey) { mutableStateOf(false) }
    var artistInput by remember(trackKey, defaultArtist) { mutableStateOf(defaultArtist) }
    var titleInput by remember(trackKey, defaultTitle) { mutableStateOf(defaultTitle) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.95f)
            .background(ObsidianBackground)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Top Warm Cream Editorial Header Card
        Surface(
            shape = RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp),
            color = WarmCream,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("lyrics_close_button")
                ) {
                    Surface(
                        shape = CircleShape,
                        color = WarmCreamCard,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "Закрыть текст",
                                tint = WarmCreamInk
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AsyncImage(
                        model = track?.thumbnailUrl,
                        contentDescription = track?.title,
                        placeholder = painterResource(R.drawable.img_default_cover),
                        error = painterResource(R.drawable.img_default_cover),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track?.title ?: "Текст песни",
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontFamily = MaterialTheme.typography.headlineLarge.fontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp
                            ),
                            color = WarmCreamInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = track?.artist ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = WarmCreamSubtle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { showManualSearch = !showManualSearch },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("lyrics_manual_toggle")
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = if (showManualSearch) WarmCreamInk else WarmCreamCard,
                            modifier = Modifier.size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = "Уточнить запрос",
                                    tint = if (showManualSearch) WarmCream else WarmCreamInk,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = onOpenQueue,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("lyrics_open_queue_button")
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = WarmCreamCard,
                            modifier = Modifier.size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = SonoraIcons.QueueMusic,
                                    contentDescription = "Очередь",
                                    tint = WarmCreamInk,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AnimatedVisibility(visible = showManualSearch || lyricsState is LyricsUiState.Error) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = ObsidianSurfaceLow,
                    border = BorderStroke(1.dp, OutlineSubtle),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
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
                                shape = RoundedCornerShape(14.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = ObsidianSurface,
                                    unfocusedContainerColor = ObsidianSurface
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
                                shape = RoundedCornerShape(14.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = ObsidianSurface,
                                    unfocusedContainerColor = ObsidianSurface
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("lyrics_manual_title_input")
                            )
                        }
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SonoraFilterPill(
                                label = "Упростить название",
                                selected = false,
                                onClick = {
                                    val simplified = titleInput
                                        .replace(Regex("""\s*[(\[][^)\]]*[)\]]"""), "")
                                        .replace(Regex("""\s+[-–—]\s+.*$"""), "")
                                        .trim()
                                    if (simplified.isNotBlank()) {
                                        titleInput = simplified
                                        onManualSearch(artistInput, simplified)
                                    }
                                }
                            )
                            SonoraFilterPill(
                                label = "Только название",
                                selected = false,
                                onClick = {
                                    if (titleInput.isNotBlank()) {
                                        artistInput = ""
                                        onManualSearch("", titleInput)
                                    }
                                }
                            )
                            SonoraFilterPill(
                                label = "Поменять местами",
                                selected = false,
                                onClick = {
                                    val prevArtist = artistInput
                                    val prevTitle = titleInput
                                    if (prevTitle.isNotBlank()) {
                                        artistInput = prevTitle
                                        titleInput = prevArtist
                                        if (prevArtist.isNotBlank()) {
                                            onManualSearch(prevTitle, prevArtist)
                                        }
                                    }
                                }
                            )
                        }

                        Button(
                            onClick = { onManualSearch(artistInput, titleInput) },
                            enabled = titleInput.isNotBlank() && lyricsState !is LyricsUiState.Loading,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AcidLime,
                                contentColor = AcidLimeOnPrimary
                            ),
                            modifier = Modifier
                                .align(Alignment.End)
                                .testTag("lyrics_manual_search_button")
                        ) {
                            Text("Найти текст", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            when (lyricsState) {
                LyricsUiState.Idle -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Включите трек для загрузки синхронизированного текста.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                LyricsUiState.Loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = AcidLime)
                    }
                }

                is LyricsUiState.Error -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = lyricsState.message,
                            style = MaterialTheme.typography.bodyLarge,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        TextButton(onClick = onRetry) {
                            Text("Повторить автоматически", color = AcidLime, fontWeight = FontWeight.SemiBold)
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
                        contentPadding = PaddingValues(top = 24.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        itemsIndexed(result.lines) { index, line ->
                            val isActive = index == activeIndex
                            Text(
                                text = line.text,
                                style = if (isActive) {
                                    MaterialTheme.typography.headlineSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 20.sp,
                                        lineHeight = 27.sp
                                    )
                                } else {
                                    MaterialTheme.typography.titleLarge.copy(
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 17.sp,
                                        lineHeight = 24.sp
                                    )
                                },
                                color = when {
                                    isActive -> AcidLime
                                    !result.isSynced -> TextPrimary.copy(alpha = 0.88f)
                                    index < activeIndex -> TextSecondary.copy(alpha = 0.55f)
                                    else -> TextSecondary.copy(alpha = 0.78f)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(enabled = result.isSynced) {
                                        onSeekTo(line.timeMs)
                                    }
                                    .padding(vertical = 4.dp, horizontal = 4.dp)
                            )
                        }
                    }
                }
            }
        }

        // Bottom floating Obsidian control capsule
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = ObsidianSurface,
            border = BorderStroke(1.dp, OutlineSubtle),
            shadowElevation = 14.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape)
                ) {
                    val corner = CornerRadius(size.height / 2f, size.height / 2f)
                    drawRoundRect(
                        color = ObsidianSurfaceHigh,
                        cornerRadius = corner
                    )
                    if (progressFraction > 0f) {
                        drawRoundRect(
                            color = AcidLime,
                            size = Size(width = size.width * progressFraction, height = size.height),
                            cornerRadius = corner
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val timeStyle = MaterialTheme.typography.labelSmall.tabularNums()
                    Text(
                        text = DurationFormatter.formatMillis(positionMs),
                        style = timeStyle,
                        color = TextSecondary
                    )
                    Text(
                        text = if (effectiveDurationMs > 0L) DurationFormatter.formatMillis(effectiveDurationMs) else "0:00",
                        style = timeStyle,
                        color = TextSecondary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { showManualSearch = !showManualSearch },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = SonoraIcons.Lyrics,
                            contentDescription = "Текст песни",
                            tint = AcidLime,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    IconButton(
                        onClick = onSkipPrevious,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = SonoraIcons.SkipPrevious,
                            contentDescription = "Предыдущий трек",
                            tint = TextPrimary,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    FilledIconButton(
                        onClick = onTogglePlayPause,
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = AcidLime,
                            contentColor = AcidLimeOnPrimary
                        ),
                        modifier = Modifier.size(54.dp)
                    ) {
                        Icon(
                            imageVector = if (playback.isPlaying) SonoraIcons.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playback.isPlaying) "Пауза" else "Воспроизвести",
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    IconButton(
                        onClick = onSkipNext,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = SonoraIcons.SkipNext,
                            contentDescription = "Следующий трек",
                            tint = TextPrimary,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            onToggleVinylMode()
                            onDismiss()
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("lyrics_switch_to_vinyl_button")
                    ) {
                        Icon(
                            imageVector = SonoraIcons.VinylDisc,
                            contentDescription = if (vinylModeEnabled) "Перейти к винилу" else "Виниловый режим",
                            tint = if (vinylModeEnabled) TextSecondary else AcidLime,
                            modifier = Modifier.size(22.dp)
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
                        style = MaterialTheme.typography.bodyMedium.tabularNums(),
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
