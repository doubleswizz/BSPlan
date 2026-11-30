package com.bsplan.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import com.bsplan.app.speech.VoiceInputState
import kotlin.math.abs
import kotlin.math.round

/**
 * Canvas-based waveform visualization for voice input, optimized for E-Ink displays.
 *
 * Avoids 60 FPS continuous transitions (`rememberInfiniteTransition`) which cause severe
 * ghosting and CPU/battery drain on E-Ink panels; draws crisp, opaque quantized bars that
 * update only when RMS speech levels or voice input state actually change.
 */
@Composable
fun WaveformCanvas(
    rmsLevel: Float,
    state: VoiceInputState,
    modifier: Modifier = Modifier,
    barCount: Int = 24,
    barColor: Color = Color.Black
) {
    // Store recent RMS values for discrete E-Ink bar display
    val bars = remember(barCount) { mutableStateListOf<Float>().apply { repeat(barCount) { add(0f) } } }

    // Quantize RMS to 5 discrete levels (0.0, 0.25, 0.5, 0.75, 1.0) so E-Ink only redraws on meaningful volume changes
    val quantizedRms = remember(rmsLevel) { (round(rmsLevel.coerceIn(0f, 1f) * 4f) / 4f) }

    LaunchedEffect(quantizedRms, state) {
        when (state) {
            is VoiceInputState.Speaking,
            is VoiceInputState.SilenceDetected -> {
                if (bars.isNotEmpty()) {
                    bars.removeAt(0)
                    bars.add(quantizedRms)
                }
            }
            is VoiceInputState.Listening -> {
                if (bars.isNotEmpty()) {
                    bars.removeAt(0)
                    bars.add((quantizedRms * 0.4f).coerceAtMost(0.4f))
                }
            }
            else -> {
                for (i in bars.indices) {
                    if (bars[i] != 0f) bars[i] = 0f
                }
            }
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(80.dp)
    ) {
        val canvasWidth = size.width
        val canvasHeight = size.height
        val centerY = canvasHeight / 2f
        val barWidth = canvasWidth / barCount
        val barSpacing = barWidth * 0.3f
        val actualBarWidth = barWidth - barSpacing

        when (state) {
            is VoiceInputState.Idle -> {
                drawLine(
                    color = Color(0xFF999999),
                    start = Offset(0f, centerY),
                    end = Offset(canvasWidth, centerY),
                    strokeWidth = 2f,
                    cap = StrokeCap.Round
                )
            }

            is VoiceInputState.Listening -> {
                bars.forEachIndexed { index, level ->
                    val barHeight = 6f + level * (canvasHeight * 0.45f)
                    val x = index * barWidth + barWidth / 2f
                    drawLine(
                        color = Color(0xFF555555),
                        start = Offset(x, centerY - barHeight / 2f),
                        end = Offset(x, centerY + barHeight / 2f),
                        strokeWidth = actualBarWidth.coerceAtMost(4f),
                        cap = StrokeCap.Round
                    )
                }
            }

            is VoiceInputState.Speaking,
            is VoiceInputState.SilenceDetected -> {
                val minHeight = 6f
                val maxHeight = canvasHeight * 0.8f
                bars.forEachIndexed { index, level ->
                    val barHeight = minHeight + level.coerceIn(0f, 1f) * (maxHeight - minHeight)
                    val x = index * barWidth + barWidth / 2f
                    drawLine(
                        color = barColor,
                        start = Offset(x, centerY - barHeight / 2f),
                        end = Offset(x, centerY + barHeight / 2f),
                        strokeWidth = actualBarWidth.coerceAtMost(6f),
                        cap = StrokeCap.Round
                    )
                }
            }

            is VoiceInputState.Processing,
            is VoiceInputState.AutoComplete -> {
                // Static crisp center-peaked bars (no 60fps animation on E-Ink)
                bars.forEachIndexed { index, _ ->
                    val distFromCenter = abs(index - barCount / 2f) / (barCount / 2f)
                    val barHeight = 10f + (1f - distFromCenter) * 26f
                    val x = index * barWidth + barWidth / 2f
                    drawLine(
                        color = Color(0xFF333333),
                        start = Offset(x, centerY - barHeight / 2f),
                        end = Offset(x, centerY + barHeight / 2f),
                        strokeWidth = actualBarWidth.coerceAtMost(5f),
                        cap = StrokeCap.Round
                    )
                }
            }

            is VoiceInputState.Paused -> {
                bars.forEachIndexed { index, _ ->
                    val distFromCenter = abs(index - barCount / 2f) / (barCount / 2f)
                    val barHeight = 6f + (1f - distFromCenter) * 18f
                    val x = index * barWidth + barWidth / 2f
                    drawLine(
                        color = Color(0xFF777777),
                        start = Offset(x, centerY - barHeight / 2f),
                        end = Offset(x, centerY + barHeight / 2f),
                        strokeWidth = actualBarWidth.coerceAtMost(4f),
                        cap = StrokeCap.Round
                    )
                }
            }

            is VoiceInputState.Error -> {
                drawLine(
                    color = Color.DarkGray,
                    start = Offset(canvasWidth * 0.3f, centerY),
                    end = Offset(canvasWidth * 0.7f, centerY),
                    strokeWidth = 3f,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

/**
 * Compact E-Ink friendly waveform indicator for smaller spaces (no 60 FPS continuous animation).
 */
@Composable
fun WaveformIndicator(
    rmsLevel: Float,
    isActive: Boolean,
    modifier: Modifier = Modifier,
    barColor: Color = Color.Black
) {
    val quantizedRms = remember(rmsLevel) { (round(rmsLevel.coerceIn(0f, 1f) * 4f) / 4f) }

    Canvas(modifier = modifier.height(24.dp)) {
        val centerY = size.height / 2f
        val barCount = 5
        val barWidth = size.width / barCount
        val spacing = barWidth * 0.2f
        val profile = floatArrayOf(0.55f, 0.85f, 1.0f, 0.85f, 0.55f)

        repeat(barCount) { index ->
            val height = if (isActive) {
                val level = (quantizedRms * profile[index]).coerceIn(0.2f, 1f)
                size.height * 0.25f + level * size.height * 0.6f
            } else {
                size.height * 0.3f
            }

            val x = index * barWidth + barWidth / 2f
            drawLine(
                color = if (isActive) barColor else Color(0xFF888888),
                start = Offset(x, centerY - height / 2f),
                end = Offset(x, centerY + height / 2f),
                strokeWidth = (barWidth - spacing).coerceAtMost(4f),
                cap = StrokeCap.Round
            )
        }
    }
}
