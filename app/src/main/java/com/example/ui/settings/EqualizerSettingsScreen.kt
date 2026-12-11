package com.example.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.playback.EqualizerState
import com.example.ui.components.SonoraCard
import com.example.ui.components.SonoraFilterPill
import com.example.ui.components.SonoraIcons
import com.example.ui.components.SonoraSettingsActionRow
import com.example.ui.components.SonoraSettingsDivider
import com.example.ui.components.SonoraSettingsSwitchRow
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EqualizerScreen(
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val eq = uiState.equalizerState
    var showPresetSheet by remember { mutableStateOf(false) }

    if (showPresetSheet) {
        ModalBottomSheet(
            onDismissRequest = { showPresetSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Пресеты эквалайзера",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    TextButton(
                        onClick = {
                            viewModel.resetEqualizer()
                            showPresetSheet = false
                            onShowMessage("Параметры эквалайзера сброшены")
                        }
                    ) {
                        Text("Сбросить")
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    eq.presetNames.forEachIndexed { index, name ->
                        SonoraFilterPill(
                            label = name,
                            selected = !eq.customBandsApplied && index == eq.selectedPresetIndex,
                            onClick = {
                                viewModel.selectEqualizerPreset(index)
                                showPresetSheet = false
                            }
                        )
                    }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        SonoraSubScreenTopBar(
            title = "Эквалайзер",
            onBack = onBack,
            backTestTag = "equalizer_screen_back_button",
            actions = {
                TextButton(
                    onClick = {
                        viewModel.resetEqualizer()
                        onShowMessage("Эквалайзер сброшен")
                    },
                    modifier = Modifier.testTag("equalizer_reset_button")
                ) {
                    Text("Сброс", color = MaterialTheme.colorScheme.primary)
                }
            }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item {
                EqualizerControlsCardAndSliders(
                    state = eq,
                    onToggleEnabled = viewModel::setEqualizerEnabled,
                    onOpenPresets = { showPresetSheet = true },
                    onSelectPreset = viewModel::selectEqualizerPreset,
                    onBassBoostChange = viewModel::setBassBoostStrength,
                    onVirtualizerChange = viewModel::setVirtualizerEnabled,
                    onBandChange = viewModel::setEqualizerBand
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EqualizerControlsCardAndSliders(
    state: EqualizerState,
    onToggleEnabled: (Boolean) -> Unit,
    onOpenPresets: (() -> Unit)? = null,
    onSelectPreset: (Int) -> Unit,
    onBassBoostChange: (Int) -> Unit,
    onVirtualizerChange: (Boolean) -> Unit,
    onBandChange: (Int, Short) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        SonoraCard(modifier = Modifier.fillMaxWidth()) {
            SonoraSettingsSwitchRow(
                title = "Аудиообработка",
                subtitle = if (state.isAvailable) {
                    if (state.isEnabled) "Подключено к текущему аудиопотоку" else "Включите для обработки звука"
                } else {
                    "Настройки сохранятся и применятся при запуске трека"
                },
                icon = SonoraIcons.Equalizer,
                checked = state.isEnabled,
                onCheckedChange = onToggleEnabled,
                testTag = "equalizer_master_switch"
            )

            SonoraSettingsDivider()

            SonoraSettingsActionRow(
                title = "Пресет эквалайзера",
                subtitle = "Готовые кривые частотных полос",
                valueText = state.activePresetLabel,
                icon = SonoraIcons.GraphicEq,
                iconTint = if (state.isEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                onClick = {
                    if (onOpenPresets != null) {
                        onOpenPresets()
                    } else if (state.presetNames.isNotEmpty()) {
                        val nextIdx = (state.selectedPresetIndex + 1) % state.presetNames.size
                        onSelectPreset(nextIdx)
                    }
                },
                modifier = Modifier.testTag("equalizer_preset_row")
            )

            SonoraSettingsDivider()

            val bassDb = (state.bassBoostStrength / 1000f) * 15f
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Усиление баса",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Аппаратное насыщение низких частот",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = if (state.bassBoostStrength == 0) {
                            "0.0 дБ"
                        } else {
                            String.format(Locale.US, "+%.1f дБ", bassDb)
                        },
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = if (state.isEnabled && state.bassBoostStrength > 0) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Slider(
                    value = state.bassBoostStrength.toFloat(),
                    onValueChange = { onBassBoostChange(it.toInt()) },
                    valueRange = 0f..1000f,
                    enabled = state.isEnabled && state.bassBoostSupported,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.onBackground,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                    ),
                    modifier = Modifier.testTag("equalizer_bass_boost_slider")
                )
            }

            SonoraSettingsDivider()

            SonoraSettingsSwitchRow(
                title = "Объёмный звук",
                subtitle = if (state.virtualizerSupported) {
                    "Пространственное аудио для наушников"
                } else {
                    "Эффект не поддерживается аудиовыходом устройства"
                },
                icon = SonoraIcons.Headphones,
                checked = state.virtualizerEnabled,
                onCheckedChange = onVirtualizerChange,
                enabled = state.isEnabled && state.virtualizerSupported,
                testTag = "equalizer_virtualizer_switch"
            )
        }

        if (state.presetNames.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                state.presetNames.forEachIndexed { index, name ->
                    SonoraFilterPill(
                        label = name,
                        selected = !state.customBandsApplied && index == state.selectedPresetIndex,
                        onClick = { onSelectPreset(index) },
                        modifier = Modifier.testTag("equalizer_preset_pill_$index")
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            state.bandLevels.forEachIndexed { index, levelMb ->
                val hz = state.bandFrequenciesHz.getOrElse(index) { 0 }
                val freqLabel = when {
                    hz >= 1000 && hz % 1000 == 0 -> "${hz / 1000} кГц"
                    hz >= 1000 -> String.format(Locale.US, "%.1f кГц", hz / 1000f)
                    else -> "$hz Гц"
                }
                val db = levelMb / 100f
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = freqLabel,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = String.format(Locale.US, "%+.1f дБ", db),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = if (state.isEnabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    Slider(
                        value = levelMb.toFloat(),
                        onValueChange = { onBandChange(index, it.toInt().toShort()) },
                        valueRange = state.minLevelMb.toFloat()..state.maxLevelMb.toFloat(),
                        enabled = state.isEnabled,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.onBackground,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                        ),
                        modifier = Modifier.testTag("equalizer_band_slider_$index")
                    )
                }
            }
        }
    }
}
