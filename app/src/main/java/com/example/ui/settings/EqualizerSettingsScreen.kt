package com.example.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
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
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    TextButton(
                        onClick = {
                            viewModel.resetEqualizer()
                            showPresetSheet = false
                            onShowMessage("Параметры эквалайзера сброшены")
                        }
                    ) {
                        Text("Сбросить", color = MaterialTheme.colorScheme.primary)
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
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        SonoraSubScreenTopBar(
            title = "Эквалайзер и DSP",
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
                    Text("Сброс", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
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

        if (state.bandLevels.isNotEmpty()) {
            EqualizerFrequencyCurveCard(state = state)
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

@Composable
private fun EqualizerFrequencyCurveCard(state: EqualizerState) {
    val activeColor = if (state.isEnabled) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    }
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)
    val zeroLineColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
    val dotCenterColor = MaterialTheme.colorScheme.surface
    val minMb = state.minLevelMb.toFloat()
    val maxMb = state.maxLevelMb.toFloat().coerceAtLeast(minMb + 1f)
    val bassLiftMb = (state.bassBoostStrength / 1000f) * 350f

    SonoraCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("equalizer_frequency_curve_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Амплитудно-частотная кривая",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = if (state.isEnabled) state.activePresetLabel else "Байпас",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = activeColor
                )
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(112.dp)
            ) {
                val padX = 14.dp.toPx()
                val padY = 12.dp.toPx()
                val plotW = (size.width - padX * 2f).coerceAtLeast(1f)
                val plotH = (size.height - padY * 2f).coerceAtLeast(1f)
                val midY = padY + plotH / 2f

                // Reference grid lines (+50%, 0 dB, -50%)
                drawLine(
                    color = gridColor,
                    start = Offset(padX, padY + plotH * 0.25f),
                    end = Offset(padX + plotW, padY + plotH * 0.25f),
                    strokeWidth = 1.dp.toPx()
                )
                drawLine(
                    color = zeroLineColor,
                    start = Offset(padX, midY),
                    end = Offset(padX + plotW, midY),
                    strokeWidth = 1.25.dp.toPx()
                )
                drawLine(
                    color = gridColor,
                    start = Offset(padX, padY + plotH * 0.75f),
                    end = Offset(padX + plotW, padY + plotH * 0.75f),
                    strokeWidth = 1.dp.toPx()
                )

                val count = state.bandLevels.size
                val points = List(count) { idx ->
                    val rawLevel = state.bandLevels[idx].toFloat()
                    val bassContribution = when (idx) {
                        0 -> bassLiftMb
                        1 -> bassLiftMb * 0.45f
                        else -> 0f
                    }
                    val effective = if (state.isEnabled) {
                        (rawLevel + bassContribution).coerceIn(minMb, maxMb)
                    } else {
                        rawLevel.coerceIn(minMb, maxMb)
                    }
                    val normalized = ((effective - minMb) / (maxMb - minMb)).coerceIn(0f, 1f)
                    val x = if (count == 1) padX + plotW / 2f else padX + (plotW * idx) / (count - 1)
                    val y = padY + plotH * (1f - normalized)
                    Offset(x, y)
                }

                val curvePath = Path().apply {
                    moveTo(points.first().x, points.first().y)
                    for (i in 0 until points.lastIndex) {
                        val p0 = points[i]
                        val p1 = points[i + 1]
                        val cx = (p0.x + p1.x) / 2f
                        cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                    }
                }

                val fillPath = Path().apply {
                    addPath(curvePath)
                    lineTo(points.last().x, padY + plotH)
                    lineTo(points.first().x, padY + plotH)
                    close()
                }

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            activeColor.copy(alpha = if (state.isEnabled) 0.28f else 0.12f),
                            activeColor.copy(alpha = 0.02f)
                        ),
                        startY = padY,
                        endY = padY + plotH
                    )
                )

                drawPath(
                    path = curvePath,
                    color = activeColor,
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                )

                points.forEach { pt ->
                    drawCircle(
                        color = activeColor,
                        radius = 4.5.dp.toPx(),
                        center = pt
                    )
                    drawCircle(
                        color = dotCenterColor,
                        radius = 2.dp.toPx(),
                        center = pt
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                state.bandLevels.indices.forEach { idx ->
                    val hz = state.bandFrequenciesHz.getOrElse(idx) { 0 }
                    val label = when {
                        hz >= 1000 && hz % 1000 == 0 -> "${hz / 1000}к"
                        hz >= 1000 -> String.format(Locale.US, "%.1fк", hz / 1000f)
                        else -> "$hz"
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

