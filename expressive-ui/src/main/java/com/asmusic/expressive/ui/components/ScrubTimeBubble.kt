package com.asmusic.expressive.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.asmusic.expressive.ui.screens.formatTime

/**
 * Shared scrubbing time bubble used by the mini dock and the player page's playback capsule.
 *
 * The shape is a static MaterialShape picked once per long press (callers reroll it before the
 * bubble appears) so it never morphs while the finger drags. The elapsed time is the hero line
 * with the total duration underneath, keeping both lines centred inside the carved silhouette.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ScrubTimeBubble(
    positionMs: Long,
    durationMs: Long,
    shape: Shape,
    modifier: Modifier = Modifier,
    width: Dp = 136.dp,
    height: Dp = 84.dp,
) {
    Surface(
        modifier = modifier.width(width).height(height),
        shape = shape,
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = formatTime(positionMs),
                style = MaterialTheme.typography.titleLargeEmphasized.copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = "总长 ${formatTime(durationMs)}",
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = LocalContentColor.current.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
        }
    }
}
