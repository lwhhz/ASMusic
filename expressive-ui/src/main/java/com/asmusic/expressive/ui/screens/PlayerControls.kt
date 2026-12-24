package com.asmusic.expressive.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.asmusic.expressive.ui.AppController
import com.asmusic.expressive.ui.AppUiState
import com.asmusic.expressive.ui.components.ShapedIconButton
import com.asmusic.expressive.ui.components.playModeIcon
import com.asmusic.expressive.ui.design.LocalReduceMotion
import com.asmusic.expressive.ui.port.LyricsUi
import com.asmusic.expressive.ui.port.TrackUi
import kotlinx.coroutines.withTimeoutOrNull

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PlayerTopBar(
    isLiked: Boolean,
    onToggleLike: () -> Unit,
    onCollapse: () -> Unit,
    dragHandleModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().then(dragHandleModifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onCollapse, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "收起播放页", modifier = Modifier.size(30.dp))
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("正在播放", style = MaterialTheme.typography.labelLarge)
            Text(
                "ASMusic Expressive",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ShapedIconButton(
            icon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            contentDescription = if (isLiked) "取消喜欢" else "喜欢",
            onClick = onToggleLike,
            modifier = Modifier.size(48.dp),
            shape = MaterialShapes.Cookie4Sided.toShape(),
            containerColor =
                if (isLiked) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
            contentColor =
                if (isLiked) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            iconSize = 24.dp,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PlayerStage(
    track: TrackUi,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth().clipToBounds()) {
        val shapeSize = (maxWidth * 0.42f).coerceIn(124.dp, 196.dp)
        val visibleWidth = shapeSize * 2f / 3f
        val hiddenOffset = shapeSize / 3f
        val iconShift = shapeSize / 6f
        val iconSize = (shapeSize * 0.24f).coerceIn(32.dp, 42.dp)
        val lanePadding = visibleWidth + 10.dp
        Box(Modifier.fillMaxWidth().height(shapeSize).clipToBounds()) {
            GiantSkipButton(
                icon = Icons.Rounded.SkipPrevious,
                contentDescription = "上一首",
                onClick = onPrevious,
                shape = MaterialShapes.Cookie4Sided.toShape(),
                modifier =
                    Modifier
                        .align(Alignment.CenterStart)
                        .offset(x = -hiddenOffset)
                        .size(shapeSize),
                iconSize = iconSize,
                iconOffset = iconShift,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
            GiantSkipButton(
                icon = Icons.Rounded.SkipNext,
                contentDescription = "下一首",
                onClick = onNext,
                shape = MaterialShapes.Cookie6Sided.toShape(),
                modifier =
                    Modifier
                        .align(Alignment.CenterEnd)
                        .offset(x = hiddenOffset)
                        .size(shapeSize),
                iconSize = iconSize,
                iconOffset = -iconShift,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = lanePadding, vertical = 8.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.headlineSmallEmphasized.copy(letterSpacing = (-0.3).sp),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val supporting =
                    listOf(track.artist, track.album)
                        .filter { it.isNotBlank() }
                        .distinct()
                        .joinToString(" · ")
                if (supporting.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = supporting,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun GiantSkipButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
    iconSize: Dp = 38.dp,
    iconOffset: Dp = 0.dp,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.semantics(mergeDescendants = true) { role = Role.Button },
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(iconSize).offset(x = iconOffset),
            )
        }
    }
}

@Composable
internal fun PlaybackCapsule(
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    onTogglePlay: () -> Unit,
    onSeekFraction: (Float) -> Unit,
    modifier: Modifier = Modifier,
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
    var scrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }
    val shownFraction = (if (scrubbing) scrubFraction else liveFraction).coerceIn(0f, 1f)
    val latestFraction by rememberUpdatedState(liveFraction)
    val latestDuration by rememberUpdatedState(duration)
    val latestOnToggle by rememberUpdatedState(onTogglePlay)
    val latestOnSeek by rememberUpdatedState(onSeekFraction)
    var capsuleWidthPx by remember { mutableIntStateOf(1) }
    val capsuleHeight = 72.dp
    val bubbleHeight = 34.dp
    val bubbleGap = 8.dp
    val shape = RoundedCornerShape(28.dp)
    val baseColor = MaterialTheme.colorScheme.primary
    val playedColor = lerp(baseColor, MaterialTheme.colorScheme.onPrimary, 0.26f)
    val contentColor = MaterialTheme.colorScheme.onPrimary
    val scale by
        animateFloatAsState(
            targetValue = if (scrubbing && !reduceMotion) 1.04f else 1f,
            animationSpec =
                if (reduceMotion) {
                    tween(0)
                } else {
                    spring(dampingRatio = 0.66f, stiffness = 520f)
                },
            label = "playback-capsule-scale",
        )
    val gestureModifier =
        Modifier
            .onSizeChanged { capsuleWidthPx = it.width.coerceAtLeast(1) }
            .pointerInput(enabledScrub) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startPosition = down.position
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
                }
            }
    val semanticsModifier =
        Modifier.semantics(mergeDescendants = true) {
            role = Role.Button
            contentDescription = if (isPlaying) "暂停" else "播放"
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
    val bubbleWidth = 124.dp
    BoxWithConstraints(
        modifier = modifier.fillMaxWidth().height(bubbleHeight + bubbleGap + capsuleHeight),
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
            modifier = Modifier.align(Alignment.TopStart).offset { IntOffset(bubbleOffsetPx, 0) },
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
            BoxWithConstraints(Modifier.fillMaxSize()) {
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
                        modifier = Modifier.size(34.dp),
                    )
                }
                if (scrubbing) {
                    Box(
                        modifier =
                            Modifier
                                .align(Alignment.CenterStart)
                                .offset(x = (maxWidth - 4.dp) * shownFraction)
                                .width(4.dp)
                                .height(capsuleHeight * 0.42f)
                                .clip(RoundedCornerShape(2.dp))
                                .background(contentColor),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PlayerBottomDock(
    controller: AppController,
    state: AppUiState,
    track: TrackUi,
    lyricsLoad: LoadState<LyricsUi>,
    onOpenComments: () -> Unit,
    onOpenLyrics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val player = state.player
    val lyricsValue = (lyricsLoad as? LoadState.Success)?.value
    val hasLyrics = lyricsValue?.lines?.isNotEmpty() == true
    val lyricsMessage = lyricsValue?.message
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val toolbarContainer =
        if (dark) {
            lerp(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.primaryContainer, 0.35f)
        } else {
            lerp(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.primary, 0.2f)
        }
    val toolbarContent = MaterialTheme.colorScheme.onSecondaryContainer
    val sideContainer = MaterialTheme.colorScheme.primaryContainer
    val sideContent = MaterialTheme.colorScheme.onPrimaryContainer
    Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ShapedIconButton(
                icon = playModeIcon(player.playMode),
                contentDescription = "播放模式：${player.playMode.label}",
                onClick = controller::cyclePlayMode,
                modifier = Modifier.size(56.dp),
                shape = MaterialShapes.Cookie7Sided.toShape(),
                containerColor = sideContainer,
                contentColor = sideContent,
                iconSize = 24.dp,
            )
            Surface(
                modifier = Modifier.weight(1f).height(56.dp),
                shape = RoundedCornerShape(percent = 50),
                color = toolbarContainer,
                contentColor = toolbarContent,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onOpenComments, modifier = Modifier.weight(1f).fillMaxHeight()) {
                        Icon(
                            Icons.Rounded.ChatBubbleOutline,
                            contentDescription = "查看评论",
                            tint = toolbarContent,
                        )
                    }
                    IconButton(onClick = onOpenLyrics, modifier = Modifier.weight(1f).fillMaxHeight()) {
                        Icon(
                            Icons.Rounded.Subtitles,
                            contentDescription = if (hasLyrics) "查看完整歌词" else lyricsMessage ?: "歌词",
                            tint = if (hasLyrics) toolbarContent else toolbarContent.copy(alpha = 0.58f),
                        )
                    }
                    IconButton(
                        onClick = {
                            controller.ports.library.download(listOf(track))
                            controller.showMessage("已把《${track.title}》加入下载队列")
                        },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    ) {
                        Icon(
                            imageVector =
                                if (player.downloadedKeys.contains(track.key) || track.downloaded) {
                                    Icons.Rounded.DownloadDone
                                } else {
                                    Icons.Rounded.Download
                                },
                            contentDescription = "下载歌曲",
                            tint = toolbarContent,
                        )
                    }
                    IconButton(
                        onClick = {
                            val line = currentLyricLine(lyricsLoad, playerPositionForShare(state))
                            controller.ports.lyrics.sharePoster(track, line?.text, line?.translation)
                            controller.showMessage("正在准备歌词分享图")
                        },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    ) {
                        Icon(
                            Icons.Rounded.Share,
                            contentDescription = "分享歌词海报",
                            tint = toolbarContent,
                        )
                    }
                }
            }
            ShapedIconButton(
                icon = Icons.Rounded.QueueMusic,
                contentDescription = "播放队列",
                onClick = { controller.setQueueExpanded(true) },
                modifier = Modifier.size(56.dp),
                shape = MaterialShapes.Cookie9Sided.toShape(),
                containerColor = sideContainer,
                contentColor = sideContent,
                iconSize = 24.dp,
            )
        }
        if (!hasLyrics && !lyricsMessage.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = lyricsMessage,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
        }
    }
}

private fun playerPositionForShare(state: AppUiState): Long = state.progress.positionMs.coerceAtLeast(0L)
