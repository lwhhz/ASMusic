package com.kyant.backdrop.catalog.appstore.music

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.catalog.appstore.AS
import com.kyant.backdrop.catalog.appstore.ToolbarAction
import com.kyant.backdrop.catalog.appstore.tap
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur as glassBlur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import kotlin.math.abs

private fun lerpDp(a: Dp, b: Dp, t: Float): Dp = a + (b - a) * t

private fun ramp(v: Float, from: Float, to: Float): Float =
    if (to <= from) (if (v >= to) 1f else 0f) else ((v - from) / (to - from)).coerceIn(0f, 1f)

/**
 * 一体化播放器：底栏播放器行与详情页是**同一个容器**。
 *
 * [progress] 0 = 收在底栏（高度 / 圆角 / 内边距都与底栏那一行一致），1 = 全屏详情页。
 * 拖动时进度跟手，封面与标题在一条几何插值里长开，所以没有"第二个页面盖上来"的感觉。
 * 页面级的装饰（返回/分享、迷你歌词、进度条+播放控件、底部三键）按进度分段淡入。
 */
@Composable
internal fun PlayerMorphSurface(
    backdrop: Backdrop,
    bandTopPx: Float,
    bandHeightPx: Float,
    progress: Float,
    listCoverOrigin: ListCoverOrigin?,
    onDragBy: (Float) -> Unit,
    onDragEnd: (startProgress: Float) -> Unit,
    onOpen: () -> Unit,
    onCloseRequest: () -> Unit,
    onShare: () -> Unit,
    onOpenDetails: () -> Unit,
    onCollect: () -> Unit,
    onQuality: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenLyrics: () -> Unit,
    snapshot: ImageBitmap? = null,
    /** 平台是否支持抓背景快照（Android=true）；false 时退回实时玻璃。 */
    freezeSupported: Boolean = false,
    onDragStartCapture: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state = MusicServices.state
    val bridge = MusicServices.bridge
    val song = state.currentSong
    val density = LocalDensity.current
    val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val navInset = with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }
    val statusInset = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val rowH = 56.dp + navInset
    val p = progress.coerceIn(0f, 1f)
    // pointerInput(Unit) 不会随重组重启，手势里必须读最新值，否则 startProgress 永远是首帧的 0。
    val progressState = rememberUpdatedState(p)
    val dragByState = rememberUpdatedState(onDragBy)
    val dragEndState = rememberUpdatedState(onDragEnd)

    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopStart) {
        val W = maxWidth
        val H = maxHeight
        // 收起态的位置由底栏实测的"播放器行带子"给出，和 inset / 留白完全解耦。
        val bandTop = with(density) { bandTopPx.toDp() }
        val bandH = with(density) { bandHeightPx.toDp() }.takeIf { it > 40.dp } ?: rowH
        val surfaceTop = lerpDp(bandTop, 0.dp, p)
        val surfaceH = lerpDp(bandH, H, p)

        val pagePad = 24.dp
        val coverPage = W - pagePad * 2
        val coverRow = rowH * 0.60f
        val coverSize = lerpDp(coverRow, coverPage, p)
        val coverLeft = lerpDp(14.dp, pagePad, p)
        val coverTop = lerpDp((bandH - coverRow) / 2f, statusInset + 70.dp, p)
        val source = listCoverOrigin?.takeIf { it.songId == song?.id }
        val listWidth = source?.let { with(density) { it.bounds.width.toDp() } }
        val artworkSize = listWidth?.let { lerpDp(it, coverPage, p) } ?: coverSize
        val artworkLeft = source?.let {
            val left = with(density) { it.bounds.left.toDp() }
            lerpDp(if (isLtr) left else W - left - requireNotNull(listWidth), pagePad, p)
        } ?: coverLeft
        val artworkTop = source?.let {
            lerpDp(with(density) { it.bounds.top.toDp() }, statusInset + 70.dp, p) - surfaceTop
        } ?: coverTop

        val titleRow = 14.dp + coverRow + 12.dp
        val titleTopRow = (bandH - 38.dp) / 2f
        val titleTopPage = coverTop + coverSize + 20.dp
        val titleLeft = lerpDp(titleRow, pagePad, p)
        val titleTop = lerpDp(titleTopRow, titleTopPage, p)
        val titleWidth = lerpDp(W - titleRow - 152.dp, W - pagePad * 2, p)

        val compactAlpha = 1f - ramp(p, 0.10f, 0.55f)
        val pageChrome = ramp(p, 0.50f, 0.92f)
        val lyricsAlpha = ramp(p, 0.72f, 1f)
        val chipsAlpha = ramp(p, 0.80f, 1f)
        val rowLineAlpha = 1f - ramp(p, 0.05f, 0.30f)
        // 收起态玻璃由底栏提供（同一块），长出来之后才自己补一层。
        val glassAlpha = (1f - ramp(p, 0.35f, 0.85f)) * ramp(p, 0.02f, 0.12f)
        val coverBgAlpha = ramp(p, 0.25f, 0.90f)

        val controlsH = 150.dp
        val chipsH = 42.dp
        val controlsTop = surfaceH - 18.dp - chipsH - 14.dp - controlsH
        val lyricsTop = titleTop + 32.dp + 4.dp + 21.dp + 12.dp
        val lyricsH = (controlsTop - 10.dp - lyricsTop).coerceAtLeast(0.dp)

        Box(
            Modifier
                .fillMaxWidth()
                .height(surfaceH)
                .offset(y = surfaceTop)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        onDragStartCapture()
                        val startProgress = progressState.value
                        var dragging = false
                        var acc = 0f
                        drag(down.id) { change ->
                            val dy = change.position.y - change.previousPosition.y
                            if (!dragging) {
                                acc += dy
                                if (abs(acc) > viewConfiguration.touchSlop) dragging = true
                            }
                            if (dragging) {
                                dragByState.value(dy)
                                change.consume()
                            }
                        }
                        if (dragging) dragEndState.value(startProgress)
                    }
                }
        ) {
            // ---- 背景：低进度是底栏那块玻璃（外层底栏已经有，这里只在长出来后补齐），高进度是模糊封面 ----
            if (coverBgAlpha > 0f) {
                Box(Modifier.fillMaxSize().graphicsLayerAlpha(coverBgAlpha)) {
                    BlurredCoverBackground(
                        url = song?.coverUrl,
                        seed = song?.id ?: 0L,
                        modifier = Modifier.fillMaxSize(),
                        blur = p >= 0.999f
                    )
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .42f)))
                }
            }
            if (glassAlpha > 0f) {
                val frozen = snapshot
                if (frozen != null) {
                    // 手势开始时冻结的窗口快照：按窗口坐标对齐裁进面板，低分辨率放大代替
                    // 实时模糊，避免面板每帧改尺寸导致 backdrop 重采重绘。
                    val topPx = with(density) { surfaceTop.toPx() }
                    val winW = with(density) { W.toPx() }
                    val winH = with(density) { H.toPx() }
                    Box(
                        Modifier
                            .fillMaxSize()
                            .drawBehind {
                                // alpha 直接乘进各笔 draw，避免为整块面板再开一个离屏图层。
                                val r = with(density) { (26.dp * (1f - p)).toPx() }
                                val path = Path().apply {
                                    addRoundRect(
                                        RoundRect(
                                            left = 0f,
                                            top = 0f,
                                            right = size.width,
                                            bottom = size.height,
                                            topLeftCornerRadius = CornerRadius(r, r),
                                            topRightCornerRadius = CornerRadius(r, r),
                                            bottomRightCornerRadius = CornerRadius.Zero,
                                            bottomLeftCornerRadius = CornerRadius.Zero
                                        )
                                    )
                                }
                                clipPath(path) {
                                    drawImage(
                                        image = frozen,
                                        dstOffset = IntOffset(0, -topPx.roundToInt()),
                                        dstSize = IntSize(winW.roundToInt(), winH.roundToInt()),
                                        filterQuality = FilterQuality.Low,
                                        alpha = glassAlpha
                                    )
                                    drawRect(Color(0xFF0E0E11).copy(alpha = .62f * glassAlpha))
                                }
                                drawPath(
                                    path = path,
                                    color = Color.White.copy(alpha = .12f * glassAlpha),
                                    style = Stroke(width = 1.2.dp.toPx())
                                )
                            }
                    )
                } else if (freezeSupported) Box(
                    // 快照还没回来（或抓取失败）时的兜底：不画实时玻璃，避免又掉回
                    // 每帧重采背景的老路；面板此时还没长开，静止观感不受影响。
                    Modifier
                        .fillMaxSize()
                        .drawBehind {
                            val r = with(density) { (26.dp * (1f - p)).toPx() }
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(Color(0xFF141419), Color(0xFF0E0E11)),
                                    startY = 0f,
                                    endY = size.height
                                ),
                                cornerRadius = CornerRadius(r, r),
                                alpha = glassAlpha * 0.9f
                            )
                        }
                ) else Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayerAlpha(glassAlpha)
                        .drawBackdrop(
                            backdrop = backdrop,
                            shape = {
                                RoundedCornerShape(
                                    topStart = 26.dp * (1f - p),
                                    topEnd = 26.dp * (1f - p)
                                )
                            },
                            effects = {
                                vibrancy()
                                glassBlur(8f.dp.toPx())
                                lens(24f.dp.toPx(), 24f.dp.toPx())
                            },
                            highlight = { Highlight.Default },
                            innerShadow = { InnerShadow(radius = 6f.dp, alpha = .22f) },
                            onDrawSurface = { drawRect(Color(0xFF0E0E11).copy(alpha = .62f)) }
                        )
                )
            }

            if (song == null) {
                BasicText(
                    text = "未在播放 · 选一首歌开始",
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 18.dp),
                    style = AS.body().copy(fontSize = 16.sp, color = Color.White.copy(alpha = .55f))
                )
                return@Box
            }

            // ---- 封面（唯一的实体，从行内小图长成全宽） ----
            Box(
                Modifier
                    .offset(x = artworkLeft, y = artworkTop)
                    .size(artworkSize)
                    .clip(RoundedCornerShape(lerpDp(if (source == null) 12.dp else 10.dp, 26.dp, p)))
                    .tap { if (p > 0.9f) onOpenLyrics() else if (p < 0.1f) onOpen() }
            ) {
                CoverImage(song.coverUrl, song.id, Modifier.fillMaxSize(), transitionBitmap = source?.bitmap)
            }

            // ---- 标题 / 歌手（字号与位置一起插值） ----
            Column(
                Modifier
                    .offset(x = titleLeft, y = titleTop)
                    .width(titleWidth)
            ) {
                BasicText(
                    text = song.name,
                    style = AS.body().copy(
                        fontSize = (17f + (26f - 17f) * p).sp,
                        lineHeight = (22f + (32f - 22f) * p).sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    ),
                    maxLines = if (p > 0.5f) 2 else 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                BasicText(
                    text = if (song.artist.isBlank()) "未知艺人" else song.artist,
                    style = AS.caption1().copy(
                        fontSize = (13f + (16f - 13f) * p).sp,
                        color = Color.White.copy(alpha = .62f)
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // ---- 收起态：喜欢 / 播放暂停 / 下一首 ----
            if (compactAlpha > 0.01f) {
                Row(
                    Modifier
                        .graphicsLayerAlpha(compactAlpha)
                        .offset(x = W - 148.dp, y = surfaceH - bandH + (bandH - bandH * 0.56f) / 2f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(rowH * 0.5f).clip(CircleShape).tap({ if (p < 0.5f) onCollect() }, if (song.id in state.likedIds) "取消喜欢" else "喜欢"),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            imageVector = Iconoir.heart,
                            contentDescription = null,
                            modifier = Modifier.size(rowH * 0.26f),
                            colorFilter = ColorFilter.tint(
                                if (song.id in state.likedIds) AS.Blue else Color.White.copy(alpha = .82f)
                            )
                        )
                    }
                    Spacer(Modifier.width(2.dp))
                    PlayPauseButton(
                        playing = state.playing,
                        onClick = { if (p < 0.5f) bridge.toggle() },
                        size = rowH * 0.56f,
                        filled = true
                    )
                    Spacer(Modifier.width(2.dp))
                    Box(
                        Modifier.size(rowH * 0.5f).clip(CircleShape).tap({ if (p < 0.5f) bridge.next() }, "下一首"),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            imageVector = Iconoir.skipNext,
                            contentDescription = null,
                            modifier = Modifier.size(rowH * 0.26f),
                            colorFilter = ColorFilter.tint(Color.White.copy(alpha = .9f))
                        )
                    }
                }
            }

            // ---- 收起态底部那条 2dp 进度线（展开时淡出） ----
            if (rowLineAlpha > 0.01f) {
                val rowProgress =
                    if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
                Box(
                    Modifier
                        .fillMaxWidth()
                        .offset(y = surfaceH - 2.dp)
                        .height(2.dp)
                        .graphicsLayerAlpha(rowLineAlpha)
                        .background(Color.White.copy(alpha = .14f))
                ) {
                    if (rowProgress > 0f) {
                        Box(
                            Modifier
                                .fillMaxWidth(rowProgress)
                                .height(2.dp)
                                .background(AS.Blue.copy(alpha = .9f))
                        )
                    }
                }
            }

            // ---- 页面级装饰 ----
            if (pageChrome > 0.01f) {
                // 顶栏：返回 / 正在播放 / 分享
                Row(
                    Modifier
                        .graphicsLayerAlpha(pageChrome)
                        .offset(y = statusInset)
                        .fillMaxWidth()
                        .height(AS.ToolbarHeight)
                        .padding(horizontal = AS.PagePad),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DockCircle(onClick = { if (p > 0.9f) onCloseRequest() }) {
                        Image(
                            imageVector = Iconoir.arrowLeft,
                            contentDescription = "收起播放器",
                            modifier = Modifier.size(18.dp),
                            colorFilter = ColorFilter.tint(Color.White)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ToolbarAction("歌词", onClick = onOpenLyrics, enabled = p > .9f)
                        ToolbarAction("歌曲详情", onClick = onOpenDetails, enabled = p > .9f)
                    }
                    DockCircle(onClick = { if (p > 0.9f) onShare() }) {
                        Image(
                            imageVector = Iconoir.share,
                            contentDescription = "分享歌曲",
                            modifier = Modifier.size(18.dp),
                            colorFilter = ColorFilter.tint(Color.White)
                        )
                    }
                }

                // 迷你歌词
                if (lyricsAlpha > 0.01f && lyricsH > 24.dp) {
                    Box(
                        Modifier
                            .graphicsLayerAlpha(lyricsAlpha)
                            .offset(x = pagePad, y = lyricsTop)
                            .width(W - pagePad * 2)
                            .height(lyricsH)
                    ) {
                        MiniLyrics(songId = song.id, modifier = Modifier.fillMaxSize())
                    }
                }

                // 进度条 + 播放控件
                Box(
                    Modifier
                        .graphicsLayerAlpha(pageChrome)
                        .offset(x = pagePad, y = controlsTop)
                        .width(W - pagePad * 2)
                ) {
                    PlayerControlsBar(
                        positionMs = state.positionMs,
                        durationMs = state.durationMs,
                        playing = state.playing,
                        onSeek = { if (p > 0.9f) bridge.seek(it) },
                        onToggle = { if (p > 0.9f) bridge.toggle() else bridge.toggle() },
                        onPrevious = { if (p > 0.9f) bridge.previous() },
                        onNext = { if (p > 0.9f) bridge.next() }
                    )
                }

                // 底部三键
                Row(
                    Modifier
                        .graphicsLayerAlpha(chipsAlpha)
                        .offset(y = surfaceH - 18.dp - chipsH)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Spacer(Modifier.width(1.dp))
                    DockChip(
                        icon = Iconoir.heart,
                        label = if (song.id in state.likedIds) "已收藏" else "收藏",
                        onClick = { if (p > 0.9f) onCollect() }
                    )
                    Spacer(Modifier.width(14.dp))
                    DockChip(icon = Iconoir.queue, label = "队列", onClick = { if (p > 0.9f) onOpenQueue() })
                    Spacer(Modifier.width(14.dp))
                    DockChip(icon = Iconoir.quality, label = "音质", onClick = { if (p > 0.9f) onQuality() })
                }
            }
        }
    }
}

private fun Modifier.graphicsLayerAlpha(a: Float): Modifier =
    this.then(Modifier.graphicsLayer { alpha = a })

@Composable
private fun DockCircle(onClick: () -> Unit, size: Dp = 36.dp, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(AS.TouchTarget)
            .clip(CircleShape)
            .tap(onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.size(size).clip(CircleShape).background(AS.Text.copy(alpha = .10f)), contentAlignment = Alignment.Center) { content() }
    }
}

@Composable
private fun DockChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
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
        Image(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            colorFilter = ColorFilter.tint(Color.White.copy(alpha = .9f))
        )
        Spacer(Modifier.width(7.dp))
        BasicText(text = label, style = AS.button().copy(color = Color.White.copy(alpha = .9f), fontSize = 14.sp))
    }
}
