package com.example.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.MoodCategory
import com.example.domain.model.TempoTier
import com.example.ui.components.SonoraCard
import com.example.ui.components.SonoraFilterPill
import com.example.ui.components.SonoraIcons
import com.example.ui.components.SonoraSectionTitle
import com.example.ui.components.SonoraSettingsActionRow
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SonoraSubScreenTopBar(
    title: String,
    onBack: () -> Unit,
    backTestTag: String,
    actions: @Composable () -> Unit = {}
) {
    TopAppBar(
        windowInsets = WindowInsets(0, 0, 0, 0),
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        navigationIcon = {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag(backTestTag)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Назад",
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        },
        actions = { actions() },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent
        )
    )
}

@Composable
fun TasteProfileScreen(
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
    viewModel: TasteProfileViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showResetConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = { Text("Сбросить профиль вкусов?") },
            text = {
                Text(
                    text = "Все накопленные сигналы дослушиваний, повторов и пропусков будут очищены. Избранное и плейлисты сохранятся.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showResetConfirm = false
                        viewModel.resetTasteProfile {
                            onShowMessage("Профиль музыкальных вкусов сброшен")
                        }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_reset_taste_button")
                ) {
                    Text("Сбросить", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text("Отмена")
                }
            }
        )
    }

    val snapshot = uiState.snapshot

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        SonoraSubScreenTopBar(
            title = "Статистика и вкусы",
            onBack = onBack,
            backTestTag = "taste_profile_back_button",
            actions = {
                IconButton(
                    onClick = { viewModel.refresh() },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("taste_profile_refresh_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Обновить статистику",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "taste_overview_card") {
                SonoraCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = SonoraIcons.GraphicEq,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Локальный профиль вкусов",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Анализ строится только на вашем устройстве",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StatPillBox(
                                value = snapshot.totalCompletedPlays.toString(),
                                label = "Дослушано",
                                modifier = Modifier.weight(1f)
                            )
                            StatPillBox(
                                value = snapshot.totalRepeats.toString(),
                                label = "Повторы",
                                modifier = Modifier.weight(1f)
                            )
                            StatPillBox(
                                value = snapshot.totalQuickSkips.toString(),
                                label = "Пропуски",
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StatPillBox(
                                value = uiState.favoritesCount.toString(),
                                label = "Избранное",
                                modifier = Modifier.weight(1f)
                            )
                            StatPillBox(
                                value = uiState.downloadsCount.toString(),
                                label = "Офлайн",
                                modifier = Modifier.weight(1f)
                            )
                            StatPillBox(
                                value = uiState.historyCount.toString(),
                                label = "В истории",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            if (snapshot.trackedTracksCount == 0 && snapshot.topMoods.isEmpty() && snapshot.topArtists.isEmpty()) {
                item(key = "taste_empty_state") {
                    SonoraCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Пока недостаточно данных",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Послушайте несколько треков — Sonora автоматически определит любимые настроения, темп и исполнителей для персональных миксов.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }

            if (snapshot.topMoods.isNotEmpty()) {
                item(key = "taste_moods_section") {
                    val maxScore = remember(snapshot.topMoods) {
                        snapshot.topMoods.maxOf { it.second }.coerceAtLeast(0.1f)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SonoraSectionTitle(title = "ЛЮБИМЫЕ НАСТРОЕНИЯ")
                        SonoraCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                snapshot.topMoods.forEach { (mood, score) ->
                                    TasteProgressRow(
                                        label = moodLabel(mood),
                                        valueLabel = String.format(Locale.US, "%.1f", score),
                                        fraction = (score / maxScore).coerceIn(0.06f, 1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (snapshot.topTempos.isNotEmpty()) {
                item(key = "taste_tempos_section") {
                    val maxTempo = remember(snapshot.topTempos) {
                        snapshot.topTempos.maxOf { it.second }.coerceAtLeast(0.1f)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SonoraSectionTitle(title = "БАЛАНС ТЕМПА")
                        SonoraCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                snapshot.topTempos.forEach { (tempo, score) ->
                                    TasteProgressRow(
                                        label = tempoLabel(tempo),
                                        valueLabel = String.format(Locale.US, "%.1f", score),
                                        fraction = (score / maxTempo).coerceIn(0.06f, 1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (snapshot.topArtists.isNotEmpty()) {
                item(key = "taste_artists_section") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SonoraSectionTitle(title = "ТОП ИСПОЛНИТЕЛЕЙ")
                        SonoraCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                snapshot.topArtists.forEachIndexed { index, (artist, score) ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Text(
                                            text = "${index + 1}",
                                            style = MaterialTheme.typography.titleSmall.copy(
                                                fontWeight = FontWeight.ExtraBold,
                                                fontFeatureSettings = "tnum"
                                            ),
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(24.dp),
                                            textAlign = TextAlign.Center
                                        )
                                        Text(
                                            text = artist.replaceFirstChar { it.uppercase() },
                                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.primaryContainer
                                        ) {
                                            Text(
                                                text = String.format(Locale.US, "%.1f", score),
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    fontFeatureSettings = "tnum"
                                                ),
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "taste_reset_section") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SonoraSectionTitle(title = "УПРАВЛЕНИЕ ПРОФИЛЕМ")
                    SonoraCard(modifier = Modifier.fillMaxWidth()) {
                        SonoraSettingsActionRow(
                            title = "Сбросить профиль вкусов",
                            subtitle = "Начать подбор рекомендаций с чистого листа",
                            valueText = "Сброс",
                            icon = SonoraIcons.DeleteOutline,
                            iconTint = MaterialTheme.colorScheme.error,
                            onClick = { showResetConfirm = true },
                            modifier = Modifier.testTag("taste_profile_reset_button")
                        )
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun StatPillBox(
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontFeatureSettings = "tnum"
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TasteProgressRow(
    label: String,
    valueLabel: String,
    fraction: Float
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = MaterialTheme.colorScheme.primary
            )
        }
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
        )
    }
}

private fun moodLabel(mood: MoodCategory): String = when (mood) {
    MoodCategory.ENERGETIC -> "Энергия"
    MoodCategory.WORKOUT_DRIVE -> "Тренировка и драйв"
    MoodCategory.CHILL_FOCUS -> "Чилл и фокус"
    MoodCategory.NIGHT_SYNTH -> "Ночной синт"
    MoodCategory.ACOUSTIC_CALM -> "Акустика и спокойствие"
    MoodCategory.MELANCHOLIC -> "Меланхолия"
    MoodCategory.JAZZ_LOUNGE -> "Джаз и лаунж"
    MoodCategory.GENERAL -> "Разное"
}

private fun tempoLabel(tempo: TempoTier): String = when (tempo) {
    TempoTier.SLOW -> "Медленный"
    TempoTier.MEDIUM -> "Средний"
    TempoTier.UPBEAT -> "Бодрый"
    TempoTier.HIGH_ENERGY -> "Высокий драйв"
}
