package com.asmusic.expressive.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import com.asmusic.expressive.ui.design.MusicPulseState
import kotlin.math.pow

private const val RIPPLE_RING_COUNT = 3
private const val RIPPLE_LIFE_SECONDS = 1.5f

/**
 * Theme-colored ripples that follow the cover's own silhouette and expand outward on each beat.
 * The canvas shares the cover's bounds so the path is derived from the exact same [Shape].
 */
@Composable
internal fun CoverRipple(
    shape: Shape,
    pulse: MusicPulseState?,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val primary = scheme.primary
    val tertiary = scheme.tertiary
    Canvas(modifier = modifier) {
        if (pulse == null || !pulse.active) return@Canvas
        val clock = pulse.beatClock
        if (clock <= 0f) return@Canvas
        val outline = shape.createOutline(size, layoutDirection, this)
        val path = Path().apply { addOutline(outline) }
        val center = Offset(size.width / 2f, size.height / 2f)
        val stroke = 2.6.dp.toPx()
        for (index in 0 until RIPPLE_RING_COUNT) {
            val phase =
                ((clock / RIPPLE_LIFE_SECONDS) + index / RIPPLE_RING_COUNT.toFloat()) % 1f
            val eased = 1f - (1f - phase) * (1f - phase)
            val scale = 1.015f + (1.56f - 1.015f) * eased
            val alpha = ((1f - phase).pow(1.35f) * 0.58f).coerceIn(0f, 1f)
            if (alpha <= 0.01f) continue
            val color =
                if (index % 2 == 0) {
                    primary.copy(alpha = alpha)
                } else {
                    tertiary.copy(alpha = alpha * 0.86f)
                }
            withTransform({ scale(scaleX = scale, scaleY = scale, pivot = center) }) {
                drawPath(
                    path = path,
                    color = color,
                    style =
                        Stroke(
                            width = stroke / scale,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                )
            }
        }
    }
}
