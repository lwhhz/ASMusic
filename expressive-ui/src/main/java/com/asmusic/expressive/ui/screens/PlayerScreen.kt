package com.asmusic.expressive.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.asmusic.expressive.ui.AppController
import com.asmusic.expressive.ui.AppRoute
import com.asmusic.expressive.ui.AppUiState
import com.asmusic.expressive.ui.components.AmllImmersiveLyrics
import com.asmusic.expressive.ui.components.CommentsSheet
import com.asmusic.expressive.ui.components.CoverArt
import com.asmusic.expressive.ui.components.EmptyBlock
import com.asmusic.expressive.ui.components.ErrorBlock
import com.asmusic.expressive.ui.components.ExpressivePlayButton
import com.asmusic.expressive.ui.components.LoadingBlock
import com.asmusic.expressive.ui.components.ShapedIconButton
import com.asmusic.expressive.ui.components.TrackRow
import com.asmusic.expressive.ui.components.playModeIcon
import com.asmusic.expressive.ui.design.AppSpacing
import com.asmusic.expressive.ui.design.ExpressiveShapes
import com.asmusic.expressive.ui.design.LocalReduceMotion
import com.asmusic.expressive.ui.design.LyricsIndex
import com.asmusic.expressive.ui.design.MotionPolicy
import com.asmusic.expressive.ui.design.coverDerivedColorScheme
import com.asmusic.expressive.ui.design.toExpressiveShape
import com.asmusic.expressive.ui.port.ArtworkPort
import com.asmusic.expressive.ui.port.CoverColorModeUi
import com.asmusic.expressive.ui.port.LyricLineUi
import com.asmusic.expressive.ui.port.LyricsUi
import com.asmusic.expressive.ui.port.TrackUi
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@Composable
fun PlayerScreen(
    controller: AppController,
    state: AppUiState,
    dockSidePanel: Boolean = false,
) {
    val track = state.player.current
    if (track == null) {
        LaunchedEffect(Unit) { controller.closePlayer() }
        return
    }
    val baseScheme = MaterialTheme.colorScheme
    val palette = rememberPalette(track.coverUrl, controller.ports.artwork)
    val playerCoverScheme =
        remember(baseScheme, palette, state.preferences.coverColorMode) {
            if (state.preferences.coverColorMode == CoverColorModeUi.PlayerOnly && palette.isNotEmpty()) {
                coverDerivedColorScheme(baseScheme, palette.map { it.toArgb() })
            } else {
                null
            }
        }
    if (playerCoverScheme != null) {
        MaterialTheme(
            colorScheme = playerCoverScheme,
            shapes = MaterialTheme.shapes,
            typography = MaterialTheme.typography,
        ) {
            PlayerScreenContent(controller, state, dockSidePanel)
        }
    } else {
        PlayerScreenContent(controller, state, dockSidePanel)
    }
}

@Composable
private fun PlayerScreenContent(
    controller: AppController,
    state: AppUiState,
    dockSidePanel: Boolean,
) {
    val player = state.player
    val track = player.current
    if (track == null) {
        LaunchedEffect(Unit) { controller.closePlayer() }
        return
    }
    val prefs = state.preferences
    val lyricsLoad = rememberLoad("player-lyrics", track.key) { controller.ports.lyrics.lyrics(track) }
    var lyricsFull by remember(track.key) { mutableStateOf(false) }
    var amllFull by remember(track.key) { mutableStateOf(false) }
    val reduceMotion = LocalReduceMotion.current
    // Swipe down from the top bar to collapse the player, matching the bottom-dock swipe-up open.
    val dismissScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 88.dp.toPx() }
    val maxDismissPx = dismissThresholdPx * 2.4f
    val dismissOffset = remember { Animatable(0f) }
    var dismissDrag by remember { mutableFloatStateOf(0f) }
    val dismissDragModifier =
        Modifier.pointerInput(dismissThresholdPx, reduceMotion) {
            detectVerticalDragGestures(
                onVerticalDrag = { change, dragAmount ->
                    val next = (dismissDrag + dragAmount).coerceIn(0f, maxDismissPx)
                    if (next > 0f) {
                        change.consume()
                        dismissDrag = next
                    }
                },
                onDragEnd = {
                    if (dismissDrag > dismissThresholdPx) {
                        dismissDrag = 0f
                        controller.closePlayer()
                    } else {
                        dismissScope.launch {
                            dismissOffset.snapTo(dismissDrag)
                            dismissDrag = 0f
                            if (reduceMotion) {
                                dismissOffset.snapTo(0f)
                            } else {
                                dismissOffset.animateTo(0f, spring(dampingRatio = 0.86f, stiffness = 560f))
                            }
                        }
                    }
                },
                onDragCancel = {
                    dismissScope.launch {
                        dismissOffset.snapTo(dismissDrag)
                        dismissDrag = 0f
                        if (reduceMotion) {
                            dismissOffset.snapTo(0f)
                        } else {
                            dismissOffset.animateTo(0f, spring(dampingRatio = 0.86f, stiffness = 560f))
                        }
                    }
                },
            )
        }

    BackHandler {
        when {
            state.queueExpanded -> controller.setQueueExpanded(false)
            amllFull -> amllFull = false
            lyricsFull -> lyricsFull = false
            else -> controller.closePlayer()
        }
    }

    if (amllFull) {
        val amllDuration = state.progress.durationMs.takeIf { it > 0L } ?: track.durationMs
        val amllPosition = state.progress.positionMs.coerceIn(0L, amllDuration.coerceAtLeast(0L))
        val lines = (lyricsLoad as? LoadState.Success)?.value?.lines.orEmpty()
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AmllImmersiveLyrics(
                trackKey = track.key,
                coverUrl = track.coverUrl,
                lines = lines,
                positionMs = amllPosition,
                playing = player.isPlaying,
                fontSizeSp = (prefs.lyricFont * 1.45f).coerceIn(24f, 56f),
                maskProfanity = false,
                resumeDelaySec = 1.5f,
                reduceMotion = reduceMotion,
                onSeek = { controller.ports.player.seekTo(it) },
                modifier = Modifier.fillMaxSize(),
            )
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.4f))
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { amllFull = false }) {
                    Icon(
                        Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "退出沉浸歌词",
                        tint = Color.White,
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text("沉浸歌词", style = MaterialTheme.typography.titleMedium, color = Color.White)
                    Text(
                        track.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { controller.setQueueExpanded(true) }) {
                    Icon(
                        Icons.Rounded.QueueMusic,
                        contentDescription = "播放队列",
                        tint = Color.White,
                    )
                }
            }
            if (state.queueExpanded) {
                QueueBottomSheet(controller = controller, state = state)
            }
        }
        return
    }

    // Docked side panels swap to the queue as a secondary view instead of covering the app with a sheet.
    if (dockSidePanel && state.queueExpanded) {
        QueuePanel(
            controller = controller,
            state = state,
            onBack = { controller.setQueueExpanded(false) },
        )
        return
    }

    if (lyricsFull) {
        Box(Modifier.fillMaxSize()) {
            FullLyricsView(
                track = track,
                lyricsLoad = lyricsLoad,
                state = state,
                controller = controller,
                onClose = { lyricsFull = false },
                onOpenImmersive = { amllFull = true },
            )
            if (state.queueExpanded) {
                QueueBottomSheet(controller = controller, state = state)
            }
        }
        return
    }

    val palette = rememberPalette(track.coverUrl, controller.ports.artwork)
    val duration = state.progress.durationMs.takeIf { it > 0L } ?: track.durationMs
    val position = state.progress.positionMs.coerceIn(0L, duration.coerceAtLeast(0L))
    val fraction = if (duration > 0L) position.toFloat() / duration else 0f
    val highlight = palette.getOrNull(0) ?: MaterialTheme.colorScheme.primaryContainer
    var commentsOpen by remember(track.key) { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val pull = dismissDrag + dismissOffset.value
                translationY = pull
                alpha = 1f - (pull / (dismissThresholdPx * 6f)).coerceIn(0f, 0.16f)
            }.background(MaterialTheme.colorScheme.surface),
    ) {
        // Cover tint is scoped to the player only; other surfaces stay on the theme scheme.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(highlight.copy(alpha = 0.32f), Color.Transparent),
                    ),
                ),
        )
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            val wide = maxWidth >= 720.dp
            if (wide) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BoxWithConstraints(Modifier.weight(1.05f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        val artSize = minOf(maxWidth * 0.82f, maxHeight * 0.62f)
                        PlayerArtwork(track = track, isPlaying = player.isPlaying, size = artSize)
                    }
                    Column(
                        modifier =
                            Modifier
                                .weight(1.15f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        PlayerTopBar(
                            controller = controller,
                            onCollapse = controller::closePlayer,
                            dragHandleModifier = dismissDragModifier,
                        )
                        Spacer(Modifier.height(18.dp))
                        PlayerInfoAndControls(
                            controller = controller,
                            state = state,
                            lyricsLoad = lyricsLoad,
                            position = position,
                            duration = duration,
                            fraction = fraction,
                            onOpenLyrics = { lyricsFull = true },
                            onOpenComments = { commentsOpen = true },
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    PlayerTopBar(
                        controller = controller,
                        onCollapse = controller::closePlayer,
                        dragHandleModifier = dismissDragModifier,
                    )
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        val artSize = minOf(maxWidth - 16.dp, maxHeight * 0.88f, 380.dp)
                        PlayerArtwork(track = track, isPlaying = player.isPlaying, size = artSize)
                    }
                    PlayerInfoAndControls(
                        controller = controller,
                        state = state,
                        lyricsLoad = lyricsLoad,
                        position = position,
                        duration = duration,
                        fraction = fraction,
                        onOpenLyrics = { lyricsFull = true },
                        onOpenComments = { commentsOpen = true },
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
        if (state.queueExpanded) {
            QueueBottomSheet(controller = controller, state = state)
        }
        if (commentsOpen) {
            CommentsSheet(
                track = track,
                comments = controller.ports.comments,
                onDismiss = { commentsOpen = false },
                onLogin = {
                    commentsOpen = false
                    controller.push(AppRoute.Accounts)
                },
                onMessage = controller::showMessage,
            )
        }
    }
}

@Composable
private fun PlayerTopBar(
    controller: AppController,
    onCollapse: () -> Unit,
    dragHandleModifier: Modifier = Modifier,
) {
    Row(
        modifier = Modifier.fillMaxWidth().then(dragHandleModifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onCollapse) {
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
        IconButton(onClick = { controller.setQueueExpanded(true) }) {
            Icon(Icons.Rounded.QueueMusic, contentDescription = "打开播放队列")
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayerArtwork(
    track: TrackUi,
    isPlaying: Boolean,
    size: Dp,
) {
    val reduceMotion = LocalReduceMotion.current
    val breathScale =
        if (MotionPolicy.useBreathingArtwork(isPlaying, reduceMotion)) {
            val transition = rememberInfiniteTransition(label = "artwork-breath")
            val value by
                transition.animateFloat(
                    initialValue = 1f,
                    targetValue = 1.018f,
                    animationSpec =
                        infiniteRepeatable(
                            animation = tween(durationMillis = 3_400, easing = FastOutSlowInEasing),
                            repeatMode = RepeatMode.Reverse,
                        ),
                    label = "artwork-scale",
                )
            value
        } else {
            1f
        }
    val haloRotation =
        if (isPlaying && !reduceMotion) {
            val transition = rememberInfiniteTransition(label = "artwork-halo")
            val value by
                transition.animateFloat(
                    initialValue = 0f,
                    targetValue = 360f,
                    animationSpec =
                        infiniteRepeatable(
                            animation = tween(durationMillis = 16_000, easing = LinearEasing),
                            repeatMode = RepeatMode.Restart,
                        ),
                    label = "halo-rotation",
                )
            value
        } else {
            16f
        }
    val coverShape = ExpressiveShapes.trackCover(track.key).toExpressiveShape()
    val haloShape = ExpressiveShapes.halo(track.key).toExpressiveShape()
    Box(contentAlignment = Alignment.Center) {
        Box(
            modifier =
                Modifier
                    .size(size * 1.08f)
                    .graphicsLayer {
                        // Keep the halo concentric with the cover: rotating around its own
                        // center keeps the ring stable instead of wobbling off to one side.
                        rotationZ = haloRotation
                        scaleX = breathScale
                        scaleY = breathScale
                    }.clip(haloShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)),
        )
        CoverArt(
            url = track.coverUrl,
            contentDescription = "${track.title} 封面",
            modifier = Modifier.size(size).scale(breathScale),
            shape = coverShape,
            edgeDp = 1024,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayerInfoAndControls(
    controller: AppController,
    state: AppUiState,
    lyricsLoad: LoadState<LyricsUi>,
    position: Long,
    duration: Long,
    fraction: Float,
    onOpenLyrics: () -> Unit,
    onOpenComments: () -> Unit,
) {
    val player = state.player
    val track = player.current ?: return
    val lyricsMessage = (lyricsLoad as? LoadState.Success)?.value?.message
    val hasLyrics = ((lyricsLoad as? LoadState.Success)?.value?.lines?.isNotEmpty() == true)
    val reduceMotion = LocalReduceMotion.current
    val breathActive = player.isPlaying && !reduceMotion
    val breath =
        if (breathActive) {
            val transition = rememberInfiniteTransition(label = "controls-breath")
            transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec =
                    infiniteRepeatable(
                        animation = tween(durationMillis = 1_800, easing = FastOutSlowInEasing),
                        repeatMode = RepeatMode.Reverse,
                    ),
                label = "controls-breath-value",
            )
        } else {
            null
        }

    fun breathLayer(
        phase: Float,
        amplitude: Float,
    ): Modifier =
        Modifier.graphicsLayer {
            val state = breath ?: return@graphicsLayer
            val wave = sin((state.value - 0.5f) * PI.toFloat() + phase)
            val scale = 1f + wave * amplitude
            scaleX = scale
            scaleY = scale
        }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.headlineSmallEmphasized.copy(letterSpacing = (-0.3).sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = listOf(track.artist, track.album).filter { it.isNotBlank() }.distinct().joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            ShapedIconButton(
                icon = if (player.isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = if (player.isLiked) "取消喜欢" else "喜欢",
                onClick = controller::toggleLike,
                modifier = Modifier.size(48.dp).then(breathLayer(phase = 1.7f, amplitude = 0.024f)),
                // Squarish Cookie4Sided marks the liked state; the heart icon itself carries
                // the like meaning instead of morphing the button into a heart silhouette.
                shape = MaterialShapes.Cookie4Sided.toShape(),
                containerColor =
                    if (player.isLiked) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                contentColor =
                    if (player.isLiked) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
            )
        }
        Spacer(Modifier.height(6.dp))
        ExpressiveSeekBar(
            fraction = fraction,
            isPlaying = player.isPlaying,
            enabled = duration > 0L,
            onSeek = controller::seekToFraction,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                formatTime(position),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                formatTime(duration),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ShapedIconButton(
                icon = playModeIcon(player.playMode),
                contentDescription = "播放模式：${player.playMode.label}",
                onClick = controller::cyclePlayMode,
                modifier = Modifier.size(48.dp).then(breathLayer(phase = 2.8f, amplitude = 0.024f)),
                shape = MaterialShapes.Cookie7Sided.toShape(),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ShapedIconButton(
                icon = Icons.Rounded.SkipPrevious,
                contentDescription = "上一首",
                onClick = controller::previous,
                modifier = Modifier.size(56.dp).then(breathLayer(phase = 1.05f, amplitude = 0.032f)),
                shape = MaterialShapes.Cookie4Sided.toShape(),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                iconSize = 30.dp,
            )
            Box(contentAlignment = Alignment.Center) {
                breath?.let { state ->
                    Box(
                        modifier =
                            Modifier
                                .size(84.dp)
                                .graphicsLayer {
                                    val wave = sin(state.value * PI.toFloat())
                                    val haloScale = 1f + wave * 0.14f
                                    scaleX = haloScale
                                    scaleY = haloScale
                                    alpha = 0.20f * (1f - wave * 0.85f)
                                }.clip(RoundedCornerShape(percent = 50))
                                .background(MaterialTheme.colorScheme.primary),
                    )
                }
                ExpressivePlayButton(
                    isPlaying = player.isPlaying,
                    onClick = controller::togglePlay,
                    modifier = breathLayer(phase = 0f, amplitude = 0.046f),
                    size = 84.dp,
                )
            }
            ShapedIconButton(
                icon = Icons.Rounded.SkipNext,
                contentDescription = "下一首",
                onClick = controller::next,
                modifier = Modifier.size(56.dp).then(breathLayer(phase = 2.1f, amplitude = 0.032f)),
                shape = MaterialShapes.Cookie6Sided.toShape(),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                iconSize = 30.dp,
            )
            ShapedIconButton(
                icon = Icons.Rounded.QueueMusic,
                contentDescription = "播放队列",
                onClick = { controller.setQueueExpanded(true) },
                modifier = Modifier.size(48.dp).then(breathLayer(phase = 3.5f, amplitude = 0.024f)),
                shape = MaterialShapes.Cookie9Sided.toShape(),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            HorizontalFloatingToolbar(
                expanded = true,
                modifier = Modifier,
            ) {
                IconButton(onClick = onOpenComments) {
                    Icon(
                        Icons.Rounded.ChatBubbleOutline,
                        contentDescription = "查看评论",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onOpenLyrics) {
                    Icon(
                        Icons.Rounded.Subtitles,
                        contentDescription = if (hasLyrics) "查看完整歌词" else lyricsMessage ?: "歌词",
                        tint =
                            if (hasLyrics) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                            },
                    )
                }
                IconButton(
                    onClick = {
                        controller.ports.library.download(listOf(track))
                        controller.showMessage("已把《${track.title}》加入下载队列")
                    },
                ) {
                    Icon(
                        imageVector =
                            if (player.downloadedKeys.contains(track.key) || track.downloaded) {
                                Icons.Rounded.DownloadDone
                            } else {
                                Icons.Rounded.Download
                            },
                        contentDescription = "下载歌曲",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = {
                        val line = currentLyricLine(lyricsLoad, position)
                        controller.ports.lyrics.sharePoster(track, line?.text, line?.translation)
                        controller.showMessage("正在准备歌词分享图")
                    },
                ) {
                    Icon(
                        Icons.Rounded.Share,
                        contentDescription = "分享歌词海报",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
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

@Composable
private fun ExpressiveSeekBar(
    fraction: Float,
    isPlaying: Boolean,
    enabled: Boolean,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var widthPx by remember { mutableIntStateOf(1) }
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val shown = (dragFraction ?: fraction).coerceIn(0f, 1f)
    val reduceMotion = LocalReduceMotion.current
    val gestureModifier =
        Modifier
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .pointerInput(enabled, widthPx) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    onSeek((offset.x / widthPx).coerceIn(0f, 1f))
                }
            }.pointerInput(enabled, widthPx) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragFraction = (offset.x / widthPx).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        dragFraction?.let(onSeek)
                        dragFraction = null
                    },
                    onDragCancel = { dragFraction = null },
                ) { change, dragAmount ->
                    change.consume()
                    dragFraction = ((dragFraction ?: fraction) + dragAmount / widthPx).coerceIn(0f, 1f)
                }
            }
    val semanticsModifier =
        Modifier.semantics {
            contentDescription = "播放进度"
            progressBarRangeInfo = ProgressBarRangeInfo(shown, 0f..1f)
            customActions =
                listOf(
                    CustomAccessibilityAction("快进百分之十") {
                        if (enabled) {
                            onSeek((shown + 0.1f).coerceIn(0f, 1f))
                            true
                        } else {
                            false
                        }
                    },
                    CustomAccessibilityAction("快退百分之十") {
                        if (enabled) {
                            onSeek((shown - 0.1f).coerceIn(0f, 1f))
                            true
                        } else {
                            false
                        }
                    },
                )
        }
    Box(
        modifier = modifier.then(gestureModifier).then(semanticsModifier).height(42.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (MotionPolicy.useWavyProgress(isPlaying, reduceMotion)) {
            LinearWavyProgressIndicator(
                progress = { shown },
                modifier = Modifier.fillMaxWidth(),
                amplitude = { 4f },
            )
        } else {
            LinearProgressIndicator(
                progress = { shown },
                modifier = Modifier.fillMaxWidth().height(4.dp),
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
        }
    }
}

@Composable
private fun QueuePanel(
    controller: AppController,
    state: AppUiState,
    onBack: () -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        QueueContent(
            controller = controller,
            state = state,
            onBack = onBack,
            fillHeight = true,
            modifier =
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = AppSpacing.md, vertical = AppSpacing.xs),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueBottomSheet(
    controller: AppController,
    state: AppUiState,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { controller.setQueueExpanded(false) },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        QueueContent(
            controller = controller,
            state = state,
            modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.md).padding(bottom = 24.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun QueueContent(
    controller: AppController,
    state: AppUiState,
    modifier: Modifier = Modifier,
    fillHeight: Boolean = false,
    onBack: (() -> Unit)? = null,
) {
    val queue = state.player.queue
    var draggingKey by remember { mutableStateOf<String?>(null) }
    var draggingIndex by remember { mutableIntStateOf(-1) }
    var dragPointerY by remember { mutableFloatStateOf(-1f) }
    var handleTop by remember { mutableFloatStateOf(0f) }
    var listTop by remember { mutableFloatStateOf(0f) }
    var listBottom by remember { mutableFloatStateOf(0f) }
    val listState = rememberLazyListState()
    val dragStepPx = with(LocalDensity.current) { 56.dp.toPx() }
    val edgeZonePx = with(LocalDensity.current) { 72.dp.toPx() }
    val stableKeys =
        remember(queue) {
            val seen = mutableMapOf<String, Int>()
            queue.map { track ->
                val occurrence = seen.getOrDefault(track.key, 0)
                seen[track.key] = occurrence + 1
                "${track.key}#$occurrence"
            }
        }
    // Holding the drag handle near the list's visible edge scrolls the viewport and pulls the
    // dragged row across the items scrolled past it.
    LaunchedEffect(draggingKey, listTop, listBottom) {
        if (draggingKey == null) return@LaunchedEffect
        while (isActive) {
            val index = draggingIndex
            if (index < 0 || index >= queue.size || dragPointerY < 0f) break
            val nearTop = dragPointerY < listTop + edgeZonePx
            val nearBottom = dragPointerY > listBottom - edgeZonePx
            if (nearTop && index > 0) {
                val scrolled = listState.scrollBy(-dragStepPx)
                if (scrolled < 0f) {
                    draggingIndex = index - 1
                    controller.moveQueueItem(index, index - 1)
                }
            } else if (nearBottom && index < queue.lastIndex) {
                val scrolled = listState.scrollBy(dragStepPx)
                if (scrolled > 0f) {
                    draggingIndex = index + 1
                    controller.moveQueueItem(index, index + 1)
                }
            }
            delay(110)
        }
    }
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "关闭播放队列")
                }
            }
            Column(Modifier.weight(1f)) {
                Text("播放队列", style = MaterialTheme.typography.titleLargeEmphasized)
                Text(
                    "${queue.size} 首 · ${state.player.playMode.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = controller::cyclePlayMode) { Text("切换播放模式") }
        }
        LazyColumn(
            state = listState,
            modifier =
                if (fillHeight) {
                    Modifier.fillMaxWidth().weight(1f)
                } else {
                    Modifier.fillMaxWidth().heightIn(max = 480.dp)
                }.onGloballyPositioned { coordinates ->
                    val top = coordinates.positionInWindow().y
                    listTop = top
                    listBottom = top + coordinates.size.height
                },
            contentPadding = if (fillHeight) PaddingValues(bottom = 24.dp) else PaddingValues(0.dp),
        ) {
            itemsIndexed(queue, key = { index, _ -> stableKeys.getOrElse(index) { "queue-$index" } }) { index, track ->
                val current = index == state.player.queueIndex
                val latestIndex = rememberUpdatedState(index)
                TrackRow(
                    track = track,
                    index = index,
                    isCurrent = current,
                    isPlaying = current && state.player.isPlaying,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .then(
                                if (draggingKey == track.key) {
                                    Modifier.background(
                                        MaterialTheme.colorScheme.secondaryContainer,
                                        MaterialShapes.Cookie4Sided.toShape(),
                                    )
                                } else {
                                    Modifier
                                },
                            ),
                    onClick = { controller.playQueueIndex(index) },
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                IconButton(
                                    onClick = { controller.moveQueueItem(index, index - 1) },
                                    enabled = index > 0,
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.KeyboardArrowUp,
                                        contentDescription = "上移《${track.title}》",
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                IconButton(
                                    onClick = { controller.moveQueueItem(index, index + 1) },
                                    enabled = index < queue.lastIndex,
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = "下移《${track.title}》",
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                            Box(
                                modifier =
                                    Modifier
                                        .size(36.dp)
                                        .onGloballyPositioned { coordinates ->
                                            handleTop = coordinates.positionInWindow().y
                                        }.semantics { contentDescription = "拖动《${track.title}》调整顺序" }
                                        .pointerInput(track.key, queue.size) {
                                            awaitEachGesture {
                                                val down = awaitFirstDown(requireUnconsumed = false)
                                                // Claim the pointer before the queue LazyColumn can scroll.
                                                down.consume()
                                                var accumulated = 0f
                                                draggingKey = track.key
                                                draggingIndex = latestIndex.value
                                                dragPointerY = handleTop + down.position.y
                                                try {
                                                    while (true) {
                                                        val event = awaitPointerEvent()
                                                        val change = event.changes.firstOrNull { it.id == down.id }
                                                        if (change == null || !change.pressed) {
                                                            change?.consume()
                                                            break
                                                        }
                                                        accumulated += change.positionChange().y
                                                        dragPointerY = handleTop + change.position.y
                                                        change.consume()
                                                        while (accumulated > dragStepPx && draggingIndex < queue.lastIndex) {
                                                            val from = draggingIndex
                                                            controller.moveQueueItem(from, from + 1)
                                                            draggingIndex = from + 1
                                                            accumulated -= dragStepPx
                                                        }
                                                        while (accumulated < -dragStepPx && draggingIndex > 0) {
                                                            val from = draggingIndex
                                                            controller.moveQueueItem(from, from - 1)
                                                            draggingIndex = from - 1
                                                            accumulated += dragStepPx
                                                        }
                                                    }
                                                } finally {
                                                    draggingKey = null
                                                    draggingIndex = -1
                                                    dragPointerY = -1f
                                                }
                                            }
                                        },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Rounded.DragHandle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FullLyricsView(
    track: TrackUi,
    lyricsLoad: LoadState<LyricsUi>,
    state: AppUiState,
    controller: AppController,
    onClose: () -> Unit,
    onOpenImmersive: () -> Unit,
) {
    val prefs = state.preferences
    val player = state.player
    val duration = state.progress.durationMs.takeIf { it > 0L } ?: track.durationMs
    val position = state.progress.positionMs.coerceIn(0L, duration.coerceAtLeast(0L))
    val fraction = if (duration > 0L) position.toFloat() / duration else 0f
    val lines = (lyricsLoad as? LoadState.Success)?.value?.lines ?: emptyList()
    val currentLineIndex = LyricsIndex.currentLine(lines, position)
    val listState = rememberLazyListState()
    val reduceMotion = LocalReduceMotion.current

    LaunchedEffect(currentLineIndex, lines.size) {
        if (lines.isNotEmpty()) {
            val target = currentLineIndex.coerceIn(0, lines.lastIndex)
            if (reduceMotion) listState.scrollToItem(target) else listState.animateScrollToItem(target)
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "退出歌词页面")
                }
                Column(Modifier.weight(1f)) {
                    Text("歌词", style = MaterialTheme.typography.titleMedium)
                    Text(
                        track.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(onClick = onOpenImmersive, enabled = lines.isNotEmpty()) {
                    Icon(
                        Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("沉浸")
                }
                IconButton(onClick = { controller.setQueueExpanded(true) }) {
                    Icon(Icons.Rounded.QueueMusic, contentDescription = "播放队列")
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (lyricsLoad) {
                    LoadState.Loading -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingBlock("正在加载歌词") }
                    }

                    is LoadState.Failure -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            ErrorBlock(message = lyricsLoad.message, onRetry = controller::refresh)
                        }
                    }

                    is LoadState.Success -> {
                        if (lines.isEmpty()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                EmptyBlock(
                                    title = "暂无歌词",
                                    body = lyricsLoad.value.message ?: "这首歌暂时没有可显示的歌词。",
                                )
                            }
                        } else {
                            BoxWithConstraints(Modifier.fillMaxSize()) {
                                val verticalPadding = maxHeight * 0.32f
                                LazyColumn(
                                    state = listState,
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(top = verticalPadding, bottom = verticalPadding),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    itemsIndexed(lines, key = { index, line -> "$index-${line.timeMs}" }) { index, line ->
                                        val active = index == currentLineIndex
                                        val karaoke = active && prefs.wordByWord && LyricsIndex.hasUsableWords(line)
                                        val lineText: AnnotatedString =
                                            if (karaoke) {
                                                val reached = LyricsIndex.activeWordIndex(line, position)
                                                val accent = MaterialTheme.colorScheme.primary
                                                buildAnnotatedString {
                                                    var cursor = 0
                                                    line.words.forEachIndexed { wordIndex, word ->
                                                        append(word.text)
                                                        if (wordIndex <= reached) {
                                                            addStyle(SpanStyle(color = accent), cursor, cursor + word.text.length)
                                                        }
                                                        cursor += word.text.length
                                                    }
                                                }
                                            } else {
                                                AnnotatedString(line.text.ifBlank { "···" })
                                            }
                                        val fontSize =
                                            if (active) {
                                                prefs.lyricFont.coerceIn(14f, 40f).sp
                                            } else {
                                                (prefs.lyricFont - 4f).coerceIn(13f, 34f).sp
                                            }
                                        Column(
                                            modifier =
                                                Modifier
                                                    .fillMaxWidth()
                                                    .clickable { controller.ports.player.seekTo(line.timeMs) }
                                                    .padding(horizontal = 24.dp, vertical = 10.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                        ) {
                                            Text(
                                                text = lineText,
                                                fontSize = fontSize,
                                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                                color =
                                                    when {
                                                        active && karaoke -> {
                                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.38f)
                                                        }

                                                        active -> {
                                                            MaterialTheme.colorScheme.primary
                                                        }

                                                        else -> {
                                                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                                                        }
                                                    },
                                                textAlign = TextAlign.Center,
                                                lineHeight = (fontSize.value * 1.35f).sp,
                                            )
                                            if (prefs.showTranslation && !line.translation.isNullOrBlank()) {
                                                Spacer(Modifier.height(4.dp))
                                                Text(
                                                    text = line.translation,
                                                    fontSize =
                                                        if (active) {
                                                            (prefs.lyricFont * 0.66f).coerceIn(12f, 26f).sp
                                                        } else {
                                                            (prefs.lyricFont * 0.58f).coerceIn(11f, 22f).sp
                                                        },
                                                    color =
                                                        if (active) {
                                                            MaterialTheme.colorScheme.onSurfaceVariant
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                                        },
                                                    textAlign = TextAlign.Center,
                                                    lineHeight = (prefs.lyricFont * 0.9f).sp,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        formatTime(position),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        formatTime(duration),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ExpressiveSeekBar(
                    fraction = fraction,
                    isPlaying = player.isPlaying,
                    enabled = duration > 0L,
                    onSeek = controller::seekToFraction,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ShapedIconButton(
                        icon = Icons.Rounded.SkipPrevious,
                        contentDescription = "上一首",
                        onClick = controller::previous,
                        modifier = Modifier.size(52.dp),
                        shape = MaterialShapes.Cookie4Sided.toShape(),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        iconSize = 28.dp,
                    )
                    ExpressivePlayButton(isPlaying = player.isPlaying, onClick = controller::togglePlay, size = 64.dp)
                    ShapedIconButton(
                        icon = Icons.Rounded.SkipNext,
                        contentDescription = "下一首",
                        onClick = controller::next,
                        modifier = Modifier.size(52.dp),
                        shape = MaterialShapes.Cookie6Sided.toShape(),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        iconSize = 28.dp,
                    )
                }
            }
        }
    }
}

private fun currentLyricLine(
    load: LoadState<LyricsUi>,
    positionMs: Long,
): LyricLineUi? {
    val lines = (load as? LoadState.Success)?.value?.lines ?: return null
    return lines.lastOrNull { it.timeMs <= positionMs } ?: lines.firstOrNull()
}

@Composable
private fun rememberPalette(
    url: String?,
    artwork: ArtworkPort,
): List<Color> {
    var palette by remember(url) { mutableStateOf<List<Color>>(emptyList()) }
    LaunchedEffect(url) {
        palette =
            if (url.isNullOrBlank()) {
                emptyList()
            } else {
                runCatching { artwork.palette(url) }.getOrNull()?.map { Color(it) } ?: emptyList()
            }
    }
    return palette
}

private fun formatTime(ms: Long): String {
    val totalSeconds = (abs(ms) / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}
