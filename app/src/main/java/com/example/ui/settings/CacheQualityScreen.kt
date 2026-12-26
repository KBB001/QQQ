package com.example.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.common.DurationFormatter
import com.example.domain.model.AudioQuality
import com.example.ui.components.SonoraCard
import com.example.ui.components.SonoraIcons
import com.example.ui.components.SonoraSectionTitle
import com.example.ui.components.SonoraSettingsActionRow
import com.example.ui.components.SonoraSettingsDivider
import com.example.ui.components.SonoraSettingsSwitchRow

@Composable
fun CacheQualityScreen(
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
    onOpenDownloadsQueue: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showClearDownloadsDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refreshCacheSize()
    }

    val totalBytes = uiState.totalStorageBytes
    val streamCacheLabel = DurationFormatter.formatBytes(uiState.cacheSizeBytes)
    val offlineBytesLabel = DurationFormatter.formatBytes(uiState.offlineDownloadsBytes)
    val totalStorageLabel = DurationFormatter.formatBytes(totalBytes)

    if (showClearDownloadsDialog) {
        AlertDialog(
            onDismissRequest = { showClearDownloadsDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = { Text("Удалить все офлайн-треки?") },
            text = {
                Text(
                    text = "Будет удалено ${DurationFormatter.formatTrackCount(uiState.offlineTracksCount)} ($offlineBytesLabel) с памяти устройства. Избранное и плейлисты сохранятся.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearDownloadsDialog = false
                        viewModel.clearOfflineDownloads { removed ->
                            onShowMessage("Удалено офлайн-треков: $removed")
                        }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_clear_offline_downloads_button")
                ) {
                    Text("Удалить", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDownloadsDialog = false }) {
                    Text("Отмена")
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        SonoraSubScreenTopBar(
            title = "Качество кэша и память",
            onBack = onBack,
            backTestTag = "cache_quality_back_button"
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SonoraSectionTitle(title = "ИСПОЛЬЗОВАНИЕ ПАМЯТИ")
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
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = SonoraIcons.Storage,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                    Column {
                                        Text(
                                            text = "Занято Sonora",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = if (uiState.offlineTracksCount > 0) {
                                                "${DurationFormatter.formatTrackCount(uiState.offlineTracksCount)} в офлайн-доступе"
                                            } else {
                                                "Офлайн-загрузок пока нет"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Text(
                                    text = totalStorageLabel,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.ExtraBold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            val denom = totalBytes.coerceAtLeast(1L).toFloat()
                            val offlineRatio = (uiState.offlineDownloadsBytes / denom).coerceIn(0f, 1f)
                            val streamRatio = (uiState.cacheSizeBytes / denom).coerceIn(0f, 1f)

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            ) {
                                if (offlineRatio > 0f) {
                                    Box(
                                        modifier = Modifier
                                            .weight(offlineRatio.coerceAtLeast(0.02f))
                                            .height(8.dp)
                                            .background(MaterialTheme.colorScheme.primary)
                                    )
                                }
                                if (streamRatio > 0f) {
                                    Box(
                                        modifier = Modifier
                                            .weight(streamRatio.coerceAtLeast(0.02f))
                                            .height(8.dp)
                                            .background(MaterialTheme.colorScheme.secondary)
                                    )
                                }
                                val remainingRatio = (1f - offlineRatio - streamRatio).coerceAtLeast(0f)
                                if (totalBytes == 0L || remainingRatio > 0.01f) {
                                    Spacer(modifier = Modifier.weight(remainingRatio.coerceAtLeast(0.01f)))
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary)
                                    )
                                    Text(
                                        text = "Офлайн: $offlineBytesLabel",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.secondary)
                                    )
                                    Text(
                                        text = "Потоковый кэш: $streamCacheLabel",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SonoraSectionTitle(title = "КАЧЕСТВО АУДИОПОТОКА И ОФЛАЙН-ФАЙЛОВ")
                    SonoraCard(modifier = Modifier.fillMaxWidth()) {
                        AudioQuality.entries.forEachIndexed { index, quality ->
                            val selected = uiState.settings.audioQuality == quality
                            val title = when (quality) {
                                AudioQuality.HIGH -> "Высокое (максимальный поток)"
                                AudioQuality.BALANCED -> "Сбалансированное"
                                AudioQuality.DATA_SAVER -> "Экономия трафика"
                            }
                            val subtitle = when (quality) {
                                AudioQuality.HIGH -> "Максимальный битрейт • до 320 kbps"
                                AudioQuality.BALANCED -> "Оптимальный баланс • ~128 kbps"
                                AudioQuality.DATA_SAVER -> "Минимальный расход трафика • ~64 kbps"
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.setAudioQuality(quality)
                                        onShowMessage("Качество: $title")
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp)
                                    .testTag("quality_option_${quality.name}"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = {
                                        viewModel.setAudioQuality(quality)
                                        onShowMessage("Качество: $title")
                                    },
                                    colors = RadioButtonDefaults.colors(
                                        selectedColor = MaterialTheme.colorScheme.primary,
                                        unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            if (index < AudioQuality.entries.lastIndex) {
                                SonoraSettingsDivider()
                            }
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SonoraSectionTitle(title = "УПРАВЛЕНИЕ КЭШЕМ И ЗАГРУЗКАМИ")
                    SonoraCard(modifier = Modifier.fillMaxWidth()) {
                        SonoraSettingsActionRow(
                            title = "Очередь загрузок",
                            subtitle = "Прогресс, повторы и история офлайн-скачиваний",
                            valueText = "Открыть",
                            icon = SonoraIcons.FileDownload,
                            iconTint = MaterialTheme.colorScheme.primary,
                            onClick = onOpenDownloadsQueue,
                            modifier = Modifier.testTag("cache_quality_open_downloads_queue_button")
                        )
                        SonoraSettingsDivider()
                        SonoraSettingsSwitchRow(
                            title = "Автоматическая загрузка избранного",
                            subtitle = "Скачивать треки из Избранного по Wi-Fi",
                            icon = SonoraIcons.DownloadForOffline,
                            checked = uiState.settings.autoDownloadFavoritesWifi,
                            onCheckedChange = { enabled ->
                                viewModel.setAutoDownloadFavoritesWifi(enabled)
                                onShowMessage(
                                    if (enabled) "Автозагрузка избранного по Wi-Fi включена"
                                    else "Автозагрузка избранного отключена"
                                )
                            },
                            testTag = "toggle_auto_download_favorites_wifi"
                        )
                        SonoraSettingsDivider()
                        SonoraSettingsActionRow(
                            title = "Очистить потоковый кэш",
                            subtitle = "Удалить временный буфер стриминга (до 256 МБ LRU)",
                            valueText = streamCacheLabel,
                            icon = SonoraIcons.CleaningServices,
                            onClick = {
                                viewModel.clearCache { onShowMessage("Потоковый кэш очищен") }
                            },
                            modifier = Modifier.testTag("cache_quality_clear_button")
                        )
                        SonoraSettingsDivider()
                        SonoraSettingsActionRow(
                            title = "Удалить все офлайн-треки",
                            subtitle = if (uiState.offlineTracksCount > 0) {
                                "Освободить память от ${DurationFormatter.formatTrackCount(uiState.offlineTracksCount)}"
                            } else {
                                "Нет сохранённых офлайн-треков"
                            },
                            valueText = offlineBytesLabel,
                            icon = SonoraIcons.DeleteOutline,
                            iconTint = if (uiState.offlineTracksCount > 0) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            onClick = {
                                if (uiState.offlineTracksCount > 0) {
                                    showClearDownloadsDialog = true
                                } else {
                                    onShowMessage("Нет скачанных треков для удаления")
                                }
                            },
                            modifier = Modifier.testTag("cache_quality_clear_downloads_button")
                        )
                    }
                }
            }
        }
    }
}
