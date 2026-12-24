package com.kyant.backdrop.catalog.appstore.music

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.catalog.appstore.AS
import com.kyant.backdrop.catalog.appstore.tap
import com.kyant.backdrop.catalog.components.LiquidBottomTabs
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur as glassBlur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import kotlinx.coroutines.launch
import kotlin.math.abs

/** 一体化底栏顶部两端的圆角（底边贴屏幕，不圆）。 */
private val DockTopCorner = 26.dp

/** 播放器行与标签行之间的固定留白（留白处是同一块玻璃）。 */
private val PlayerBandGap = 16.dp
/** 标签行内容高度；播放器行 = 该高度 + 系统小白条高度。 */
private val TabRowHeight = 56.dp

/**
 * 沿面板轮廓画一条高光描边。玻璃自带的 [Highlight] 只贴直边，圆角处会被裁掉；
 * 这条描边用同一套圆角 Path 覆盖到两个顶角，配合竖直渐变让顶部更亮。
 */
private fun Modifier.roundedTopRim(corner: Dp): Modifier = drawWithContent {
    drawContent()
    val r = corner.toPx().coerceAtMost(size.height / 2f)
    val w = size.width
    val path = Path().apply {
        moveTo(0f, r)
        arcTo(Rect(0f, 0f, r * 2f, r * 2f), 180f, 90f, false)
        lineTo(w - r, 0f)
        arcTo(Rect(w - r * 2f, 0f, w, r * 2f), 270f, 90f, false)
        lineTo(w, size.height)
        lineTo(0f, size.height)
        close()
    }
    drawPath(
        path = path,
        brush = Brush.verticalGradient(
            colors = listOf(Color.White.copy(alpha = .26f), Color.White.copy(alpha = .02f)),
            startY = 0f,
            endY = size.height * .55f
        ),
        style = Stroke(width = 1.2.dp.toPx())
    )
}

/**
 * 一体化底栏（设置里的「一体化底栏」= merged）。
 *
 * 播放器行与标签行共用**一层**玻璃；播放器行高度 = 标签行高度 + 系统小白条高度。
 * 播放器行是详情页的「收起态」：向上拖它会把手势位移交给 MusicApp 驱动的 playerProgress，
 * 页面因此跟着手指长出来，松手再决定停在详情页还是缩回去。
 */
@Composable
fun MergedBottomDock(
    backdrop: Backdrop,
    tabsVisible: Boolean,
    tabIndex: Int,
    onTabSelected: (Int) -> Unit,
    onOpenPlayer: () -> Unit,
    onPlayerDrag: (Float) -> Unit,
    onPlayerDragEnd: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onCollect: () -> Unit,
    onBandPositioned: (topPx: Float, heightPx: Float) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    tabsContent: @Composable RowScope.() -> Unit
) {
    val state = MusicServices.state
    val song = state.currentSong
    val systemInset = with(LocalDensity.current) {
        WindowInsets.navigationBars.getBottom(this).toDp()
    }
    val bottomInset = if (systemInset > 34.dp) systemInset else 34.dp
    val playerRowHeight = TabRowHeight + bottomInset
    Column(
        modifier
            .fillMaxWidth()
            .drawBackdrop(
                backdrop = backdrop,
                shape = { RoundedCornerShape(topStart = DockTopCorner, topEnd = DockTopCorner) },
                effects = {
                    vibrancy()
                    glassBlur(8f.dp.toPx())
                    lens(24f.dp.toPx(), 24f.dp.toPx())
                },
                highlight = { Highlight.Default },
                innerShadow = { InnerShadow(radius = 6f.dp, alpha = .22f) },
                onDrawSurface = {
                    drawRect(Color(0xFF0E0E11).copy(alpha = .62f))
                    drawRect(Color.White.copy(alpha = .04f))
                }
            )
            .roundedTopRim(DockTopCorner)
            .padding(bottom = bottomInset)
    ) {

        // 播放器行：内容由 PlayerMorphSurface 画在这块玻璃上，这里只量出这条带子的位置与高度。
        Box(
            Modifier
                .fillMaxWidth()
                .height(playerRowHeight)
                .onGloballyPositioned { coords ->
                    onBandPositioned(coords.positionInRoot().y, coords.size.height.toFloat())
                }
        )
        Spacer(Modifier.height(PlayerBandGap))
        AnimatedVisibility(
            visible = tabsVisible,
            enter = fadeIn(animationSpec = tween(180)),
            exit = fadeOut(animationSpec = tween(180))
        ) {
            LiquidBottomTabs(
                selectedTabIndex = { tabIndex },
                onTabSelected = onTabSelected,
                backdrop = backdrop,
                tabsCount = 5,
                edgeToEdge = true,
                chrome = false,
                modifier = Modifier.fillMaxWidth(),
                content = tabsContent
            )
        }
    }
}

/** 还没有任何播放记录时的常驻占位行（高度与播放器行一致）。 */
@Composable
private fun DockPlaceholderRow(rowHeight: Dp) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(rowHeight)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(rowHeight * 0.60f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White.copy(alpha = .06f))
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                text = "未在播放",
                style = AS.body().copy(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White.copy(alpha = .55f)
                )
            )
            Spacer(Modifier.height(2.dp))
            BasicText(
                text = "选一首歌开始",
                style = AS.caption1().copy(fontSize = 13.sp, color = Color.White.copy(alpha = .38f))
            )
        }
    }
}

/** 一体化底栏里的播放器行：高度 = 标签行 + 小白条，向上拖可直接拉起详情页。 */
@Composable
private fun DockPlayerRow(
    song: Song,
    rowHeight: Dp,
    playing: Boolean,
    positionMs: Long,
    durationMs: Long,
    liked: Boolean,
    onOpen: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onLike: () -> Unit
) {
    val progress = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val coverSize = rowHeight * 0.60f
    val playSize = rowHeight * 0.56f
    val hitSize = rowHeight * 0.50f
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(rowHeight)
                .padding(start = 14.dp, end = 10.dp)
                // 竖向拖动交给详情页（手指跟着走）；单纯的点击仍然进详情页。
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var dragging = false
                        var acc = 0f
                        drag(down.id) { change ->
                            val dy = change.position.y - change.previousPosition.y
                            if (!dragging) {
                                acc += dy
                                if (abs(acc) > viewConfiguration.touchSlop) dragging = true
                            }
                            if (dragging) {
                                onDrag(dy)
                                change.consume()
                            }
                        }
                        if (dragging) onDragEnd()
                    }
                },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(coverSize)
                    .clip(RoundedCornerShape(12.dp))
                    .tap(onOpen, "打开正在播放：${song.name}")
            ) {
                CoverImage(song.coverUrl, song.id, Modifier.fillMaxSize())
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).tap(onOpen)) {
                BasicText(
                    text = song.name,
                    style = AS.body().copy(
                        fontSize = 17.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                BasicText(
                    text = if (song.artist.isBlank()) "未知艺人" else song.artist,
                    style = AS.caption1().copy(fontSize = 13.sp, color = Color.White.copy(alpha = .62f)),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(4.dp))
            Box(
                Modifier.size(hitSize).clip(CircleShape).tap(onLike, if (liked) "取消喜欢" else "喜欢"),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    imageVector = Iconoir.heart,
                    contentDescription = null,
                    modifier = Modifier.size(hitSize * 0.52f),
                    colorFilter = ColorFilter.tint(if (liked) AS.Blue else Color.White.copy(alpha = .82f))
                )
            }
            Spacer(Modifier.width(2.dp))
            PlayPauseButton(playing = playing, onClick = onToggle, size = playSize, filled = true)
            Spacer(Modifier.width(2.dp))
            Box(
                Modifier.size(hitSize).clip(CircleShape).tap(onNext, "下一首"),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    imageVector = Iconoir.skipNext,
                    contentDescription = null,
                    modifier = Modifier.size(hitSize * 0.52f),
                    colorFilter = ColorFilter.tint(Color.White.copy(alpha = .9f))
                )
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(Color.White.copy(alpha = .07f))
        ) {
            if (progress > 0f) {
                Box(
                    Modifier
                        .fillMaxWidth(progress)
                        .height(2.dp)
                        .background(AS.Blue.copy(alpha = .9f))
                )
            }
        }
    }
}

/**
 * 全屏播放器（一体化底栏播放器行的展开态）。位置完全由外部 [progress] 驱动：
 * 0 = 收在底栏，1 = 全屏；拖动直接改这个值，所以上拉/下拉都是同一段无缝动画。
 */
@Composable
fun FullPlayerPage(
    visible: Boolean,
    progress: Float,
    onDragBy: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onCloseRequest: () -> Unit,
    onShare: () -> Unit,
    onCollect: () -> Unit,
    onQuality: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenLyrics: () -> Unit
) {
    val state = MusicServices.state
    val bridge = MusicServices.bridge
    val song = state.currentSong
    if (!visible || song == null) return
    val liked = song.id in state.likedIds
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .graphicsLayer { translationY = (1f - progress) * size.height }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var dragging = false
                    var acc = 0f
                    drag(down.id) { change ->
                        val dy = change.position.y - change.previousPosition.y
                        if (!dragging) {
                            acc += dy
                            if (acc > viewConfiguration.touchSlop) dragging = true
                        }
                        if (dragging) {
                            onDragBy(dy)
                            change.consume()
                        }
                    }
                    if (dragging) onDragEnd()
                }
            }
    ) {
        // 背景：用低分辨率缩略图放大代替实时模糊（居中裁剪、不拉伸）。
        BlurredCoverBackground(
            url = song.coverUrl,
            seed = song.id,
            modifier = Modifier.fillMaxSize()
        )
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .42f)))
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().height(56.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                DockCircle(onClick = onCloseRequest, label = "收起播放器") {
                    Image(
                        imageVector = Iconoir.arrowLeft,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        colorFilter = ColorFilter.tint(Color.White)
                    )
                }
                BasicText(
                    text = "正在播放",
                    style = AS.caption().copy(
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White.copy(alpha = .82f)
                    )
                )
                DockCircle(onClick = onShare, label = "分享歌曲") {
                    Image(
                        imageVector = Iconoir.share,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        colorFilter = ColorFilter.tint(Color.White)
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(26.dp))
                    .tap(onOpenLyrics, "打开歌词：${song.name}")
            ) {
                CoverImage(song.coverUrl, song.id, Modifier.fillMaxSize())
            }
            Spacer(Modifier.height(20.dp))
            BasicText(
                text = song.name,
                style = AS.body().copy(
                    fontSize = 26.sp,
                    lineHeight = 32.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            BasicText(
                text = if (song.artist.isBlank()) "未知艺人" else song.artist,
                style = AS.subtitle().copy(fontSize = 16.sp, lineHeight = 21.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(10.dp))
            // 小型歌词区：占住歌名与控件之间的空白，滚到当前行，非当前行模糊。
            MiniLyrics(
                songId = song.id,
                modifier = Modifier.weight(1f).fillMaxWidth()
            )
            PlayerControlsBar(
                positionMs = state.positionMs,
                durationMs = state.durationMs,
                playing = state.playing,
                onSeek = { bridge.seek(it) },
                onToggle = { bridge.toggle() },
                onPrevious = { bridge.previous() },
                onNext = { bridge.next() }
            )
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth().padding(bottom = 18.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                DockChip(
                    icon = Iconoir.heart,
                    label = if (liked) "已收藏" else "收藏",
                    tint = if (liked) AS.Blue else Color.White.copy(alpha = .9f),
                    onClick = onCollect
                )
                DockChip(
                    icon = Iconoir.queue,
                    label = "队列",
                    tint = Color.White.copy(alpha = .9f),
                    onClick = onOpenQueue
                )
                DockChip(
                    icon = Iconoir.quality,
                    label = "音质",
                    tint = Color.White.copy(alpha = .9f),
                    onClick = onQuality
                )
            }
        }
    }
}

/**
 * 详情页背景：把封面缩到很小（48px 边缘）再放大铺满，用缩放插值代替实时模糊，
 * 省掉大半径 blur 的开销；ContentScale.Crop 保证居中裁剪、不拉伸。
 */
@Composable
internal fun BlurredCoverBackground(
    url: String?,
    seed: Long,
    modifier: Modifier = Modifier,
    /** 形变期间关掉 14 dp 模糊：缩放插值本身已经够糊，静止态再补回真实模糊。 */
    blur: Boolean = true
) {
    val bridge = MusicServices.bridge
    var bitmap by remember(url) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(url) {
        bitmap = if (url.isNullOrBlank()) null else runCatching { bridge.image(url, 200) }.getOrNull()
    }
    Box(modifier) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = null,
                modifier = if (blur) {
                    Modifier.fillMaxSize().blur(14.dp, edgeTreatment = BlurredEdgeTreatment.Rectangle)
                } else {
                    Modifier.fillMaxSize()
                },
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High
            )
        } else {
            OriginalCover(seed, Modifier.fillMaxSize())
        }
    }
}

/** 详情页的小型歌词：滚动到当前行，其他行模糊；不逐字。 */
@Composable
internal fun MiniLyrics(songId: Long, modifier: Modifier = Modifier) {
    val state = MusicServices.state
    val bridge = MusicServices.bridge
    var lines by remember(songId) { mutableStateOf<List<LyricLine>>(emptyList()) }
    LaunchedEffect(songId) {
        lines = runCatching { bridge.lyric(songId) }.getOrDefault(emptyList())
    }
    if (lines.isEmpty()) {
        BasicText(
            text = "暂无歌词",
            modifier = modifier.padding(top = 8.dp),
            style = AS.caption().copy(color = Color.White.copy(alpha = .35f))
        )
        return
    }
    // 还没唱到第一句时也把第一句当作当前行，否则整块歌词区都是模糊的。
    val current = lines.indexOfLast { it.timeMs <= state.positionMs }.coerceAtLeast(0)
    // 只渲染「当前行 ±2 行」的窗口并整块垂直居中：当前行必然在正中，
    // 不依赖 LazyColumn 的滚动偏移（那套算法在首/尾行总会偏）。
    AnimatedContent(
        targetState = current,
        transitionSpec = {
            (fadeIn(tween(240)) + slideInVertically(tween(260)) { it / 3 }) togetherWith
                fadeOut(tween(200))
        },
        modifier = modifier,
        contentAlignment = Alignment.Center,
        label = "mini-lyrics"
    ) { index ->
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            for (offset in -2..2) {
                val line = lines.getOrNull(index + offset)
                val active = offset == 0
                if (line == null) {
                    Spacer(Modifier.height(22.dp))
                } else {
                    BasicText(
                        text = line.text.ifBlank { " " },
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (active) Modifier
                                else Modifier.blur(2.2.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
                            ),
                        style = AS.body().copy(
                            fontSize = if (active) 19.sp else 16.sp,
                            lineHeight = if (active) 26.sp else 22.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = Color.White.copy(alpha = if (active) .95f else .55f),
                            textAlign = TextAlign.Center
                        )
                    )
                }
            }
        }
    }
}

/**
 * 沉浸歌词页上的控制条。进出用一级页同一套动画（淡入 + 0.92 缩放），不垫暗色渐变。
 */
@Composable
fun LyricsControlsOverlay(visible: Boolean, modifier: Modifier = Modifier) {
    val state = MusicServices.state
    val bridge = MusicServices.bridge
    val chromeBlur by animateFloatAsState(
        targetValue = if (visible) 0f else 12f,
        animationSpec = if (visible) tween(360) else snap(),
        label = "lyricsChromeBlur"
    )
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(animationSpec = tween(320)) +
            scaleIn(initialScale = 0.92f, animationSpec = tween(360)),
        exit = fadeOut(animationSpec = tween(260)) +
            scaleOut(targetScale = 0.92f, animationSpec = tween(300))
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .blur(chromeBlur.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
        ) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 18.dp)
            ) {
                PlayerControlsBar(
                    positionMs = state.positionMs,
                    durationMs = state.durationMs,
                    playing = state.playing,
                    onSeek = { bridge.seek(it) },
                    onToggle = { bridge.toggle() },
                    onPrevious = { bridge.previous() },
                    onNext = { bridge.next() }
                )
            }
        }
    }
}

/** 进度条 + 上一首 / 播放暂停 / 下一首。 */
@Composable
internal fun PlayerControlsBar(
    positionMs: Long,
    durationMs: Long,
    playing: Boolean,
    onSeek: (Long) -> Unit,
    onToggle: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        PlayerSeekBar(positionMs = positionMs, durationMs = durationMs, onSeek = onSeek)
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            DockCircle(onClick = onPrevious, size = 48.dp, label = "上一首") {
                Image(
                    imageVector = Iconoir.skipPrev,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    colorFilter = ColorFilter.tint(Color.White)
                )
            }
            Spacer(Modifier.width(26.dp))
            PlayPauseButton(playing = playing, onClick = onToggle, size = 72.dp, filled = true)
            Spacer(Modifier.width(26.dp))
            DockCircle(onClick = onNext, size = 48.dp, label = "下一首") {
                Image(
                    imageVector = Iconoir.skipNext,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    colorFilter = ColorFilter.tint(Color.White)
                )
            }
        }
    }
}

@Composable
private fun DockCircle(
    onClick: () -> Unit,
    size: Dp = 36.dp,
    label: String? = null,
    content: @Composable () -> Unit
) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = .10f))
            .tap(onClick, label),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun DockChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color.White.copy(alpha = .10f))
            .tap(onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Image(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                colorFilter = ColorFilter.tint(tint)
            )
            Spacer(Modifier.width(7.dp))
        }
        BasicText(text = label, style = AS.button().copy(color = tint, fontSize = 14.sp))
    }
}

/** 进度条：按下即定位，拖动跟手，松手才 seek。 */
@Composable
private fun PlayerSeekBar(positionMs: Long, durationMs: Long, onSeek: (Long) -> Unit) {
    val base = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val fraction = dragFraction ?: base
    val shownMs = if (dragFraction != null) (fraction * durationMs).toLong() else positionMs
    Column(Modifier.fillMaxWidth()) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(24.dp)
                .semantics {
                    contentDescription = "播放进度"
                    progressBarRangeInfo = ProgressBarRangeInfo(base, 0f..1f)
                    setProgress { target ->
                        if (durationMs > 0) onSeek((target.coerceIn(0f, 1f) * durationMs).toLong())
                        true
                    }
                }
                .pointerInput(durationMs) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        dragFraction = (down.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        drag(down.id) { change ->
                            dragFraction = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                            change.consume()
                        }
                        val f = dragFraction
                        if (f != null && durationMs > 0) onSeek((f * durationMs).toLong())
                        dragFraction = null
                    }
                },
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = .16f))
            )
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(AS.Blue)
            )
            Box(
                Modifier
                    .offset(x = (maxWidth * fraction - 6.dp).coerceIn(0.dp, maxWidth - 12.dp))
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(Color.White)
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            BasicText(text = timeText(shownMs), style = AS.caption2())
            BasicText(text = timeText(durationMs), style = AS.caption2())
        }
    }
}

private fun timeText(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    val minutes = total / 60L
    val seconds = total % 60L
    return minutes.toString() + ":" + (if (seconds < 10L) "0" + seconds.toString() else seconds.toString())
}
