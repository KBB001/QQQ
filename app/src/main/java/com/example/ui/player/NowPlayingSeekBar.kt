package com.example.ui.player

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.common.DurationFormatter
import com.example.domain.model.PlaybackProgress
import kotlinx.coroutines.flow.StateFlow

import androidx.compose.ui.graphics.Color

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NowPlayingSeekBar(
    progressFlow: StateFlow<PlaybackProgress>,
    fallbackDurationMs: Long,
    onSeekTo: (Long) -> Unit,
    activeTrackColor: Color = MaterialTheme.colorScheme.primary,
    inactiveTrackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f),
    thumbFillColor: Color = MaterialTheme.colorScheme.onBackground,
    thumbBorderColor: Color = activeTrackColor,
    timeColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    val progress by progressFlow.collectAsStateWithLifecycle()
    val effectiveDurationMs = progress.durationMs.takeIf { it > 0L } ?: fallbackDurationMs
    val totalMs = effectiveDurationMs.coerceAtLeast(1L)
    var isDragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val playbackFraction = (progress.positionMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
    val sliderValue = if (isDragging) dragValue else playbackFraction

    val interactionSource = remember { MutableInteractionSource() }
    val isThumbDragged by interactionSource.collectIsDraggedAsState()
    val thumbSize by animateDpAsState(
        targetValue = if (isDragging || isThumbDragged) 17.dp else 12.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "seekbar_thumb_size"
    )

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Slider(
            value = sliderValue,
            onValueChange = {
                isDragging = true
                dragValue = it
            },
            onValueChangeFinished = {
                onSeekTo((dragValue * totalMs).toLong())
                isDragging = false
            },
            interactionSource = interactionSource,
            colors = SliderDefaults.colors(
                thumbColor = thumbFillColor,
                activeTrackColor = activeTrackColor,
                inactiveTrackColor = inactiveTrackColor
            ),
            thumb = {
                Box(
                    modifier = Modifier.size(22.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(thumbSize)
                            .shadow(
                                elevation = if (isDragging) 5.dp else 2.dp,
                                shape = CircleShape,
                                ambientColor = activeTrackColor,
                                spotColor = activeTrackColor
                            )
                            .background(color = thumbFillColor, shape = CircleShape)
                            .border(
                                width = 2.dp,
                                color = thumbBorderColor,
                                shape = CircleShape
                            )
                    )
                }
            },
            track = { sliderState ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(22.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.5.dp)
                            .clip(CircleShape)
                    ) {
                        val range = (sliderState.valueRange.endInclusive - sliderState.valueRange.start)
                            .coerceAtLeast(0.0001f)
                        val fraction = ((sliderState.value - sliderState.valueRange.start) / range)
                            .coerceIn(0f, 1f)
                        val corner = CornerRadius(size.height / 2f, size.height / 2f)
                        drawRoundRect(
                            color = inactiveTrackColor,
                            cornerRadius = corner
                        )
                        if (fraction > 0f) {
                            drawRoundRect(
                                color = activeTrackColor,
                                size = Size(width = size.width * fraction, height = size.height),
                                cornerRadius = corner
                            )
                        }
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("player_seek_slider")
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val displayedPosMs = if (isDragging) {
                (dragValue * totalMs).toLong()
            } else {
                progress.positionMs
            }
            val totalText = if (effectiveDurationMs > 0L) {
                DurationFormatter.formatMillis(effectiveDurationMs)
            } else {
                "0:00"
            }
            val timeStyle = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
            Text(
                text = DurationFormatter.formatMillis(displayedPosMs),
                style = timeStyle,
                color = timeColor
            )
            Text(
                text = totalText,
                style = timeStyle,
                color = timeColor
            )
        }
    }
}
