package com.kyant.backdrop.catalog.appstore.music

import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.catalog.appstore.AS
import com.kyant.backdrop.catalog.appstore.Txt
import com.kyant.backdrop.catalog.appstore.tap
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur as glassBlur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.shapes.Capsule

private val CompactWidth = 182.dp
private val CompactHeight = 60.dp
private val ExpandedHeight = 134.dp

/**
 * Playback capsule. Compact form floats above the tab bar with prev / play-pause / next
 * and a cover ring; when the song detail page is open it grows into a full-width control
 * bar with a draggable progress bar on top of the three transport buttons.
 *
 * [corner] customizes the corner radius of the **expanded** (detail page) form only —
 * the floating compact capsule always stays a full capsule. It is a lambda on purpose:
 * reading the state inside the shape / placement phases is what makes the glass clip
 * follow the slider live (a plain captured value would go stale until the next re-layout).
 *
 * While the capsule travels between the left and right edge its content fades out and
 * defocuses, the layout is swapped in the middle, then it fades back in — which reads as
 * a natural re-layout instead of a jump. This applies both to the settings switch and
 * to dragging the capsule by hand.
 */
@Composable
fun PlayCapsule(
    song: Song,
    backdrop: Backdrop,
    playing: Boolean,
    positionMs: Long,
    durationMs: Long,
    expanded: Boolean,
    onLeft: Boolean,
    fade: Float,
    onToggle: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onOpen: () -> Unit,
    onQuality: () -> Unit = {},
    onOpenQueue: () -> Unit = {},
    liked: Boolean = false,
    onLike: () -> Unit = {},
    corner: () -> Float = { 1f },
    modifier: Modifier = Modifier
) {
    val progress = if (durationMs > 0) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    // Same liquid-glass recipe as the bottom tab bar so both read as one material.
    // Always dark: matches the bottom bar so both read as one smoked-glass material.
    val containerColor = Color(0xFF0E0E11).copy(alpha = .62f)

    val height by animateDpAsState(
        targetValue = if (expanded) ExpandedHeight else CompactHeight,
        animationSpec = spring(dampingRatio = .86f, stiffness = 320f),
        label = "capsuleHeight"
    )

    Box(
        modifier
            .height(height)
            // Reading [corner] during placement forces a re-place when the slider
            // moves, so the glass layer re-reads its (state-backed) shape lambda
            // and the new corner shows up immediately instead of after the next
            // expand / collapse.
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) {
                    placeable.place(0, 0)
                    corner()
                }
            }
            .drawBackdrop(
                backdrop = backdrop,
                shape = {
                    val c = if (expanded) corner() else 1f
                    if (c >= .995f) Capsule() else RoundedCornerShape((c * 52f).dp)
                },
                effects = {
                    vibrancy()
                    glassBlur(10f.dp.toPx())
                    lens(18f.dp.toPx(), 18f.dp.toPx())
                },
                highlight = { Highlight.Default },
                innerShadow = { InnerShadow(radius = 6f.dp, alpha = .26f) },
                onDrawSurface = {
                    drawRect(containerColor)
                    drawRect(Color.White.copy(alpha = .04f))
                }
            )
            // Swallow taps that land on the capsule background.
            .tap { }
    ) {
        // The capsule <-> control-bar morph uses the same exit treatment as the
        // left/right capsule switch: fade + defocus while the height springs.
        val compactAlpha by animateFloatAsState(
            targetValue = if (expanded) 0f else 1f,
            animationSpec = tween(220),
            label = "capsuleCompactAlpha"
        )
        val expandedAlpha by animateFloatAsState(
            targetValue = if (expanded) 1f else 0f,
            animationSpec = tween(220),
            label = "capsuleExpandedAlpha"
        )
        val transitionBlur = (1f - kotlin.math.abs(expandedAlpha - compactAlpha)) * 8f

        Box(Modifier.fillMaxSize()) {
            if (compactAlpha > .001f) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = compactAlpha }
                        .blur(transitionBlur.dp)
                ) {
                    CompactControls(
                        song = song,
                        playing = playing,
                        progress = progress,
                        onLeft = onLeft,
                        fade = fade,
                        onToggle = onToggle,
                        onPrevious = onPrevious,
                        onNext = onNext,
                        onOpen = onOpen,
                        liked = liked,
                        onLike = onLike
                    )
                }
            }
            if (expandedAlpha > .001f) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = expandedAlpha }
                        .blur(transitionBlur.dp)
                ) {
                    ExpandedControls(
                        playing = playing,
                        positionMs = positionMs,
                        durationMs = durationMs,
                        progress = progress,
                        onToggle = onToggle,
                        onPrevious = onPrevious,
                        onNext = onNext,
                        onSeek = onSeek,
                        onQuality = onQuality,
                        onOpenQueue = onOpenQueue,
                        liked = liked,
                        onLike = onLike
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactControls(
    song: Song,
    playing: Boolean,
    progress: Float,
    onLeft: Boolean,
    fade: Float,
    onToggle: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpen: () -> Unit,
    liked: Boolean,
    onLike: () -> Unit
) {
    // Content fades / defocuses while travelling; the order flips at the midpoint.
    val contentAlpha = 1f - fade * 0.98f

    Row(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = contentAlpha }
            .blur((fade * 7f).dp)
            .padding(start = 5.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onLeft) {
            CapsuleCover(song, progress, onOpen)
            Spacer(Modifier.width(10.dp))
            Transport(onToggle, onPrevious, onNext, playing)
        } else {
            Transport(onToggle, onPrevious, onNext, playing)
            Spacer(Modifier.width(10.dp))
            CapsuleCover(song, progress, onOpen)
        }
    }
}

@Composable
private fun Transport(
    onToggle: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    playing: Boolean
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        SkipButton(false, onPrevious)
        Spacer(Modifier.width(2.dp))
        PlayPauseButton(playing, onToggle, size = 40.dp, filled = true)
        Spacer(Modifier.width(2.dp))
        SkipButton(true, onNext)
    }
}

@Composable
private fun CapsuleCover(song: Song, progress: Float, onOpen: () -> Unit) {
    Box(Modifier.size(50.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 2.5.dp.toPx()
            val radius = (size.minDimension - stroke) / 2f
            val topLeft = Offset(
                (size.width - radius * 2f) / 2f,
                (size.height - radius * 2f) / 2f
            )
            val arcSize = Size(radius * 2f, radius * 2f)
            drawCircle(
                color = Color.White.copy(alpha = .16f),
                radius = radius,
                center = center,
                style = Stroke(width = stroke)
            )
            if (progress > 0f) {
                drawArc(
                    color = AS.Blue,
                    startAngle = -90f,
                    sweepAngle = 360f * progress,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
            }
        }
        Box(
            Modifier
                .padding(5.dp)
                .fillMaxSize()
                .clip(CircleShape)
                .tap(onOpen, "打开正在播放：${song.name}")
        ) {
            CoverImage(song.coverUrl, song.id, Modifier.fillMaxSize())
        }
    }
}

// ---------------------------------------------------------------------------
// Expanded control bar (song detail page)
// ---------------------------------------------------------------------------

@Composable
private fun ExpandedControls(
    playing: Boolean,
    positionMs: Long,
    durationMs: Long,
    progress: Float,
    onToggle: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onQuality: () -> Unit,
    onOpenQueue: () -> Unit,
    liked: Boolean,
    onLike: () -> Unit
) {
    val state = MusicServices.state
    val bridge = MusicServices.bridge
    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Both are icon-only circles now: queue on the left, play order on the right.
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val streamOnly = state.heartMode
            CircleIconButton(
                // 真正禁用：不挂点击、半透明，避免看起来可点却没反应
                onClick = {
                    if (!streamOnly) onOpenQueue()
                },
                modifier = if (streamOnly) Modifier.alpha(0.3f) else Modifier,
                enabled = !streamOnly,
                label = "播放队列"
            ) {
                QueueGlyph(Modifier.size(17.dp))
            }
            // 心动模式开关：普通列表也能开启/关闭（首页进入的同样允许退出）。
            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (state.heartMode) AS.Blue.copy(alpha = .20f)
                        else Color.White.copy(alpha = .10f)
                    )
                    .then(
                        // 首页卡片进入的没有「关闭」概念；其它入口必须能关掉。
                        if (state.heartMode && state.heartModeFromHome) Modifier
                        else Modifier.tap {
                            if (state.heartMode) bridge.exitHeartMode()
                            else bridge.enterHeartMode(false)
                        }
                    )
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Txt(
                    if (state.heartMode && !streamOnly) "心动模式 ✕" else "心动模式",
                    AS.caption().copy(
                        fontSize = 11.sp,
                        color = if (state.heartMode) AS.Blue else Color.White.copy(alpha = .75f)
                    )
                )
            }
            CircleIconButton(
                onClick = {
                    if (!streamOnly) bridge.setPlayMode(state.playMode.next())
                },
                modifier = if (streamOnly) Modifier.alpha(0.3f) else Modifier,
                enabled = !streamOnly,
                label = "切换播放模式，当前${state.playMode.label}"
            ) {
                PlayModeGlyph(state.playMode, Modifier.size(17.dp))
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Txt(formatClock(positionMs), AS.caption().copy(fontSize = 11.sp))
            Spacer(Modifier.width(10.dp))
            SeekBar(
                progress = progress,
                onSeekFraction = { fraction -> onSeek((durationMs * fraction).toLong()) },
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(10.dp))
            Txt(formatClock(durationMs), AS.caption().copy(fontSize = 11.sp))
        }
        Box(Modifier.fillMaxWidth()) {
            // 红心贴在整行左边缘（与上一行队列按钮同一竖线），中间三键仍整体居中。
            // 之前红心挤在居中 Row 里、只靠右侧 48dp 占位配平，视觉上明显偏右。
            LikeButton(
                liked = liked,
                onLike = onLike,
                modifier = Modifier.align(Alignment.CenterStart)
            )
            Row(
                Modifier.align(Alignment.Center),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 与红心等宽（40 + 8）的占位，保证播放键相对整行居中。
                Spacer(Modifier.width(48.dp))
                SkipButton(false, onPrevious, size = 44.dp)
                Spacer(Modifier.width(26.dp))
                PlayPauseButton(playing, onToggle, size = 56.dp, filled = true)
                Spacer(Modifier.width(26.dp))
                SkipButton(true, onNext, size = 44.dp)
                Spacer(Modifier.width(48.dp))
            }
            // Quality picker sits to the right of the next button.
            CircleIconButton(
                onClick = onQuality,
                modifier = Modifier.align(Alignment.CenterEnd),
                size = 38.dp,
                label = "选择音质，当前${MusicServices.state.currentQuality?.shortLabel ?: "未设置"}"
            ) {
                Txt(
                    MusicServices.state.currentQuality?.shortLabel ?: "音质",
                    AS.caption().copy(fontSize = 9.sp, color = Color.White.copy(.92f))
                )
            }
        }
    }
}

/** iOS-style slim slider: drag anywhere on the track, or tap to jump. */
@Composable
/** 播放胶囊里的红心按钮：按压缩放反馈 + 选中变色（M7 版式修正后从居中行挪到左边缘）。 */
private fun LikeButton(liked: Boolean, onLike: () -> Unit, modifier: Modifier = Modifier) {
    val likePress = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val likePressed by likePress.collectIsPressedAsState()
    val likeScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (likePressed) 0.82f else 1f,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = .55f, stiffness = 900f
        ),
        label = "like-scale"
    )
    Box(
        modifier
            .size(40.dp)
            .graphicsLayer {
                scaleX = likeScale
                scaleY = likeScale
            }
            .semantics { contentDescription = if (liked) "取消喜欢" else "喜欢" }
            .clickable(
                interactionSource = likePress,
                indication = null,
                role = Role.Button,
                onClick = onLike
            ),
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.foundation.Image(
            imageVector = Iconoir.heart,
            contentDescription = null,
            modifier = Modifier.size(21.dp),
            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(
                if (liked) Color(0xFFFF4D6A) else Color.White.copy(alpha = .86f)
            )
        )
    }
}

@Composable
private fun SeekBar(
    progress: Float,
    onSeekFraction: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val shown = if (dragging) dragFraction else progress

    BoxWithConstraints(
        modifier
            .height(26.dp)
            .semantics {
                contentDescription = "播放进度"
                progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                setProgress { target ->
                    onSeekFraction(target.coerceIn(0f, 1f))
                    true
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { pos ->
                    onSeekFraction((pos.x / size.width.toFloat()).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { pos ->
                        dragging = true
                        dragFraction = (pos.x / size.width.toFloat()).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        dragging = false
                        onSeekFraction(dragFraction)
                    },
                    onDragCancel = { dragging = false }
                ) { change, _ ->
                    dragFraction = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color.White.copy(alpha = .22f))
        )
        Box(
            Modifier
                .fillMaxWidth(shown)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(AS.Blue)
        )
        if (dragging) {
            Box(
                Modifier
                    .offset(x = (maxWidth - 14.dp) * shown)
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(Color.White)
            )
        }
    }
}

private fun formatClock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val m = total / 60
    val s = total % 60
    return "$m:${if (s < 10) "0" else ""}$s"
}

@Composable
private fun SkipButton(forward: Boolean, onClick: () -> Unit, size: Dp = 34.dp) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .tap(onClick, if (forward) "下一首" else "上一首"),
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.foundation.Image(
            imageVector = if (forward) Iconoir.skipNext else Iconoir.skipPrev,
            contentDescription = null,
            modifier = Modifier.size(size * .58f),
            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color.White.copy(alpha = .92f))
        )
    }
}


@Composable
private fun CircleIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 34.dp,
    label: String? = null,
    content: @Composable () -> Unit
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = .10f))
            .then(if (enabled) Modifier.tap(onClick, label) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun QueueGlyph(modifier: Modifier = Modifier) {
    androidx.compose.foundation.Image(
        imageVector = Iconoir.queue,
        contentDescription = null,
        modifier = modifier,
        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color.White.copy(alpha = .9f))
    )
}

@Composable
private fun PlayModeGlyph(mode: PlayMode, modifier: Modifier = Modifier) {
    val icon = when (mode) {
        PlayMode.Sequential -> Iconoir.sequential
        PlayMode.LoopAll -> Iconoir.repeat
        PlayMode.RepeatOne -> Iconoir.repeatOnce
        PlayMode.Shuffle -> Iconoir.shuffle
    }
    androidx.compose.foundation.Image(
        imageVector = icon,
        contentDescription = null,
        modifier = modifier,
        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color.White.copy(alpha = .92f))
    )
}

