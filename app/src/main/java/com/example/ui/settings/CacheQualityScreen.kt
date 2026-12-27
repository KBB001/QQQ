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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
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
    val context = LocalContext.current
    var showClearDownloadsDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refreshCacheSize()
    }

    val totalBytes = uiState.totalStorageBytes
    val streamCacheLabel = DurationFormatter.formatBytes(uiState.cacheSizeBytes)
    val offlineBytesLabel = DurationFormatter.formatBytes(uiState.offlineDownloadsBytes)
    val totalStorageLabel = DurationFormatter.formatBytes(totalBytes)
    val offlineTracksLabel = DurationFormatter.formatTrackCount(uiState.offlineTracksCount)

    if (showClearDownloadsDialog) {
        AlertDialog(
            onDismissRequest = { showClearDownloadsDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = { Text(stringResource(R.string.cache_delete_offline_title)) },
            text = {
                Text(
                    text = stringResource(
                        R.string.cache_delete_offline_body,
                        offlineTracksLabel,
                        offlineBytesLabel
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearDownloadsDialog = false
                        viewModel.clearOfflineDownloads { removed ->
                            onShowMessage(context.getString(R.string.cache_deleted_count, removed))
                        }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_clear_offline_downloads_button")
                ) {
                    Text(stringResource(R.string.action_delete), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDownloadsDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        SonoraSubScreenTopBar(
            title = stringResource(R.string.cache_screen_title),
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
                    SonoraSectionTitle(title = stringResource(R.string.cache_storage_usage_header))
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
                                            text = stringResource(R.string.cache_used_by_sonora),
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = if (uiState.offlineTracksCount > 0) {
                                                stringResource(
                                                    R.string.cache_offline_available_fmt,
                                                    offlineTracksLabel
                                                )
                                            } else {
                                                stringResource(R.string.cache_no_offline_yet)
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
                                        text = stringResource(R.string.cache_offline_chip, offlineBytesLabel),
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
                                        text = stringResource(R.string.cache_stream_chip, streamCacheLabel),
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
                    SonoraSectionTitle(title = stringResource(R.string.cache_quality_header))
                    SonoraCard(modifier = Modifier.fillMaxWidth()) {
                        AudioQuality.entries.forEachIndexed { index, quality ->
                            val selected = uiState.settings.audioQuality == quality
                            val title = when (quality) {
                                AudioQuality.HIGH -> stringResource(R.string.quality_high_title)
                                AudioQuality.BALANCED -> stringResource(R.string.quality_balanced_title)
                                AudioQuality.DATA_SAVER -> stringResource(R.string.quality_saver_title)
                            }
                            val subtitle = when (quality) {
                                AudioQuality.HIGH -> stringResource(R.string.quality_high_sub)
                                AudioQuality.BALANCED -> stringResource(R.string.quality_balanced_sub)
                                AudioQuality.DATA_SAVER -> stringResource(R.string.quality_saver_sub)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.setAudioQuality(quality)
                                        onShowMessage(context.getString(R.string.quality_selected_toast, title))
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp)
                                    .testTag("quality_option_${quality.name}"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = {
                                        viewModel.setAudioQuality(quality)
                                        onShowMessage(context.getString(R.string.quality_selected_toast, title))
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
                    SonoraSectionTitle(title = stringResource(R.string.cache_management_header))
                    SonoraCard(modifier = Modifier.fillMaxWidth()) {
                        SonoraSettingsActionRow(
                            title = stringResource(R.string.download_queue_title),
                            subtitle = stringResource(R.string.cache_download_queue_sub),
                            valueText = stringResource(R.string.action_open),
                            icon = SonoraIcons.FileDownload,
                            iconTint = MaterialTheme.colorScheme.primary,
                            onClick = onOpenDownloadsQueue,
                            modifier = Modifier.testTag("cache_quality_open_downloads_queue_button")
                        )
                        SonoraSettingsDivider()
                        SonoraSettingsSwitchRow(
                            title = stringResource(R.string.cache_auto_download_title),
                            subtitle = stringResource(R.string.cache_auto_download_sub),
                            icon = SonoraIcons.DownloadForOffline,
                            checked = uiState.settings.autoDownloadFavoritesWifi,
                            onCheckedChange = { enabled ->
                                viewModel.setAutoDownloadFavoritesWifi(enabled)
                                onShowMessage(
                                    context.getString(
                                        if (enabled) R.string.cache_auto_download_on
                                        else R.string.cache_auto_download_off
                                    )
                                )
                            },
                            testTag = "toggle_auto_download_favorites_wifi"
                        )
                        SonoraSettingsDivider()
                        SonoraSettingsActionRow(
                            title = stringResource(R.string.settings_clear_stream_cache_title),
                            subtitle = stringResource(R.string.cache_clear_stream_sub),
                            valueText = streamCacheLabel,
                            icon = SonoraIcons.CleaningServices,
                            onClick = {
                                viewModel.clearCache {
                                    onShowMessage(context.getString(R.string.settings_stream_cache_cleared))
                                }
                            },
                            modifier = Modifier.testTag("cache_quality_clear_button")
                        )
                        SonoraSettingsDivider()
                        SonoraSettingsActionRow(
                            title = stringResource(R.string.cache_delete_all_offline_title),
                            subtitle = if (uiState.offlineTracksCount > 0) {
                                stringResource(R.string.cache_free_memory_sub, offlineTracksLabel)
                            } else {
                                stringResource(R.string.cache_no_saved_offline)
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
                                    onShowMessage(context.getString(R.string.cache_no_offline_to_delete))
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
