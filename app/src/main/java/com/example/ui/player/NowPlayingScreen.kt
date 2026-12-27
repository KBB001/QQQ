package com.example.ui.player

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.palette.graphics.Palette
import coil.Coil
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.R
import com.example.domain.model.PlaybackAudioSource
import com.example.domain.model.RepeatMode
import com.example.ui.components.AddToPlaylistDialog
import com.example.ui.components.SonoraCard
import com.example.ui.components.SonoraIcons
import com.example.ui.settings.EqualizerSheetContent
import com.example.ui.theme.AcidLime
import com.example.ui.theme.AcidLimeOnPrimary
import com.example.ui.theme.LavenderAccent
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.ObsidianSurfaceHighest
import com.example.ui.theme.OutlineSubtle
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmCream
import com.example.ui.theme.WarmCreamCard
import com.example.ui.theme.WarmCreamInk
import com.example.ui.theme.WarmCreamSubtle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(
    onBack: () -> Unit,
    viewModel: PlayerViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val progress by viewModel.playbackProgress.collectAsStateWithLifecycle()
    val playback = uiState.playbackState
    val track = playback.currentTrack
    val vinylMode = uiState.settings.vinylModeEnabled
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var showQueueSheet by remember { mutableStateOf(false) }
    var showLyricsSheet by remember { mutableStateOf(false) }
    var showEqualizerSheet by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showAddToPlaylistDialog by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }

    val defaultAccent = Color(0xFF2B2240)
    var extractedAccent by remember { mutableStateOf(defaultAccent) }

    LaunchedEffect(track?.thumbnailUrl, defaultAccent) {
        val artUrl = track?.thumbnailUrl
        if (artUrl.isNullOrBlank()) {
            extractedAccent = defaultAccent
            return@LaunchedEffect
        }
        val color = withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(artUrl)
                    .allowHardware(false)
                    .size(128)
                    .build()
                val result = Coil.imageLoader(context).execute(request) as? SuccessResult
                val rawBitmap = result?.drawable?.toBitmap() ?: return@runCatching null
                val softBitmap = if (
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                    rawBitmap.config == Bitmap.Config.HARDWARE
                ) {
                    rawBitmap.copy(Bitmap.Config.ARGB_8888, false)
                } else {
                    rawBitmap
                }
                val palette = Palette.from(softBitmap).generate()
                val rgb = palette.darkVibrantSwatch?.rgb
                    ?: palette.vibrantSwatch?.rgb
                    ?: palette.mutedSwatch?.rgb
                    ?: palette.dominantSwatch?.rgb
                rgb?.let { Color(it) }
            }.getOrNull()
        }
        extractedAccent = color ?: defaultAccent
    }

    val animatedBackdropTop by animateColorAsState(
        targetValue = if (vinylMode) WarmCream else extractedAccent.copy(alpha = 0.55f),
        animationSpec = tween(durationMillis = 480),
        label = "player_backdrop_color"
    )
    val animatedBg by animateColorAsState(
        targetValue = if (vinylMode) WarmCream else ObsidianBackground,
        animationSpec = tween(durationMillis = 360),
        label = "player_bg"
    )
    val inkPrimary by animateColorAsState(
        targetValue = if (vinylMode) WarmCreamInk else TextPrimary,
        animationSpec = tween(durationMillis = 300),
        label = "player_ink_primary"
    )
    val inkSecondary by animateColorAsState(
        targetValue = if (vinylMode) WarmCreamSubtle else TextSecondary,
        animationSpec = tween(durationMillis = 300),
        label = "player_ink_secondary"
    )
    val pillContainer by animateColorAsState(
        targetValue = if (vinylMode) WarmCreamCard else ObsidianSurfaceHigh,
        animationSpec = tween(durationMillis = 300),
        label = "player_pill_container"
    )
    val pillBorder by animateColorAsState(
        targetValue = if (vinylMode) WarmCreamInk.copy(alpha = 0.08f) else OutlineSubtle,
        animationSpec = tween(durationMillis = 300),
        label = "player_pill_border"
    )
    val playBtnBg by animateColorAsState(
        targetValue = if (vinylMode) WarmCreamInk else AcidLime,
        animationSpec = tween(durationMillis = 300),
        label = "player_play_bg"
    )
    val playBtnFg by animateColorAsState(
        targetValue = if (vinylMode) WarmCream else AcidLimeOnPrimary,
        animationSpec = tween(durationMillis = 300),
        label = "player_play_fg"
    )
    val activeAccent by animateColorAsState(
        targetValue = if (vinylMode) WarmCreamInk else AcidLime,
        animationSpec = tween(durationMillis = 300),
        label = "player_active_accent"
    )

    val currentLyricSnippet by remember(uiState.lyricsState, progress.positionMs) {
        derivedStateOf {
            when (val lyrics = uiState.lyricsState) {
                is LyricsUiState.Success -> {
                    val lines = lyrics.result.lines
                    if (lines.isEmpty()) {
                        "Текст песни"
                    } else if (lyrics.result.isSynced) {
                        val active = lines.lastOrNull { it.timeMs <= progress.positionMs } ?: lines.first()
                        "«${active.text}»"
                    } else {
                        "«${lines.first().text}»"
                    }
                }
                LyricsUiState.Loading -> "Загрузка текста..."
                else -> "Текст песни"
            }
        }
    }

    fun showNotice(message: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    if (showAddToPlaylistDialog && track != null) {
        AddToPlaylistDialog(
            track = track,
            playlists = uiState.playlists,
            onDismiss = { showAddToPlaylistDialog = false },
            onSelectPlaylist = { playlistId ->
                viewModel.addTrackToPlaylist(playlistId, track)
                showAddToPlaylistDialog = false
                showNotice("Трек добавлен в плейлист")
            },
            onCreateNewPlaylistAndAdd = { name ->
                viewModel.createPlaylistAndAddTrack(name, track)
                showAddToPlaylistDialog = false
                showNotice("Плейлист «$name» создан")
            }
        )
    }

    if (showQueueSheet) {
        val queueSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            sheetState = queueSheetState,
            onDismissRequest = { showQueueSheet = false },
            dragHandle = null,
            containerColor = ObsidianBackground,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            NowPlayingQueueSheetContent(
                playback = playback,
                favoriteIds = uiState.favoriteIds,
                downloadedIds = uiState.downloadedIds,
                downloadingIds = uiState.downloadingIds,
                downloadProgress = uiState.downloadProgress,
                onShuffleUpcoming = {
                    viewModel.shuffleUpcomingQueue()
                    showNotice("Следующие треки перемешаны")
                },
                onClearUpcoming = {
                    viewModel.clearUpcomingQueue()
                    showNotice("Очередь далее очищена")
                },
                onPlayFromQueue = viewModel::playFromQueue,
                onToggleFavorite = viewModel::toggleFavorite,
                onCancelDownload = { trackId -> viewModel.cancelDownload(trackId, ::showNotice) },
                onMoveQueueItem = viewModel::moveQueueItem,
                onRemoveFromQueue = viewModel::removeFromQueue,
                onDismiss = { showQueueSheet = false },
                onOpenLyrics = {
                    showQueueSheet = false
                    showLyricsSheet = true
                },
                onTogglePlayPause = viewModel::togglePlayPause,
                onSkipPrevious = viewModel::skipPrevious,
                onSkipNext = viewModel::skipNext
            )
        }
    }

    if (showLyricsSheet) {
        val (defaultArtist, defaultTitle) = remember(track?.id) {
            if (track != null) viewModel.resolveDefaultLyricsFields(track) else "" to ""
        }
        val lyricsSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            sheetState = lyricsSheetState,
            onDismissRequest = { showLyricsSheet = false },
            dragHandle = null,
            containerColor = ObsidianBackground,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            LyricsSheetContent(
                track = track,
                trackKey = track?.id,
                lyricsState = uiState.lyricsState,
                playback = playback,
                defaultArtist = defaultArtist,
                defaultTitle = defaultTitle,
                progressFlow = viewModel.playbackProgress,
                vinylModeEnabled = vinylMode,
                onSeekTo = viewModel::seekTo,
                onRetry = viewModel::retryLyrics,
                onManualSearch = viewModel::searchLyricsManually,
                onDismiss = { showLyricsSheet = false },
                onOpenQueue = {
                    showLyricsSheet = false
                    showQueueSheet = true
                },
                onToggleVinylMode = { viewModel.setVinylModeEnabled(true) },
                onTogglePlayPause = viewModel::togglePlayPause,
                onSkipPrevious = viewModel::skipPrevious,
                onSkipNext = viewModel::skipNext
            )
        }
    }

    if (showEqualizerSheet) {
        ModalBottomSheet(
            onDismissRequest = { showEqualizerSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            EqualizerSheetContent(
                state = uiState.equalizerState,
                onToggleEnabled = viewModel::setEqualizerEnabled,
                onSelectPreset = viewModel::selectEqualizerPreset,
                onBassBoostChange = viewModel::setBassBoostStrength,
                onVirtualizerChange = viewModel::setVirtualizerEnabled,
                onBandChange = viewModel::setEqualizerBand,
                onReset = {
                    viewModel.resetEqualizer()
                    showNotice("Эквалайзер сброшен")
                }
            )
        }
    }

    if (showSpeedDialog) {
        PlaybackSpeedDialog(
            currentSpeed = playback.playbackSpeed,
            onSelectSpeed = { speed ->
                viewModel.setPlaybackSpeed(speed)
                val label = String.format(Locale.US, "%.2fx", speed).replace(".00", "")
                showNotice("Скорость: $label")
            },
            onDismiss = { showSpeedDialog = false }
        )
    }

    if (showSleepTimerDialog) {
        SleepTimerDialog(
            remainingMs = playback.sleepTimerRemainingMs,
            onSelectMinutes = { mins ->
                viewModel.startSleepTimer(mins)
                showNotice("Таймер сна: $mins мин")
            },
            onCancelTimer = {
                viewModel.cancelSleepTimer()
                showNotice("Таймер сна отключён")
            },
            onDismiss = { showSleepTimerDialog = false }
        )
    }

    val density = LocalDensity.current
    val collapseThresholdPx = with(density) { 128.dp.toPx() }
    val swipeOffsetY = remember { Animatable(0f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(animatedBg)
            .drawBehind {
                if (!vinylMode && size.width > 0f && size.height > 0f) {
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(animatedBackdropTop, Color.Transparent),
                            center = Offset(size.width * 0.5f, size.height * 0.24f),
                            radius = size.width * 0.95f
                        )
                    )
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(LavenderAccent.copy(alpha = 0.09f), Color.Transparent),
                            center = Offset(size.width * 0.85f, size.height * 0.14f),
                            radius = size.width * 0.7f
                        )
                    )
                }
            }
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 560.dp)
                .graphicsLayer {
                    translationY = swipeOffsetY.value
                    val fadeProgress = (swipeOffsetY.value / 720f).coerceIn(0f, 0.42f)
                    alpha = 1f - fadeProgress
                }
                .padding(horizontal = 24.dp)
                .padding(top = 10.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .draggable(
                        orientation = Orientation.Vertical,
                        enabled = !showQueueSheet && !showLyricsSheet && !showEqualizerSheet,
                        state = rememberDraggableState { delta ->
                            scope.launch {
                                swipeOffsetY.snapTo((swipeOffsetY.value + delta).coerceAtLeast(0f))
                            }
                        },
                        onDragStopped = { velocity ->
                            scope.launch {
                                if (swipeOffsetY.value >= collapseThresholdPx || velocity >= 1000f) {
                                    swipeOffsetY.animateTo(
                                        targetValue = collapseThresholdPx * 2.2f,
                                        animationSpec = tween(durationMillis = 140)
                                    )
                                    onBack()
                                } else {
                                    swipeOffsetY.animateTo(
                                        targetValue = 0f,
                                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
                                    )
                                }
                            }
                        }
                    )
            ) {
                // Top Row: Collapse chevron | Mode Toggle Pill | Favorite & More Menu
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("player_collapse_button")
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = pillContainer,
                            border = BorderStroke(1.dp, pillBorder),
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "Свернуть плеер",
                                    tint = inkPrimary,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = pillContainer,
                        border = BorderStroke(1.dp, pillBorder),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .clickable { viewModel.setVinylModeEnabled(!vinylMode) }
                            .testTag("player_mode_toggle_pill")
                    ) {
                        Text(
                            text = if (vinylMode) "Тёмный неон" else "Кремовый винил",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = inkPrimary,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (track != null) {
                            val isFav = track.id in uiState.favoriteIds
                            IconButton(
                                onClick = { viewModel.toggleFavorite(track) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("player_favorite_button")
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = pillContainer,
                                    border = BorderStroke(1.dp, pillBorder),
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                            contentDescription = if (isFav) "Убрать из избранного" else "В избранное",
                                            tint = if (isFav) activeAccent else inkPrimary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Box {
                            IconButton(
                                onClick = { showMoreMenu = true },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("player_more_button")
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = pillContainer,
                                    border = BorderStroke(1.dp, pillBorder),
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.MoreVert,
                                            contentDescription = "Дополнительные действия",
                                            tint = inkPrimary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                            DropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false },
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Очередь (${playback.queue.size})") },
                                    leadingIcon = { Icon(SonoraIcons.QueueMusic, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        showQueueSheet = true
                                    }
                                )
                                if (track != null) {
                                    val isDownloaded = track.id in uiState.downloadedIds
                                    val isDownloading = track.id in uiState.downloadingIds
                                    val downloadPercent = uiState.downloadProgress[track.id]?.percent
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                when {
                                                    isDownloading && downloadPercent != null && downloadPercent > 0 ->
                                                        "Отменить загрузку ($downloadPercent%)"
                                                    isDownloading -> "Отменить загрузку"
                                                    isDownloaded -> "Удалить офлайн-копию"
                                                    else -> "Скачать для офлайн"
                                                }
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (isDownloaded) SonoraIcons.DownloadDone else SonoraIcons.DownloadForOffline,
                                                contentDescription = null
                                            )
                                        },
                                        onClick = {
                                            showMoreMenu = false
                                            viewModel.toggleDownload(track, ::showNotice)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Радио по треку") },
                                        leadingIcon = { Icon(SonoraIcons.Radio, contentDescription = null) },
                                        onClick = {
                                            showMoreMenu = false
                                            viewModel.startRadioFromCurrentTrack(::showNotice)
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Добавить в плейлист") },
                                        leadingIcon = { Icon(SonoraIcons.PlaylistAdd, contentDescription = null) },
                                        onClick = {
                                            showMoreMenu = false
                                            showAddToPlaylistDialog = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Поделиться") },
                                        leadingIcon = { Icon(SonoraIcons.Share, contentDescription = null) },
                                        onClick = {
                                            showMoreMenu = false
                                            val shareUrl = "https://music.youtube.com/watch?v=${Uri.encode(track.id)}"
                                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, "${track.title} — ${track.artist}\n$shareUrl")
                                            }
                                            runCatching {
                                                context.startActivity(Intent.createChooser(sendIntent, "Поделиться треком"))
                                            }
                                        }
                                    )
                                }
                                val speedLabel = String.format(Locale.US, "%.2fx", playback.playbackSpeed).replace(".00", "")
                                DropdownMenuItem(
                                    text = { Text("Скорость ($speedLabel)") },
                                    leadingIcon = { Icon(SonoraIcons.Speed, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        showSpeedDialog = true
                                    }
                                )
                                val timerRemainingMs = playback.sleepTimerRemainingMs
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (timerRemainingMs != null) {
                                                val mins = ((timerRemainingMs + 59_999L) / 60_000L).coerceAtLeast(1L)
                                                "Таймер сна ($mins мин)"
                                            } else {
                                                "Таймер сна"
                                            }
                                        )
                                    },
                                    leadingIcon = { Icon(SonoraIcons.Bedtime, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        showSleepTimerDialog = true
                                    }
                                )
                            }
                        }
                    }
                }

                if (track == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Выберите трек для прослушивания",
                            style = MaterialTheme.typography.titleMedium,
                            color = inkSecondary
                        )
                    }
                } else {
                    var seekFeedbackSide by remember(track.id) { mutableStateOf<Int?>(null) }
                    var seekFeedbackDeltaSeconds by remember(track.id) { mutableIntStateOf(0) }
                    var seekFeedbackNonce by remember(track.id) { mutableIntStateOf(0) }

                    LaunchedEffect(seekFeedbackNonce) {
                        if (seekFeedbackNonce > 0) {
                            delay(750L)
                            seekFeedbackSide = null
                            seekFeedbackDeltaSeconds = 0
                        }
                    }

                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val artSize = min(maxWidth, maxHeight).coerceAtMost(310.dp)
                        Box(
                            modifier = Modifier
                                .size(artSize)
                                .aspectRatio(1f)
                                .pointerInput(track.id, playback.durationMs) {
                                    detectTapGestures(
                                        onDoubleTap = { tapOffset ->
                                            val isRightHalf = tapOffset.x >= size.width / 2f
                                            val deltaMs = if (isRightHalf) 10_000L else -10_000L
                                            val currentProgress = viewModel.playbackProgress.value
                                            val effectiveDuration = currentProgress.durationMs
                                                .takeIf { it > 0L }
                                                ?: playback.durationMs
                                            val rawTarget = currentProgress.positionMs + deltaMs
                                            val clampedTarget = if (effectiveDuration > 0L) {
                                                rawTarget.coerceIn(0L, effectiveDuration)
                                            } else {
                                                rawTarget.coerceAtLeast(0L)
                                            }
                                            viewModel.seekTo(clampedTarget)
                                            val nextSide = if (isRightHalf) 1 else -1
                                            seekFeedbackDeltaSeconds = if (seekFeedbackSide == nextSide) {
                                                seekFeedbackDeltaSeconds + if (isRightHalf) 10 else -10
                                            } else {
                                                if (isRightHalf) 10 else -10
                                            }
                                            seekFeedbackSide = nextSide
                                            seekFeedbackNonce++
                                        }
                                    )
                                }
                                .testTag("player_artwork_double_tap_area"),
                            contentAlignment = Alignment.Center
                        ) {
                            AnimatedContent(
                                targetState = vinylMode,
                                transitionSpec = {
                                    fadeIn(tween(300)) togetherWith fadeOut(tween(240))
                                },
                                label = "vinyl_or_neon_cover"
                            ) { isVinyl ->
                                if (isVinyl) {
                                    SpinningVinylDisc(
                                        artworkUrl = track.thumbnailUrl,
                                        trackTitle = track.title,
                                        isSpinning = playback.isPlaying && !playback.isBuffering && !playback.isLoadingStream,
                                        discSize = artSize
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(artSize)
                                            .shadow(elevation = 24.dp, shape = RoundedCornerShape(32.dp))
                                            .clip(RoundedCornerShape(32.dp))
                                            .border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(32.dp))
                                            .background(ObsidianSurfaceHigh)
                                    ) {
                                        AsyncImage(
                                            model = track.thumbnailUrl,
                                            contentDescription = "Обложка ${track.title}",
                                            placeholder = painterResource(R.drawable.img_default_cover),
                                            error = painterResource(R.drawable.img_default_cover),
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                            }

                            androidx.compose.animation.AnimatedVisibility(
                                visible = seekFeedbackSide != null,
                                enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.85f),
                                exit = fadeOut(tween(220)) + scaleOut(targetScale = 0.9f),
                                modifier = Modifier
                                    .align(
                                        if (seekFeedbackSide == 1) Alignment.CenterEnd else Alignment.CenterStart
                                    )
                                    .padding(horizontal = 24.dp)
                                    .testTag("player_seek_feedback_badge")
                            ) {
                                val isForward = seekFeedbackSide == 1
                                val label = if (isForward) {
                                    "+${abs(seekFeedbackDeltaSeconds)} с"
                                } else {
                                    "-${abs(seekFeedbackDeltaSeconds)} с"
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = Color.Black.copy(alpha = 0.78f),
                                    border = BorderStroke(1.dp, AcidLime.copy(alpha = 0.7f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (!isForward) {
                                            Icon(
                                                imageVector = SonoraIcons.FastRewind,
                                                contentDescription = null,
                                                tint = AcidLime,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.titleSmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontFeatureSettings = "tnum"
                                            ),
                                            color = Color.White
                                        )
                                        if (isForward) {
                                            Icon(
                                                imageVector = SonoraIcons.FastForward,
                                                contentDescription = null,
                                                tint = AcidLime,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (track != null) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    playback.errorMessage?.let { err ->
                        SonoraCard(
                            containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                            borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = { viewModel.retryCurrentTrack() },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("player_error_retry_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Повторить",
                                        color = MaterialTheme.colorScheme.error,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                IconButton(
                                    onClick = { viewModel.clearError() },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("player_error_dismiss_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Скрыть ошибку",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }

                    // Track title & artist + Hi-Fi quality / sleep timer badge
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                            color = inkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${track.artist} ›",
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                color = inkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 10.dp)
                            )

                            val timerRemainingMs = playback.sleepTimerRemainingMs
                            val sourceBadgeText = when {
                                timerRemainingMs != null -> {
                                    val mins = ((timerRemainingMs + 59_999L) / 60_000L).coerceAtLeast(1L)
                                    "$mins мин"
                                }
                                playback.audioSource == PlaybackAudioSource.OFFLINE -> "Офлайн · Hi-Fi"
                                playback.audioSource == PlaybackAudioSource.CACHE -> "Кэш · Hi-Fi"
                                abs(playback.playbackSpeed - 1.0f) >= 0.05f ->
                                    String.format(Locale.US, "%.2fx", playback.playbackSpeed).replace(".00", "")
                                else -> "24-bit Hi-Fi"
                            }

                            Surface(
                                shape = CircleShape,
                                color = pillContainer,
                                border = BorderStroke(1.dp, pillBorder),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { showSleepTimerDialog = true }
                                    .testTag("player_audio_source_badge")
                            ) {
                                Text(
                                    text = sourceBadgeText,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = if (timerRemainingMs != null) activeAccent else inkPrimary,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    NowPlayingSeekBar(
                        progressFlow = viewModel.playbackProgress,
                        fallbackDurationMs = playback.durationMs,
                        onSeekTo = viewModel::seekTo,
                        activeTrackColor = activeAccent,
                        inactiveTrackColor = if (vinylMode) {
                            WarmCreamInk.copy(alpha = 0.16f)
                        } else {
                            ObsidianSurfaceHighest
                        },
                        thumbFillColor = activeAccent,
                        thumbBorderColor = animatedBg,
                        timeColor = inkSecondary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = viewModel::toggleShuffle,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("player_shuffle_button")
                        ) {
                            Icon(
                                imageVector = SonoraIcons.Shuffle,
                                contentDescription = "Перемешать",
                                tint = if (playback.shuffleEnabled) activeAccent else inkPrimary.copy(alpha = 0.72f)
                            )
                        }

                        IconButton(
                            onClick = viewModel::skipPrevious,
                            modifier = Modifier
                                .size(54.dp)
                                .testTag("player_prev_button")
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = pillContainer,
                                border = BorderStroke(1.dp, pillBorder),
                                modifier = Modifier.size(46.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = SonoraIcons.SkipPrevious,
                                        contentDescription = "Предыдущий трек",
                                        tint = inkPrimary,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            }
                        }

                        FilledIconButton(
                            onClick = viewModel::togglePlayPause,
                            shape = CircleShape,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = playBtnBg,
                                contentColor = playBtnFg
                            ),
                            modifier = Modifier
                                .size(72.dp)
                                .testTag("player_play_pause_button")
                        ) {
                            if (playback.isLoadingStream || playback.isBuffering) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(28.dp),
                                    strokeWidth = 3.dp,
                                    color = playBtnFg
                                )
                            } else {
                                Icon(
                                    imageVector = if (playback.isPlaying) {
                                        SonoraIcons.Pause
                                    } else {
                                        Icons.Rounded.PlayArrow
                                    },
                                    contentDescription = if (playback.isPlaying) "Пауза" else "Воспроизвести",
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                        }

                        IconButton(
                            onClick = viewModel::skipNext,
                            modifier = Modifier
                                .size(54.dp)
                                .testTag("player_next_button")
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = pillContainer,
                                border = BorderStroke(1.dp, pillBorder),
                                modifier = Modifier.size(46.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = SonoraIcons.SkipNext,
                                        contentDescription = "Следующий трек",
                                        tint = inkPrimary,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = viewModel::cycleRepeatMode,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("player_repeat_button")
                        ) {
                            val repeatIcon = when (playback.repeatMode) {
                                RepeatMode.ONE -> SonoraIcons.RepeatOne
                                else -> SonoraIcons.Repeat
                            }
                            Icon(
                                imageVector = repeatIcon,
                                contentDescription = "Режим повтора",
                                tint = if (playback.repeatMode != RepeatMode.OFF) {
                                    activeAccent
                                } else {
                                    inkPrimary.copy(alpha = 0.72f)
                                }
                            )
                        }
                    }

                    // Bottom bar: [Equalizer] [Current Lyric Snippet Pill] [Queue]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { showEqualizerSheet = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("player_equalizer_button")
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = pillContainer,
                                border = BorderStroke(
                                    1.dp,
                                    if (uiState.equalizerState.isEnabled) activeAccent.copy(alpha = 0.65f) else pillBorder
                                ),
                                modifier = Modifier.size(44.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = SonoraIcons.Equalizer,
                                        contentDescription = "Эквалайзер",
                                        tint = if (uiState.equalizerState.isEnabled) activeAccent else inkPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        Surface(
                            shape = CircleShape,
                            color = pillContainer,
                            border = BorderStroke(1.dp, pillBorder),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp)
                                .minimumInteractiveComponentSize()
                                .clip(CircleShape)
                                .clickable { showLyricsSheet = true }
                                .testTag("player_lyrics_button")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = currentLyricSnippet,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                                    color = inkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        IconButton(
                            onClick = { showQueueSheet = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("player_queue_button")
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = pillContainer,
                                border = BorderStroke(1.dp, pillBorder),
                                modifier = Modifier.size(44.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = SonoraIcons.QueueMusic,
                                        contentDescription = "Открыть очередь",
                                        tint = inkPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 56.dp, start = 16.dp, end = 16.dp)
        )
    }
}

@Composable
private fun SpinningVinylDisc(
    artworkUrl: String?,
    trackTitle: String,
    isSpinning: Boolean,
    discSize: Dp
) {
    var rotationAngle by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isSpinning) {
        if (!isSpinning) return@LaunchedEffect
        var lastFrameNanos = 0L
        while (isActive) {
            withFrameNanos { frameNanos ->
                if (lastFrameNanos != 0L) {
                    val deltaSec = (frameNanos - lastFrameNanos) / 1_000_000_000f
                    rotationAngle = (rotationAngle + deltaSec * 28f) % 360f
                }
                lastFrameNanos = frameNanos
            }
        }
    }

    Box(
        modifier = Modifier
            .size(discSize)
            .shadow(elevation = 24.dp, shape = CircleShape, spotColor = Color(0x66000000)),
        contentAlignment = Alignment.Center
    ) {
        // Vinyl disc body + concentric grooves
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF1F2024), Color(0xFF0E0F11), Color(0xFF191A1E)),
                    center = center,
                    radius = radius
                ),
                radius = radius
            )

            // Fine concentric vinyl grooves
            val grooveStart = radius * 0.43f
            val grooveEnd = radius * 0.96f
            val step = (grooveEnd - grooveStart) / 14f
            for (i in 1..13) {
                val r = grooveStart + step * i
                drawCircle(
                    color = Color.White.copy(alpha = if (i % 3 == 0) 0.09f else 0.04f),
                    radius = r,
                    style = Stroke(width = 1.1f)
                )
            }

            // Subtle stationary vinyl light sheen arcs
            drawArc(
                color = Color.White.copy(alpha = 0.09f),
                startAngle = -55f,
                sweepAngle = 55f,
                useCenter = false,
                style = Stroke(width = radius * 0.22f, cap = StrokeCap.Round),
                topLeft = Offset(center.x - radius * 0.68f, center.y - radius * 0.68f),
                size = androidx.compose.ui.geometry.Size(radius * 1.36f, radius * 1.36f)
            )
            drawArc(
                color = Color.White.copy(alpha = 0.07f),
                startAngle = 125f,
                sweepAngle = 45f,
                useCenter = false,
                style = Stroke(width = radius * 0.18f, cap = StrokeCap.Round),
                topLeft = Offset(center.x - radius * 0.68f, center.y - radius * 0.68f),
                size = androidx.compose.ui.geometry.Size(radius * 1.36f, radius * 1.36f)
            )
        }

        // Rotating center album label
        Box(
            modifier = Modifier
                .size(discSize * 0.39f)
                .graphicsLayer { rotationZ = rotationAngle }
                .clip(CircleShape)
                .border(2.dp, Color(0xFF2B2C30), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = artworkUrl,
                contentDescription = "Виниловая обложка $trackTitle",
                placeholder = painterResource(R.drawable.img_default_cover),
                error = painterResource(R.drawable.img_default_cover),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Center spindle hole
        Box(
            modifier = Modifier
                .size(16.dp)
                .clip(CircleShape)
                .background(WarmCream)
                .border(2.5.dp, Color(0xFF141517), CircleShape)
        )
    }
}
