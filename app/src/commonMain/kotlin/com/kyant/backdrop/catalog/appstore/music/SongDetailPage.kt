package com.kyant.backdrop.catalog.appstore.music

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.ScrollState
import com.kyant.backdrop.catalog.appstore.AS
import com.kyant.backdrop.catalog.appstore.CircleButton
import com.kyant.backdrop.catalog.appstore.CircleKind
import com.kyant.backdrop.catalog.appstore.ChevronRight
import com.kyant.backdrop.catalog.appstore.InfoRow
import com.kyant.backdrop.catalog.appstore.Txt
import com.kyant.backdrop.catalog.appstore.tap
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

@Composable
fun SongDetailPage(
    songId: Long,
    scrollState: ScrollState,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onOpenAlbum: (Long) -> Unit = {},
    onOpenArtist: (Long, String) -> Unit = { _, _ -> },
    /** QQ / 酷狗 的专辑页入口（M8/T18）：平台 + 平台侧 album id。 */
    onOpenPlatformAlbum: (MusicPlatform, String) -> Unit = { _, _ -> },
    /** QQ / 酷狗 的歌手页入口（M8/T18）。 */
    onOpenPlatformArtist: (MusicPlatform, String) -> Unit = { _, _ -> },
    onOpenComments: (Song, Int) -> Unit = { _, _ -> },
    onOpenComment: (CommentItem) -> Unit = {},
    onOpenImmersive: (Song, List<LyricLine>) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    initialSong: Song? = null
) {
    val state = MusicServices.state
    val bridge = MusicServices.bridge
    // Keyed on songId: replacing the page's id (next/prev) resets all content
    // immediately instead of briefly showing the previous song.
    var song by remember(songId) {
        mutableStateOf(
            // 搜索/播放时会把完整 Song（含跨平台变体）放进 songCache，优先用它。
            initialSong ?: state.songOf(songId)
                ?: state.currentSong?.takeIf { it.id == songId }
        )
    }
    // T16：同一首歌可能在多个平台都有。详情页同一时刻只展示一个平台，默认主平台。
    var selectedPlatform by remember(songId) {
        mutableStateOf(song?.platform ?: com.kyant.backdrop.catalog.appstore.music.MusicPlatform.Netease)
    }
    var lines by remember(songId) { mutableStateOf(emptyList<LyricLine>()) }
    var detailError by remember(songId) { mutableStateOf<MusicLoadError?>(null) }
    var lyricError by remember(songId) { mutableStateOf<MusicLoadError?>(null) }
    var retryTick by remember(songId) { mutableStateOf(0) }
    // 不再预填占位评论：没取到就是空的，评论区显示「暂无评论」。
    var comments by remember(songId) { mutableStateOf<List<CommentItem>>(emptyList()) }
    // Netease-side 红心 / comment counts for the stats row.
    var social by remember(songId) { mutableStateOf<SongSocial?>(null) }

    LaunchedEffect(songId, selectedPlatform, retryTick) {
        // 非网易云：上游只有搜索与播放能力，没有歌词/评论接口。
        // 直接置空并返回，绝不能让合成 id 去请求网易云（bridge 内的门禁再挡一次）。
        if (selectedPlatform != com.kyant.backdrop.catalog.appstore.music.MusicPlatform.Netease) {
            // QQ / 酷狗：歌词与评论走各自的适配层（M7/T17）。
            val base = song
            val target = base?.variants?.firstOrNull { it.platform == selectedPlatform } ?: base
            lines = if (target == null) emptyList()
                else runCatching { bridge.lyricFor(target) }.getOrNull().orEmpty()
            comments = if (target == null) emptyList()
                else runCatching { bridge.commentsFor(target) }.getOrDefault(emptyList())
            detailError = null
            lyricError = null
            social = null
            return@LaunchedEffect
        }
        // 并行请求：五个接口原本串行，首屏要等 5 个 RTT 依次完成。相互独立，
        // 并发后总耗时约等于最慢的那个；失败时保留错误类型供页面展示。
        val networkError = MusicLoadError(MusicLoadErrorKind.Network, "网络不可用，请检查网络后重试")
        coroutineScope {
            val detailTask = async {
                runCatching { bridge.songDetailResult(songId) }
                    .getOrElse { MusicLoadResult(null, networkError) }
            }
            val lyricTask = async {
                runCatching { bridge.lyricResult(songId) }
                    .getOrElse { MusicLoadResult(emptyList(), networkError) }
            }
            val commentsTask = async {
                runCatching { bridge.comments(songId) }.getOrDefault(emptyList())
            }
            val socialTask = async {
                runCatching { bridge.songSocial(songId) }.getOrNull()
            }
            val qualitiesTask = async {
                runCatching { bridge.songQualities(songId) }
            }
            val detail = detailTask.await()
            // 保留搜索阶段拿到的跨平台变体，否则详情页会丢掉切换能力。
            val keepTags = song?.tags ?: emptyList()
            val keepVariants = song?.variants ?: emptyList()
            val loadedSong = detail.value
            if (loadedSong != null) {
                song = loadedSong.copy(tags = keepTags, variants = keepVariants)
                detailError = null
            } else if (song == null) {
                detailError = detail.error
            }
            val loadedLyric = lyricTask.await()
            lines = loadedLyric.value
            lyricError = if (loadedLyric.value.isEmpty()) loadedLyric.error else null
            comments = commentsTask.await()
            social = socialTask.await()
            qualitiesTask.await()
        }
    }

    // 详情页只展示一个平台：选中项决定封面 / 播放 / 歌词 / 评论的取值。
    val current = song?.let { base ->
        base.variants.firstOrNull { it.platform == selectedPlatform } ?: base
    }
    if (current == null) {
        Box(modifier.fillMaxSize().background(AS.Bg)) {
            CircleButton(CircleKind.Back, onBack, Modifier.padding(16.dp))
            LoadErrorState(
                title = when (detailError?.kind) {
                    MusicLoadErrorKind.LoginRequired -> "需要登录"
                    MusicLoadErrorKind.RiskControl -> "加载受限"
                    else -> "歌曲信息加载失败"
                },
                message = detailError?.message ?: "请稍后重试",
                onRetry = { retryTick++ },
                modifier = Modifier.align(Alignment.Center)
            )
        }
        return
    }

    var storageInfo by remember(current.id) { mutableStateOf(SongStorageInfo()) }
    LaunchedEffect(current.id, state.playing) {
        while (true) {
            storageInfo = runCatching { bridge.songStorageInfo(current.id) }
                .getOrDefault(SongStorageInfo())
            if (!state.playing) break
            delay(5_000)
        }
    }

    val isCurrent = state.currentSong?.id == current.id
    val playing = isCurrent && state.playing
    // 封面优先用播放器里正在播的那一份：songDetail 接口偶尔不带 picUrl，
    // 详情接口失败时这一页的封面可能掉成占位图。
    val coverUrl = state.currentSong?.takeIf { it.id == current.id }?.coverUrl
        ?: current.coverUrl
    // One source of truth for the stats row and the comment header.
    // `null` = 没有这项数据（新歌接口返 0 或字段缺失）。此时统计行显示 "-"，
    // 评论区显示「暂无评论」，而不是用占位评论的条数凑一个数字出来。
    val commentTotal: Int? = run {
        val known = when {
            social?.hasComments == true -> social?.commentCount
            current.commentCount > 0 -> current.commentCount
            else -> null
        }
        (known ?: comments.size).takeIf { it > 0 }
    }
    // Four cover colors for the lyric-card gradients; refreshed when the song/cover changes.
    var cardPalette by remember(current.id) { mutableStateOf<List<Color>>(emptyList()) }
    LaunchedEffect(current.id, current.coverUrl) {
        cardPalette = runCatching {
            bridge.coverPalette(current.coverUrl.orEmpty())
        }.getOrNull()?.map { Color(it) }.orEmpty()
    }
    // Album name links to the album page; singles without an album id stay inert.
    // 平台歌曲用 albumSourceId 判断可点，网易云仍看 albumId。
    val albumLink = (current.albumId > 0L || current.albumSourceId.isNotBlank()) &&
        current.album.isNotBlank() && current.album != "单曲"
    // Netease joins featured artists with " / "; the artist page belongs to the first.
    val artistName = current.artist.split("/").firstOrNull()?.trim().orEmpty()
        .ifBlank { current.artist }
    val artistOptions = remember(current.artists, current.artistId, artistName) {
        current.artists.ifEmpty {
            listOfNotNull(ArtistBrief(current.artistId, artistName))
        }.filter { it.id > 0L && it.name.isNotBlank() }
    }
    var artistPickerOpen by remember(current.id) { mutableStateOf(false) }
    fun openArtistOptions() {
        // 平台歌曲走平台歌手页：它们没有网易云意义的 Long artistId。
        if (current.platform != MusicPlatform.Netease) {
            if (current.artistSourceId.isNotBlank()) {
                onOpenPlatformArtist(current.platform, current.artistSourceId)
            }
            return
        }
        when {
            artistOptions.isEmpty() -> Unit
            artistOptions.size == 1 -> onOpenArtist(artistOptions[0].id, artistOptions[0].name)
            else -> artistPickerOpen = true
        }
    }
    val openAlbum = {
        if (albumLink) {
            when {
                current.platform == MusicPlatform.Netease -> onOpenAlbum(current.albumId)
                current.albumSourceId.isNotBlank() ->
                    onOpenPlatformAlbum(current.platform, current.albumSourceId)
            }
        }
    }

    fun togglePlay() {
        if (isCurrent) bridge.toggle() else bridge.play(current)
    }

    val showSticky by remember { derivedStateOf { scrollState.value > 150 } }
    val stickyAlpha by animateFloatAsState(if (showSticky) 1f else 0f)
    val hazeState = rememberHazeState()
    // The status bar strip always sits at peak blur and is excluded from the height /
    // transition sliders: they only describe the part below it. The 64dp control bar
    // is likewise outside the band, so its controls stay crisp.
    val density = LocalDensity.current
    val statusBarDp = with(density) {
        WindowInsets.statusBars.getTop(this).toDp().value
    }.coerceIn(0f, 80f)
    val hazeHeight = (statusBarDp + state.hazeHeightDp.coerceAtLeast(HazeBarDp)).dp
    val statusBarFraction = (statusBarDp / hazeHeight.value).coerceIn(0f, .5f)
    // Full opacity runs through the status bar and the configured transition band.
    val hazeOpaqueFraction = (
        statusBarFraction + state.hazeOpaqueDp / hazeHeight.value
    ).coerceIn(statusBarFraction, .98f)
    val hazeStyle = remember(state.hazeBlurDp, hazeOpaqueFraction) {
        HazeBlurStyle {
            blurEnabled(state.hazeBlurDp > 0f)
            blurRadius(state.hazeBlurDp.dp)
            progressive(
                HazeProgressive.verticalGradient(
                    startIntensity = 1f,
                    endIntensity = 0f
                )
            )
            // Also fade the effect's own alpha, so the last pixel is fully
            // transparent instead of a blurred rectangle.
            // The panel must stay fully opaque through the readable band: any
            // transparency there lets the original sharp text show through the
            // blurred pixels, which reads as "clear text with a glow".
            mask(
                Brush.verticalGradient(
                    0f to Color.Black,
                    statusBarFraction to Color.Black,
                    hazeOpaqueFraction to Color.Black,
                    (hazeOpaqueFraction + .11f).coerceAtMost(.98f) to Color.Black.copy(alpha = .70f),
                    1f to Color.Transparent
                )
            )
            // Must match the page background exactly: the previous 0xFF0A0B10 tint
            // showed up as a faint color cast over the blurred band.
            backgroundColor(AS.Bg)
        }
    }

    Box(modifier.fillMaxSize().background(AS.Bg)) {
        Column(
            Modifier
                .fillMaxSize()
                .then(
                    if (state.detailTopStyle == DetailTopStyle.GradientBlur) {
                        Modifier.hazeSource(hazeState)
                    } else {
                        Modifier
                    }
                )
                .verticalScroll(scrollState)
                .padding(bottom = LocalDockClearance.current)
        ) {
            // The page now paints under the status bar (so Haze can blur it there);
            // this spacer keeps the floating buttons below the system clock.
            Spacer(Modifier.height(statusBarDp.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .graphicsLayer { alpha = 1f - stickyAlpha },
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                CircleButton(CircleKind.Back, onBack)
                CircleButton(CircleKind.Share, onShare)
            }
            Spacer(Modifier.height(18.dp))

            // Cover-first header: large artwork, then title / artist / album, centred.
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier
                        .size(224.dp)
                        .clip(RoundedCornerShape(24.dp))
                ) {
                    CoverImage(coverUrl, current.id, Modifier.fillMaxSize())
                    if (current.id in state.heartRecommendedIds) {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color.Black.copy(alpha = .45f))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Txt("心动推荐", AS.caption().copy(fontSize = 10.sp, color = Color.White))
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
                Txt(
                    current.name,
                    AS.largeTitle().copy(
                        fontSize = 26.sp,
                        lineHeight = 32.sp,
                        textAlign = TextAlign.Center
                    ),
                    maxLines = 2
                )
                Spacer(Modifier.height(8.dp))
                Txt(
                    current.artist,
                    AS.subtitle(),
                    Modifier.then(
                        if (artistOptions.isNotEmpty() || (current.platform != MusicPlatform.Netease && current.artistSourceId.isNotBlank())) Modifier.tap { openArtistOptions() }
                        else Modifier
                    ),
                    maxLines = 1
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.then(if (albumLink) Modifier.tap(openAlbum) else Modifier),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Txt(
                        current.album,
                        AS.subtitle().copy(
                            fontSize = 13.sp,
                            color = if (albumLink) AS.Blue else AS.Text3
                        ),
                        maxLines = 1
                    )
                    if (albumLink) {
                        Txt("  ›", AS.subtitle().copy(fontSize = 13.sp, color = AS.Blue))
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
            // 注意：必须用「基础歌曲」的 variants 列平台，不能传 current ——
            // current 已经是某个平台变体，它自己的 variants 是空的，只会显示一个胶囊。
            PlatformSourceRow(
                platforms = (song?.variants ?: emptyList())
                    .map { it.platform }
                    .ifEmpty { listOf(selectedPlatform) }
                    .distinct(),
                selected = selectedPlatform,
                onSelect = { selectedPlatform = it }
            )
            if (selectedPlatform != com.kyant.backdrop.catalog.appstore.music.MusicPlatform.Netease && lines.isEmpty() && comments.isEmpty()) {
                Spacer(Modifier.height(8.dp))
                Txt(
                    if (current.platform == MusicPlatform.Local) "本地文件没有在线歌词与评论" else "暂无该来源的歌词与评论",
                    AS.caption().copy(fontSize = 11.sp, color = AS.Text3)
                )
            }
            Spacer(Modifier.height(24.dp))
            SongStatsRow(current, social, commentTotal)
            Spacer(Modifier.height(14.dp))
            // Lyric controls: left = translation, right = word-by-word. Both write
            // through the same bridge setters as the Customize page, so the two
            // surfaces never disagree.
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                LyricToggleButton(
                    label = "译",
                    active = state.showTranslation,
                    onClick = { bridge.setShowTranslation(!state.showTranslation) }
                )
                LyricToggleButton(
                    label = "逐",
                    active = state.wordByWord,
                    onClick = { bridge.setWordByWord(!state.wordByWord) }
                )
            }
            PlaylistOrderAction("歌词") { onOpenImmersive(current, lines) }
            Spacer(Modifier.height(12.dp))
            if (selectedPlatform == MusicPlatform.Netease && lyricError != null && lines.isEmpty()) {
                LoadErrorState(
                    title = when (lyricError?.kind) {
                        MusicLoadErrorKind.LoginRequired -> "需要登录"
                        MusicLoadErrorKind.RiskControl -> "歌词加载受限"
                        else -> "歌词加载失败"
                    },
                    message = lyricError?.message ?: "请稍后重试",
                    onRetry = { retryTick++ }
                )
            } else {
                // Lyric cards keep the device's original density: they have their own
                // font sliders and must ignore the global UI/font scale.
                CompositionLocalProvider(LocalDensity provides DensityDefaults.original) {
                    key(current.id) {
                        DetailLyricCards(
                            current = current,
                            lines = lines,
                            cardPalette = cardPalette,
                            isCurrent = isCurrent,
                            onSeek = { ms ->
                                // Jump the song to the lyric the user snapped to, and make sure it
                                // is actually the playing track.
                                if (!isCurrent) bridge.play(current) else if (!state.playing) bridge.toggle()
                                bridge.seek(ms)
                            },
                            onLongPress = { onOpenImmersive(current, lines) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(28.dp))
            Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(1.dp).background(AS.Separator))
            Spacer(Modifier.height(22.dp))

            // Comments: the header opens the full glass sheet; each truncated card
            // opens the same style sheet with the complete comment. A song without
            // comments shows a plain 「暂无评论」 instead of placeholder cards.
            val hasComments = comments.isNotEmpty()
            Row(
                Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .then(
                        if (hasComments) {
                            Modifier.tap { onOpenComments(current, commentTotal ?: comments.size) }
                        } else {
                            Modifier
                        }
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Txt("评论", AS.sectionTitle())
                if (hasComments) {
                    Spacer(Modifier.width(6.dp))
                    ChevronRight(size = 13.dp)
                }
                Spacer(Modifier.weight(1f))
                Txt(
                    if (hasComments) "共 ${formatCount(commentTotal ?: comments.size)} 条" else "暂无评论",
                    AS.caption().copy(color = AS.Text3)
                )
            }
            if (hasComments) {
                Spacer(Modifier.height(6.dp))
                Txt(
                    "查看全部评论",
                    AS.subtitle(),
                    Modifier
                        .padding(horizontal = 16.dp)
                        .tap { onOpenComments(current, commentTotal ?: comments.size) }
                )
                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.padding(start = 16.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    comments.forEach { CommentCard(it, onOpen = { onOpenComment(it) }) }
                }
            } else {
                Spacer(Modifier.height(10.dp))
                Txt(
                    "还没有人评论这首歌",
                    AS.subtitle().copy(color = AS.Text3),
                    Modifier.padding(horizontal = 16.dp)
                )
            }

            Spacer(Modifier.height(28.dp))
            Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(1.dp).background(AS.Separator))
            Spacer(Modifier.height(22.dp))

            // Attributes (replaces What's New + Information; What's New removed entirely)
            Txt("歌曲信息", AS.sectionTitle(), Modifier.padding(horizontal = 16.dp))
            Spacer(Modifier.height(12.dp))
            Column(Modifier.padding(horizontal = 16.dp)) {
                InfoRow("码率", "${current.bitrateKbps} kbps")
                InfoRow("时长", current.durationText)
                val localBytes = if (storageInfo.downloaded) {
                    storageInfo.downloadedBytes
                } else {
                    storageInfo.cachedBytes
                }
                InfoRow(
                    if (storageInfo.downloaded) "大小（已下载）" else "大小",
                    if (localBytes > 0L) formatBytes(localBytes) else "—"
                )
                InfoRow("格式", "MP3 / AAC")
                InfoRow("所属专辑", current.album, if (albumLink) openAlbum else null)
                InfoRow("专辑曲目", "第 ${current.trackNo} 首")
                InfoRow(
                    "艺术家",
                    current.artist,
                    if (artistOptions.isNotEmpty() || (current.platform != MusicPlatform.Netease && current.artistSourceId.isNotBlank())) ({ openArtistOptions() }) else null
                )
                InfoRow("歌曲 ID", "${current.id}")
            }
        }

        if (stickyAlpha > 0.01f) {
            if (state.detailTopStyle == DetailTopStyle.GradientBlur) {
                // Haze directly blurs the page content captured by the scrolling
                // column above. There is no solid/gradient header background here.
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(hazeHeight)
                        .graphicsLayer { alpha = stickyAlpha }
                ) {
                    // Keep the Haze effect as a background sibling. Putting the
                    // controls inside the hazeBlur node also blurs the controls.
                    Box(
                        Modifier
                            .fillMaxSize()
                            .hazeBlur(
                                input = HazeInput.Sources(hazeState),
                                style = hazeStyle
                            )
                    )
                    // Darkening scrim: blurred bright glyphs stay shape-readable
                    // without it, which looked like "sharp text + halo".
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Black.copy(alpha = (.55f * state.hazeScrim * 2f).coerceIn(0f, 1f)),
                                    .70f to Color.Black.copy(alpha = (.38f * state.hazeScrim * 2f).coerceIn(0f, 1f)),
                                    1f to Color.Transparent
                                )
                            )
                    )
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = statusBarDp.dp)
                            .height(64.dp)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircleButton(CircleKind.Back, onBack, Modifier.size(44.dp))
                        Spacer(Modifier.width(10.dp))
                        Box(Modifier.size(34.dp).clip(RoundedCornerShape(8.dp))) {
                            CoverImage(coverUrl, current.id, Modifier.fillMaxSize())
                        }
                        Spacer(Modifier.width(10.dp))
                        Row(
                            Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Txt(
                                current.name,
                                AS.rowTitle().copy(fontSize = 14.sp),
                                Modifier.weight(1f, fill = false),
                                maxLines = 1
                            )
                            if (current.id in state.heartRecommendedIds) {
                                Spacer(Modifier.width(6.dp))
                                Txt(
                                    "心动推荐",
                                    AS.caption().copy(fontSize = 10.sp, color = AS.Blue),
                                    maxLines = 1
                                )
                            }
                        }
                        PlayPauseButton(playing, ::togglePlay, size = 32.dp, filled = true)
                    }
                }
            } else {
                Row(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .graphicsLayer { alpha = stickyAlpha }
                        .background(AS.Card)
                        .height(64.dp + statusBarDp.dp)
                        .padding(top = statusBarDp.dp)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircleButton(CircleKind.Back, onBack, Modifier.size(44.dp))
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.size(34.dp).clip(RoundedCornerShape(8.dp))) {
                        CoverImage(coverUrl, current.id, Modifier.fillMaxSize())
                    }
                    Spacer(Modifier.width(10.dp))
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Txt(
                            current.name,
                            AS.rowTitle().copy(fontSize = 14.sp),
                            Modifier.weight(1f, fill = false),
                            maxLines = 1
                        )
                        if (current.id in state.heartRecommendedIds) {
                            Spacer(Modifier.width(6.dp))
                            Txt(
                                "心动推荐",
                                AS.caption().copy(fontSize = 10.sp, color = AS.Blue),
                                maxLines = 1
                            )
                        }
                    }
                    PlayPauseButton(playing, ::togglePlay, size = 32.dp, filled = true)
                }
            }
        }

        if (artistPickerOpen) {
            ArtistChoiceDialog(
                artists = artistOptions,
                onDismiss = { artistPickerOpen = false },
                onPick = { artist ->
                    artistPickerOpen = false
                    onOpenArtist(artist.id, artist.name)
                }
            )
        }
    }
}


/**
 * The lyric row is the only part of the detail page that changes with playback
 * progress, so it reads `state.positionMs` **inside** this composable: otherwise every
 * progress tick would recompose the whole page (hero art, header, comments…).
 */
@Composable
private fun DetailLyricCards(
    current: Song,
    lines: List<LyricLine>,
    cardPalette: List<Color>,
    isCurrent: Boolean,
    onSeek: (Long) -> Unit,
    onLongPress: () -> Unit
) {
    val state = MusicServices.state
    LyricCards(
        lines = lines,
        positionMs = state.positionMs,
        wordByWord = state.wordByWord,
        playing = state.playing && isCurrent,
        // QQ 上游只有行级 LRC：这里默认给它合成逐字（用户要求，不额外加开关）。
        synthWords = state.lyricSynthWords || current.platform == com.kyant.backdrop.catalog.appstore.music.MusicPlatform.QQMusic,
        keepSung = state.lyricKeepSung,
        showTranslation = state.showTranslation,
        glow = state.lyricGlow,
        fontSp = state.lyricFont,
        translationSp = state.translationFont,
        palette = cardPalette,
        songSeed = current.id,
        flow = MotionPolicy.lyricCardFlows(state.lyricFlow, state.motionReduced),
        onSeek = onSeek,
        onLongPress = onLongPress,
        modifier = Modifier.padding(start = 16.dp)
    )
}

@Composable
private fun ArtistChoiceDialog(
    artists: List<ArtistBrief>,
    onDismiss: () -> Unit,
    onPick: (ArtistBrief) -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .width(300.dp)
                .clip(RoundedCornerShape(AS.CardRadius))
                .background(AS.CardElevated)
                .padding(vertical = 8.dp)
        ) {
            Txt(
                "选择艺术家",
                AS.rowTitle().copy(fontSize = 17.sp),
                Modifier.padding(start = 18.dp, top = 10.dp, bottom = 8.dp)
            )
            artists.forEach { artist ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .tap { onPick(artist) }
                        .padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Txt(artist.name, AS.body(), Modifier.weight(1f), maxLines = 1)
                    ChevronRight(size = 12.dp)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/**
 * Fixed four-cell stats row under the cover: 风格 / 红心 / 评论 / 专辑曲目.
 * Counts come from Netease; when a song has no such data (new uploads report 0 or
 * omit the field) the cell shows "-" rather than a number that contradicts the
 * empty comment section below.
 */
@Composable
/**
 * 详情页来源平台行（M5/T16）。
 *
 * 单平台：只显示一个静态标签，就是这首歌的来源；
 * 多平台：显示可切换胶囊，同一时刻只展示一个平台（用户明确要求）。
 */
private fun PlatformSourceRow(
    platforms: List<com.kyant.backdrop.catalog.appstore.music.MusicPlatform>,
    selected: com.kyant.backdrop.catalog.appstore.music.MusicPlatform,
    onSelect: (com.kyant.backdrop.catalog.appstore.music.MusicPlatform) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        platforms.forEach { platform ->
            val active = platform == selected
            Box(
                Modifier
                    .padding(horizontal = 4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (active) Color(platform.argb) else AS.Card)
                    .then(if (platforms.size > 1) Modifier.tap { onSelect(platform) } else Modifier)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Txt(
                    platform.shortLabel,
                    AS.caption().copy(
                        fontSize = 11.sp,
                        color = if (active) Color.White else AS.Text3
                    ),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun SongStatsRow(song: Song, social: SongSocial?, commentTotal: Int?) {
    val likeCount = social?.takeIf { it.hasLike }?.likeCount ?: 0
    val likeText = when {
        likeCount > 0 -> formatCount(likeCount)
        song.favoriteCount > 0 -> formatCount(song.favoriteCount)
        else -> "-"
    }
    val commentText = commentTotal?.takeIf { it > 0 }?.let { formatCount(it) } ?: "-"
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StatCell("风格", song.genre, Modifier.weight(1f))
        DividerV()
        StatCell("红心", likeText, Modifier.weight(1f))
        DividerV()
        StatCell("评论", commentText, Modifier.weight(1f))
        DividerV()
        StatCell("专辑曲目", "第 ${song.trackNo} 首", Modifier.weight(1f))
    }
}

@Composable
private fun StatCell(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier.height(88.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Txt(label.uppercase(), AS.caption().copy(fontSize = 10.sp), maxLines = 1)
        Spacer(Modifier.height(10.dp))
        Txt(value, AS.body().copy(fontSize = 19.sp), maxLines = 1)
    }
}

@Composable
private fun DividerV() {
    Box(Modifier.width(1.dp).height(52.dp).background(AS.Separator))
}

@Composable
private fun CommentCard(comment: CommentItem, onOpen: () -> Unit) {
    var truncated by remember { mutableStateOf(false) }
    Column(
        Modifier
            .width(300.dp)
            .height(178.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(AS.Card)
            .tap { if (truncated) onOpen() }
            .padding(18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RemoteAvatar(
                url = comment.avatarUrl,
                seed = comment.user.hashCode().toLong(),
                modifier = Modifier.size(28.dp)
            )
            Spacer(Modifier.width(10.dp))
            Txt(comment.user, AS.rowTitle().copy(fontSize = 15.sp), Modifier.weight(1f), maxLines = 1)
            Txt(comment.time.ifBlank { "热门评论" }, AS.caption())
        }
        Spacer(Modifier.height(12.dp))
        BasicText(
            text = comment.content,
            style = AS.body().copy(fontSize = 15.sp, lineHeight = 21.sp),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { truncated = it.hasVisualOverflow }
        )
        Spacer(Modifier.weight(1f))
        Txt("♡ ${formatCount(comment.liked)}", AS.caption().copy(color = AS.Text3))
    }
}
