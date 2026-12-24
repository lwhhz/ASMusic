package com.asmusic.expressive.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.asmusic.expressive.ui.design.LocalReduceMotion
import com.asmusic.expressive.ui.screens.formatTime
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Capsule-shaped progress control shared by the player page and the mini player dock.
 *
 * Visual: a pill whose unplayed track matches its container and whose played segment is a
 * slightly brighter shade. Tap toggles playback; long press scales the pill up, hides the
 * center icon, exposes a scrub handle and shows a time bubble above it while dragging.
 *
 * [reserveBubbleSpace] keeps the bubble inside the layout height on the player page. The mini
 * bar turns it off so the bubble can float above the dock without changing dock height.
 */
@Composable
fun SeekCapsule(
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    onTogglePlay: () -> Unit,
    onSeekFraction: (Float) -> Unit,
    modifier: Modifier = Modifier,
    capsuleHeight: Dp = 72.dp,
    shape: Shape = RoundedCornerShape(28.dp),
    baseColor: Color = MaterialTheme.colorScheme.primary,
    playedColor: Color = lerp(baseColor, MaterialTheme.colorScheme.onPrimary, 0.26f),
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    showIcon: Boolean = true,
    iconSize: Dp = 34.dp,
    scrubScale: Float = 1.04f,
    handleHeightFraction: Float = 0.42f,
    bubbleWidth: Dp = 124.dp,
    bubbleHeight: Dp = 34.dp,
    bubbleGap: Dp = 8.dp,
    reserveBubbleSpace: Boolean = true,
    semanticsDescription: String? = null,
) {
    val reduceMotion = LocalReduceMotion.current
    val duration = durationMs.coerceAtLeast(0L)
    val enabledScrub = duration > 0L
    val liveFraction =
        if (enabledScrub) {
            positionMs.coerceIn(0L, duration).toFloat() / duration
        } else {
            0f
        }
    var pressed by remember { mutableStateOf(false) }
    var scrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }
    val shownFraction = (if (scrubbing) scrubFraction else liveFraction).coerceIn(0f, 1f)
    val latestFraction by rememberUpdatedState(liveFraction)
    val latestDuration by rememberUpdatedState(duration)
    val latestOnToggle by rememberUpdatedState(onTogglePlay)
    val latestOnSeek by rememberUpdatedState(onSeekFraction)
    var capsuleWidthPx by remember { mutableIntStateOf(1) }
    val scale by
        animateFloatAsState(
            targetValue =
                when {
                    scrubbing && !reduceMotion -> scrubScale
                    pressed && !reduceMotion -> 0.96f
                    else -> 1f
                },
            animationSpec =
                if (reduceMotion) {
                    snap()
                } else {
                    // Expressive fast spatial spring for the press response.
                    spring(dampingRatio = 0.6f, stiffness = 800f)
                },
            label = "seek-capsule-scale",
        )
    val gestureModifier =
        Modifier
            .onSizeChanged { capsuleWidthPx = it.width.coerceAtLeast(1) }
            .pointerInput(enabledScrub) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startPosition = down.position
                    pressed = true
                    try {
                        var releasedBeforeLongPress = false
                        var abandoned = false
                        val timedOut =
                            withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                    if (change == null) {
                                        abandoned = true
                                        break
                                    }
                                    if (!change.pressed) {
                                        // Consume the tap so an enclosing clickable dock does not also fire.
                                        change.consume()
                                        releasedBeforeLongPress = true
                                        break
                                    }
                                    if ((change.position - startPosition).getDistance() > viewConfiguration.touchSlop) {
                                        abandoned = true
                                        break
                                    }
                                }
                                true
                            } == null
                        if (timedOut && !releasedBeforeLongPress && !abandoned) {
                            if (latestDuration > 0L) {
                                scrubbing = true
                                scrubFraction = latestFraction
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    change.consume()
                                    if (!change.pressed) break
                                    scrubFraction = (change.position.x / capsuleWidthPx).coerceIn(0f, 1f)
                                }
                                latestOnSeek(scrubFraction)
                                scrubbing = false
                            }
                        } else if (releasedBeforeLongPress && !abandoned) {
                            latestOnToggle()
                        }
                    } finally {
                        pressed = false
                        scrubbing = false
                    }
                }
            }
    val semanticsModifier =
        Modifier.semantics(mergeDescendants = true) {
            role = Role.Button
            contentDescription = semanticsDescription ?: if (isPlaying) "暂停" else "播放"
            onClick(label = if (isPlaying) "暂停" else "播放") {
                onTogglePlay()
                true
            }
            progressBarRangeInfo = ProgressBarRangeInfo(shownFraction, 0f..1f)
            customActions =
                listOf(
                    CustomAccessibilityAction("快进百分之十") {
                        if (enabledScrub) {
                            onSeekFraction((shownFraction + 0.1f).coerceIn(0f, 1f))
                            true
                        } else {
                            false
                        }
                    },
                    CustomAccessibilityAction("快退百分之十") {
                        if (enabledScrub) {
                            onSeekFraction((shownFraction - 0.1f).coerceIn(0f, 1f))
                            true
                        } else {
                            false
                        }
                    },
                )
        }
    val density = LocalDensity.current
    val rootHeight = if (reserveBubbleSpace) bubbleHeight + bubbleGap + capsuleHeight else capsuleHeight
    val bubbleOverflowY = if (reserveBubbleSpace) 0.dp else -(bubbleHeight + bubbleGap)
    val bubbleOverflowPx = with(density) { bubbleOverflowY.roundToPx() }
    BoxWithConstraints(
        modifier = modifier.fillMaxWidth().height(rootHeight),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val contentWidth = maxWidth
        val bubbleX =
            (contentWidth * shownFraction - bubbleWidth / 2f).coerceIn(
                0.dp,
                (contentWidth - bubbleWidth).coerceAtLeast(0.dp),
            )
        val bubbleOffsetPx = with(density) { bubbleX.roundToPx() }
        AnimatedVisibility(
            visible = scrubbing,
            modifier = Modifier.align(Alignment.TopStart).offset { IntOffset(bubbleOffsetPx, bubbleOverflowPx) },
            enter =
                fadeIn(tween(if (reduceMotion) 0 else 110)) +
                    scaleIn(tween(if (reduceMotion) 0 else 140), initialScale = 0.88f),
            exit =
                fadeOut(tween(if (reduceMotion) 0 else 90)) +
                    scaleOut(tween(if (reduceMotion) 0 else 110), targetScale = 0.9f),
        ) {
            Surface(
                modifier = Modifier.width(bubbleWidth).height(bubbleHeight),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val shownPosition = (duration * shownFraction).toLong()
                    Text(
                        text = "${formatTime(shownPosition)} / ${formatTime(duration)}",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                    )
                }
            }
        }
        Box(
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(capsuleHeight)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }.clip(shape)
                    .background(baseColor)
                    .then(gestureModifier)
                    .then(semanticsModifier),
        ) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(shownFraction).background(playedColor))
            // Material pressed state layer (content colour at 10%), clipped to the capsule shape.
            if (pressed && !scrubbing) {
                Box(Modifier.fillMaxSize().background(contentColor.copy(alpha = 0.10f)))
            }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                if (showIcon) {
                    AnimatedVisibility(
                        visible = !scrubbing,
                        modifier = Modifier.align(Alignment.Center),
                        enter = fadeIn(tween(if (reduceMotion) 0 else 130)),
                        exit = fadeOut(tween(if (reduceMotion) 0 else 90)),
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(iconSize),
                        )
                    }
                }
                if (scrubbing) {
                    Box(
                        modifier =
                            Modifier
                                .align(Alignment.CenterStart)
                                .offset(x = (maxWidth - 4.dp) * shownFraction)
                                .width(4.dp)
                                .height(capsuleHeight * handleHeightFraction)
                                .clip(RoundedCornerShape(2.dp))
                                .background(contentColor),
                    )
                }
            }
        }
    }
}
