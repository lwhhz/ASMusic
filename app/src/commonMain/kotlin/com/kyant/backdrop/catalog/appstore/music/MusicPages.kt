package com.kyant.backdrop.catalog.appstore.music

import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.border
import com.kyant.backdrop.effects.blur as glassBlur
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import com.kyant.backdrop.catalog.appstore.AS
import com.kyant.backdrop.catalog.appstore.AvatarArt
import com.kyant.backdrop.catalog.appstore.ChipRow
import com.kyant.backdrop.catalog.appstore.LargeHeader
import com.kyant.backdrop.catalog.appstore.SectionHeader
import com.kyant.backdrop.catalog.appstore.ToolbarAction
import com.kyant.backdrop.catalog.appstore.Txt
import com.kyant.backdrop.catalog.appstore.tap

private val BottomSpace @Composable get() = LocalDockClearance.current

internal fun <T> orderPlaylistEntries(entries: List<T>, order: List<String>, keyOf: (T) -> String): List<T> {
    val indices = order.withIndex().associate { it.value to it.index }
    return entries.sortedBy { indices[keyOf(it)] ?: Int.MAX_VALUE }
}

@Composable
internal fun PlaylistOrderAction(label: String, onClick: () -> Unit) {
    ToolbarAction(label, onClick)
}

@Composable
internal fun PlaylistOrderHandle(
    itemKey: String,
    label: String,
    order: List<String>,
    rowHeight: Int,
    onMove: (List<String>) -> Unit
) {
    if (order.size < 2) return
    val latestOrder by rememberUpdatedState(order)
    val latestMove by rememberUpdatedState(onMove)
    fun moved(items: List<String>, from: Int, to: Int) = items.toMutableList().apply { add(to, removeAt(from)) }
    val index = order.indexOf(itemKey)
    Box(
        Modifier.size(44.dp)
            .semantics {
                contentDescription = "调整${label}的顺序"
                customActions = buildList {
                    if (index > 0) add(CustomAccessibilityAction("上移") { onMove(moved(order, index, index - 1)); true })
                    if (index in 0 until order.lastIndex) add(CustomAccessibilityAction("下移") { onMove(moved(order, index, index + 1)); true })
                }
            }
            .pointerInput(itemKey, rowHeight) {
                var distance = 0f
                var working = emptyList<String>()
                detectDragGesturesAfterLongPress(onDragStart = { distance = 0f; working = latestOrder }) { change, amount ->
                    change.consume()
                    distance += amount.y
                    val from = working.indexOf(itemKey)
                    if (from >= 0) {
                        val rowPx = rowHeight.dp.toPx()
                        val to = (from + (distance / rowPx).roundToInt()).coerceIn(0, working.lastIndex)
                        if (to != from) {
                            working = moved(working, from, to)
                            latestMove(working)
                            distance -= (to - from) * rowPx
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) { Txt("≡", AS.rowTitle().copy(color = AS.Text2), Modifier.clearAndSetSemantics {}) }
}

// ---------------------------------------------------------------------------
// Today — first card shows the cover of the first daily-recommendation song.
// Card count is data driven and configurable through the picker sheet.
// ---------------------------------------------------------------------------

@Composable
fun TodayPage(
    scrollState: ScrollState,
    onOpenPlaylist: (Long) -> Unit,
    onOpenSong: (Long) -> Unit,
    onAvatar: () -> Unit,
    onEditCards: () -> Unit,
    backdrop: com.kyant.backdrop.Backdrop? = null,
    modifier: Modifier = Modifier
) {
    val state = MusicServices.state
    val bridge = MusicServices.bridge
    // 心动池：与首页卡片共用，不在播放时插队，只在卡片里播放整池。
    var heartPool by remember { mutableStateOf<List<Song>>(emptyList()) }
    LaunchedEffect(state.loggedIn) {
        heartPool = runCatching { bridge.heartPoolSongs() }.getOrDefault(emptyList())
    }
    var cards by remember { mutableStateOf(emptyList<Playlist>()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var retryTick by remember { mutableStateOf(0) }

    LaunchedEffect(state.todayKinds, state.loggedIn, retryTick) {
        loading = true
        loadError = null
        if (!state.loggedIn) {
            cards = emptyList()
        } else {
            val fetched = runCatching { bridge.todayCards() }
            cards = fetched.getOrElse { emptyList() }
            loadError = fetched.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
                ?: if (cards.isEmpty()) "加载失败，请检查网络后重试" else null
        }
        loading = false
    }

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(bottom = BottomSpace)
    ) {
        LargeHeader("今天", onAvatar)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = AS.PagePad),
            horizontalArrangement = Arrangement.End
        ) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(AS.Card)
                    .tap(onEditCards)
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) { Txt("自定义卡片", AS.caption().copy(color = AS.Blue)) }
        }
        Spacer(Modifier.height(12.dp))
        Column(
            Modifier.padding(horizontal = AS.PagePad),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            if (heartPool.isNotEmpty()) {
                HeartModeCard(
                    pool = heartPool,
                    backdrop = backdrop,
                    onPlay = {
                        bridge.enterHeartMode(true)
                        bridge.showToast("心动模式已开启")
                    }
                )
            }
            if (cards.isEmpty()) {
                when {
                    !state.loggedIn -> LoadErrorState(
                        title = "尚未登录",
                        message = "登录网易云后同步每日推荐与个人歌单"
                    )
                    loading -> Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                        Txt("正在加载…", AS.subtitle())
                    }
                    else -> LoadErrorState(
                        title = "加载失败",
                        message = loadError ?: "请检查网络后重试",
                        onRetry = { retryTick++ }
                    )
                }
            }
            cards.forEachIndexed { index, playlist ->
                PlaylistCard(
                    playlist,
                    isFirst = index == 0,
                    onClick = { onOpenPlaylist(playlist.id) },
                    onPlay = {
                        playlist.songs.firstOrNull()?.let { song ->
                            bridge.playFrom(playlist.songs, song)
                            bridge.showToast("正在播放 ${song.name}")
                        }
                    }
                )
            }
        }
    }
}


/** 列表/搜索失败时的统一错误态，不再回落到演示数据。 */
@Composable
fun LoadErrorState(
    title: String,
    message: String,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = AS.PagePad, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Txt(title, AS.sectionTitle())
        Spacer(Modifier.height(8.dp))
        Txt(message, AS.subtitle())
        if (onRetry != null) {
            Spacer(Modifier.height(16.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(AS.Blue)
                    .tap(onRetry)
                    .padding(horizontal = 20.dp, vertical = 9.dp)
            ) {
                Txt("重试", AS.body().copy(fontSize = 14.sp, color = Color.White))
            }
        }
    }
}

/**
 * 纯 Compose 实现的玻璃材质（不采样背景，避免平台层 backdrop 在本机崩溃）：
 * 顶部高光渐变 + 内描边 + 外投影 + 底部暗边，接近 iOS 磨砂玻璃的观感。
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(AS.CardRadius),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    blurredContent: (@Composable BoxScope.() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier
            .shadow(
                elevation = 20.dp,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = .35f),
                spotColor = Color.Black.copy(alpha = .45f)
            )
            .clip(shape)
    ) {
        // 模糊层铺满整个表面（不受 contentPadding 影响），否则只有文字区被模糊。
        if (blurredContent != null) {
            Box(
                Modifier
                    .matchParentSize()
                    .blur(26.dp, edgeTreatment = BlurredEdgeTreatment.Rectangle)
            ) { blurredContent() }
            Box(Modifier.matchParentSize().background(Color(0x52000000)))
        }
        // 表层玻璃：高光渐变 + 内暗 + 描边，全部铺满
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0.00f to Color.White.copy(alpha = .26f),
                        0.45f to Color.White.copy(alpha = .14f),
                        1.00f to Color.White.copy(alpha = .08f)
                    )
                )
        )
        Box(Modifier.matchParentSize().background(Color(0x1A000000)))
        Box(
            Modifier
                .matchParentSize()
                .border(
                    width = 0.9.dp,
                    brush = Brush.verticalGradient(
                        0.0f to Color.White.copy(alpha = .55f),
                        0.5f to Color.White.copy(alpha = .18f),
                        1.0f to Color.Black.copy(alpha = .22f)
                    ),
                    shape = shape
                )
        )
        Box(Modifier.padding(contentPadding)) { content() }
    }
}

/**
 * 首页「心动模式」卡片：封面取心动池第一首，标题固定为「心动模式」。
 * 点击播放整个心动池，不改变当前播放队列。
 */
@Composable
private fun HeartModeCard(
    pool: List<Song>,
    backdrop: com.kyant.backdrop.Backdrop?,
    onPlay: () -> Unit
) {
    val bridge = MusicServices.bridge
    val state = MusicServices.state
    val first = pool.firstOrNull() ?: return

    Box(
        Modifier
            .fillMaxWidth()
            .height(220.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(AS.Card)
            .tap(onPlay)
    ) {
        CoverImage(first.coverUrl, first.id, Modifier.fillMaxSize())
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.00f to Color.Transparent,
                        0.55f to Color.Transparent,
                        0.82f to Color(0x59000000),
                        1.00f to Color(0xE6000000)
                    )
                )
        )
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = 20.dp, end = 84.dp, bottom = 18.dp)
        ) {
            Txt("HEART MODE", AS.eyebrow().copy(color = Color.White.copy(.82f)))
            Spacer(Modifier.height(6.dp))
            MarqueeText("心动模式", AS.cardTitle().copy(fontSize = 24.sp, color = Color.White))
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(18.dp)) {
            PlayPauseButton(false, onPlay, size = 44.dp, filled = true)
        }

    }
}

// ---------------------------------------------------------------------------
// New releases (formerly Games)
// ---------------------------------------------------------------------------

@Composable
fun NewReleasesPage(
    scrollState: LazyListState,
    onOpenPlaylist: (Long) -> Unit,
    onOpenAlbum: (Long) -> Unit,
    onOpenSong: (List<Song>, Song) -> Unit,
    onAvatar: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state = MusicServices.state
    val bridge = MusicServices.bridge
    var releases by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var albums by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var charts by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var retryTick by remember { mutableStateOf(0) }

    LaunchedEffect(state.loggedIn, retryTick) {
        loading = true
        loadError = null
        val fetched = runCatching {
            val r = bridge.newReleases()
            val a = bridge.newAlbums()
            val c = bridge.toplists()
            Triple(r, a, c)
        }
        val triple = fetched.getOrNull()
        releases = triple?.first ?: emptyList()
        albums = triple?.second ?: emptyList()
        charts = triple?.third ?: emptyList()
        loadError = fetched.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
            ?: if (releases.isEmpty() && albums.isEmpty() && charts.isEmpty()) {
                "加载失败，请检查网络后重试"
            } else null
        loading = false
    }
    // 大卡展示最新专辑；专辑没有预载歌曲，点击直接进专辑页。
    val showcase = albums.ifEmpty { releases }

    val allSongs = releases.flatMap { it.songs }.distinctBy { it.id }

    // Lazy: only the visible rows compose, so chart covers no longer all decode at once.
    LazyColumn(
        state = scrollState,
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = BottomSpace)
    ) {
        item(key = "header") {
            Column {
                LargeHeader("最新专辑", onAvatar)
                Spacer(Modifier.height(6.dp))
            }
        }
        if (showcase.isEmpty() && allSongs.isEmpty()) {
            item(key = "empty") {
                if (loading) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                        Txt("正在加载…", AS.subtitle())
                    }
                } else {
                    LoadErrorState(
                        title = if (loadError != null) "加载失败" else "暂无新歌",
                        message = loadError ?: "稍后再来看看",
                        onRetry = { retryTick++ }
                    )
                }
            }
        }
        if (showcase.isNotEmpty()) item(key = "slides") {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val slideWidth = maxWidth - 40.dp
                Row(
                    Modifier
                        .padding(start = AS.PagePad)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    showcase.forEach { playlist ->
                        Column(Modifier.width(slideWidth)) {
                            ReleaseSlide(
                                playlist,
                                onClick = {
                                    if (playlist.songs.isEmpty()) onOpenAlbum(playlist.id)
                                    else onOpenPlaylist(playlist.id)
                                },
                                onPlay = {
                                    val song = playlist.songs.firstOrNull()
                                    if (song != null) {
                                        bridge.playFrom(playlist.songs, song)
                                        bridge.showToast("正在播放 ${song.name}")
                                    } else {
                                        onOpenAlbum(playlist.id)
                                    }
                                }
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(AS.SectionGap))
        }
        if (allSongs.isNotEmpty()) {
            item(key = "latest-header") {
                Column {
                    SectionHeader(
                        "最新单曲",
                        "刚刚上架的新声音",
                        Modifier.padding(horizontal = AS.PagePad)
                    )
                    Spacer(Modifier.height(12.dp))
                }
            }
            items(allSongs.take(10), key = { it.id }, contentType = { "song-row" }) { song ->
                Box(Modifier.padding(horizontal = AS.PagePad)) {
                    SongRow(
                        song,
                        playing = state.currentSong?.id == song.id && state.playing,
                        onOpen = { onOpenSong(allSongs, song) },
                        onPlay = { bridge.toggleSong(allSongs, song) }
                    )
                }
            }
        }
        if (charts.isNotEmpty()) {
            item(key = "charts-header") {
                Column {
                    Spacer(Modifier.height(28.dp))
                    SectionHeader(
                        "排行榜",
                        "网易云全部榜单",
                        Modifier.padding(horizontal = AS.PagePad)
                    )
                    Spacer(Modifier.height(14.dp))
                }
            }
            items(charts.chunked(3), key = { row -> row.firstOrNull()?.id ?: 0L }, contentType = { "chart-row" }) { row ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = AS.PagePad, end = AS.PagePad, bottom = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    row.forEach { chart ->
                        Column(
                            Modifier
                                .weight(1f)
                                .tap { onOpenPlaylist(chart.id) }
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(14.dp))
                            ) {
                                CoverImage(chart.coverUrl, chart.id, Modifier.fillMaxSize(), requestEdge = 256)
                            }
                            Spacer(Modifier.height(8.dp))
                            Txt(chart.name, AS.rowTitle().copy(fontSize = 13.sp), maxLines = 2)
                            Spacer(Modifier.height(2.dp))
                            Txt(chart.subtitle, AS.caption().copy(fontSize = 11.sp), maxLines = 1)
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// My playlists (formerly Apps)
// ---------------------------------------------------------------------------

@Composable
fun MyPlaylistsPage(
    scrollState: ScrollState,
    onOpenPlaylist: (Long) -> Unit,
    onOpenSong: (List<Song>, Song) -> Unit,
    onAvatar: () -> Unit,
    onOpenLocalPlaylist: (String) -> Unit = {},
    onOpenLocalMusic: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    onOpenDownloads: (() -> Unit)? = null,
    onOpenAccounts: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null
) {
    val state = MusicServices.state
    val bridge = MusicServices.bridge
    var lists by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    var profile by remember { mutableStateOf<UserProfile?>(null) }
    var profileError by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var retryTick by remember { mutableStateOf(0) }
    var localLists by remember { mutableStateOf<List<LocalPlaylist>>(emptyList()) }
    var createLocalOpen by remember { mutableStateOf(false) }
    var localDraft by remember { mutableStateOf("") }
    val localScope = rememberCoroutineScope()

    LaunchedEffect(state.loggedIn, retryTick) {
        loading = true
        loadError = null
        if (!state.loggedIn) {
            lists = emptyList()
            profile = null
            profileError = false
        } else {
            val fetched = runCatching {
                val l = bridge.personalPlaylists()
                val p = bridge.profile()
                l to p
            }
            lists = fetched.getOrNull()?.first.orEmpty()
            profile = fetched.getOrNull()?.second
            profileError = profile == null
            loadError = fetched.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
                ?: if (lists.isEmpty()) "加载失败，请检查网络后重试" else null
        }
        loading = false
    }
    var editingOrder by remember { mutableStateOf(false) }
    var orderReady by remember { mutableStateOf(false) }
    var displayOrder by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(Unit) {
        displayOrder = bridge.playlistDisplayOrder()
        orderReady = true
    }
    LaunchedEffect(state.localPlaylists) { localLists = state.localPlaylists }

    fun updateOrder(prefix: String, ordered: List<String>) {
        displayOrder = displayOrder.filterNot { it.startsWith(prefix) } + ordered
    }

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(bottom = BottomSpace)
    ) {
        LargeHeader("我的", onOpenSettings ?: onAvatar)

        Row(
            Modifier
                .padding(horizontal = AS.PagePad)
                .fillMaxWidth()
                .clip(RoundedCornerShape(AS.CardRadius))
                .background(AS.Card)
                .tap {
                if (profileError) {
                    retryTick++
                } else {
                    (onOpenAccounts ?: onAvatar)()
                }
            }
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AvatarArt(size = 54.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Txt(
                    profile?.nickname
                        ?: state.nickname
                        ?: if (state.loggedIn) "网易云用户" else "未链接账号",
                    AS.rowTitle().copy(fontSize = 18.sp)
                )
                Txt(
                    when {
                        profileError -> "资料加载失败，点击卡片重试"
                        state.loggedIn -> "已链接网易云音乐"
                        else -> "链接网易云账号以同步歌单"
                    },
                    AS.subtitle().copy(
                        fontSize = 13.sp,
                        color = if (profileError) AS.Blue else AS.Text2
                    )
                )
            }
        }

        val destinations = listOfNotNull(
            onOpenAccounts?.let { "账号与登录" to it },
            onOpenSettings?.let { "设置" to it },
            onOpenLocalMusic?.let { "本地音乐" to it },
            onOpenDownloads?.let { "已下载" to it }
        )
        if (destinations.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Column(
                Modifier.padding(horizontal = AS.PagePad).fillMaxWidth()
                    .clip(RoundedCornerShape(AS.CardRadius)).background(AS.Card)
            ) {
                destinations.forEachIndexed { index, (label, open) ->
                    if (index > 0) Spacer(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(1.dp).background(AS.Separator))
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).tap(open)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Txt(label, AS.rowTitle(), Modifier.weight(1f))
                        androidx.compose.foundation.Image(
                            Iconoir.arrowRight, contentDescription = null, modifier = Modifier.size(18.dp),
                            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(AS.Text2)
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(26.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = AS.PagePad), verticalAlignment = Alignment.CenterVertically) {
            SectionHeader("我的歌单", null)
            Spacer(Modifier.weight(1f))
            if (orderReady) PlaylistOrderAction(if (editingOrder) "完成" else "排序") {
                if (editingOrder) {
                    val savedOrder = displayOrder
                    localScope.launch {
                        if (!bridge.savePlaylistDisplayOrder(savedOrder)) bridge.showToast("歌单顺序保存失败")
                    }
                }
                editingOrder = !editingOrder
            }
        }
        if (editingOrder) Txt("长按右侧手柄拖动排序", AS.caption(), Modifier.padding(horizontal = AS.PagePad))
        val groups = orderPlaylistEntries(listOf("group:netease", "group:local"), displayOrder) { it }
        groups.forEach { group ->
            key(group) {
                val local = group == "group:local"
                val title = if (local) "本地歌单" else "网易云歌单"
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = AS.PagePad).heightIn(min = 44.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Txt(title, AS.rowTitle(), Modifier.weight(1f))
                    if (editingOrder) PlaylistOrderHandle(group, title, groups, 44) { updateOrder("group:", it) }
                    else if (local) PlaylistOrderAction("新建") { createLocalOpen = true }
                }
                val entries = if (local) {
                    localLists.map { lp ->
                        ("local:" + lp.id) to Playlist(
                            id = 0L, name = lp.name, subtitle = "${lp.songs.size} 首 · 本地",
                            coverUrl = lp.coverUrl, songCount = lp.songs.size, kind = PlaylistKind.Custom
                        )
                    }
                } else {
                    lists.map { ("netease:" + it.id) to it }
                }
                val ordered = orderPlaylistEntries(entries, displayOrder) { it.first }
                val orderedKeys = ordered.map { it.first }
                Column(Modifier.padding(horizontal = AS.PagePad)) {
                    when {
                        local && ordered.isEmpty() -> Txt("点「新建」创建本地歌单", AS.subtitle())
                        !local && !state.loggedIn -> Txt("登录网易云后同步歌单", AS.subtitle())
                        !local && ordered.isEmpty() && loading -> Txt("正在加载…", AS.subtitle())
                        !local && ordered.isEmpty() && loadError != null -> LoadErrorState(
                            title = "歌单加载失败",
                            message = loadError.orEmpty(),
                            onRetry = { retryTick++ }
                        )
                        !local && ordered.isEmpty() -> Txt("暂无歌单", AS.subtitle())
                    }
                    ordered.forEach { (entryKey, playlist) ->
                        key(entryKey) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) {
                                    PlaylistTile(playlist, onClick = {
                                        if (!editingOrder) {
                                            if (local) onOpenLocalPlaylist(entryKey.removePrefix("local:"))
                                            else onOpenPlaylist(playlist.id)
                                        }
                                    })
                                }
                                if (editingOrder) PlaylistOrderHandle(entryKey, playlist.name, orderedKeys, 73) {
                                    updateOrder(if (local) "local:" else "netease:", it)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }

        if (createLocalOpen) {
            androidx.compose.ui.window.Dialog(onDismissRequest = { createLocalOpen = false }) {
                Column(Modifier.clip(RoundedCornerShape(AS.CardRadius)).background(AS.Card).padding(20.dp)) {
                    Txt("新建本地歌单", AS.rowTitle().copy(fontSize = 16.sp))
                    Spacer(Modifier.height(12.dp))
                    androidx.compose.foundation.text.BasicTextField(
                        value = localDraft,
                        onValueChange = { localDraft = it },
                        singleLine = true,
                        textStyle = AS.body().copy(fontSize = 15.sp),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(AS.Blue),
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .background(AS.CardElevated).padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                        Box(
                            Modifier.clip(RoundedCornerShape(12.dp)).background(AS.CardElevated)
                                .tap { createLocalOpen = false }.padding(horizontal = 18.dp, vertical = 10.dp)
                        ) { Txt("取消", AS.body().copy(fontSize = 14.sp)) }
                        Box(
                            Modifier.clip(RoundedCornerShape(12.dp)).background(AS.Blue)
                                .tap {
                                    val name = localDraft.trim()
                                    createLocalOpen = false
                                    localDraft = ""
                                    if (name.isBlank()) return@tap
                                    localScope.launch {
                                        bridge.createLocalPlaylist(name)
                                        localLists = bridge.localPlaylists()
                                    }
                                }.padding(horizontal = 18.dp, vertical = 10.dp)
                        ) { Txt("创建", AS.body().copy(fontSize = 14.sp, color = Color.White)) }
                    }
                }
            }
        }

        Spacer(Modifier.height(26.dp))
        SectionHeader("最近播放", null, Modifier.padding(horizontal = AS.PagePad))
        Spacer(Modifier.height(12.dp))
        Column(Modifier.padding(horizontal = AS.PagePad)) {
            val recent = state.recentSongs
            if (recent.isEmpty()) {
                Txt("在本应用播放过的歌曲会记录在这里", AS.subtitle())
            } else {
                recent.take(8).forEach { song ->
                    SongRow(
                        song,
                        playing = state.currentSong?.id == song.id && state.playing,
                        onOpen = { onOpenSong(recent, song) },
                        onPlay = { bridge.toggleSong(recent, song) }
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Listening stats (formerly Arcade) — iOS-style grouped layout, rebuilt.
// ---------------------------------------------------------------------------

@Composable
fun StatsPage(
    scrollState: ScrollState,
    onAvatar: () -> Unit,
    onEditGoal: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state = MusicServices.state
    val bridge = MusicServices.bridge
    // Start from an honest empty local profile instead of demo numbers.
    var stats by remember {
        mutableStateOf(
            PlayStats(0, 0, 0, 0, emptyList(), emptyList(), List(24) { 0 }, local = true)
        )
    }

    LaunchedEffect(state.loggedIn) {
        stats = runCatching { bridge.stats() }.getOrElse {
            PlayStats(0, 0, 0, 0, emptyList(), emptyList(), List(24) { 0 }, local = true)
        }
    }

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(bottom = BottomSpace)
    ) {
        // LargeHeader already applies the page padding, so the body is inset on its own
        // to keep the title aligned with the other tabs.
        LargeHeader("听歌统计", onAvatar)

        Column(
            Modifier.padding(horizontal = AS.PagePad),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Txt(
                stats.note.ifBlank {
                    if (stats.local) "本机统计 · 仅统计在本应用内的播放" else "数据来自网易云账号"
                },
                AS.caption().copy(fontSize = 12.sp),
                Modifier.padding(top = 2.dp)
            )

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard(
                    if (stats.local) "总播放" else "本周播放",
                    formatCount(stats.totalPlays), "次", Modifier.weight(1f)
                )
                StatCard("今日", "${stats.todayMinutes}", "分钟", Modifier.weight(1f))
                StatCard("连续", "${stats.streakDays}", "天", Modifier.weight(1f))
            }

            GroupCard("本周概览") {
                val target = state.weekGoalMinutes.coerceAtLeast(1)
                val pct = (stats.weekMinutes.toFloat() / target).coerceIn(0f, 1f)
                val animatedPct by animateFloatAsState(pct, tween(820), label = "week-progress")
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    Txt("${stats.weekMinutes}", AS.largeTitle().copy(fontSize = 40.sp))
                    Spacer(Modifier.width(8.dp))
                    Txt("分钟 · 本机播放时长", AS.subtitle(), Modifier.padding(bottom = 8.dp))
                }
                Spacer(Modifier.height(14.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(AS.CardElevated)
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(animatedPct)
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(AS.Blue)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth().tap(onEditGoal),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Txt(
                        "目标 $target 分钟 · 已完成 ${(pct * 100).toInt()}%",
                        AS.caption(),
                        Modifier.weight(1f)
                    )
                    Txt("修改目标", AS.caption().copy(color = AS.Blue))
                }
            }

            GroupCard("听歌时段") {
                BarChart(stats.hourly, AS.Blue, Modifier.fillMaxWidth().height(120.dp))
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    listOf("00:00", "06:00", "12:00", "18:00", "24:00").forEach {
                        Txt(it, AS.caption().copy(fontSize = 10.sp))
                    }
                }
            }

            GroupCard("最常听的歌曲") {
                if (stats.topSongs.isEmpty()) {
                    Txt("播放几首歌后这里会生成你的榜单", AS.subtitle())
                } else {
                    val max = stats.topSongs.maxOfOrNull { it.plays } ?: 1
                    stats.topSongs.forEachIndexed { i, s ->
                        RankRow(i + 1, s.name, s.artist, s.plays, max)
                    }
                }
            }

            GroupCard("最常听的艺术家") {
                if (stats.topArtists.isEmpty()) {
                    Txt("还没有足够的播放记录", AS.subtitle())
                } else {
                    val max = stats.topArtists.maxOfOrNull { it.plays } ?: 1
                    stats.topArtists.forEachIndexed { i, a ->
                        RankRow(i + 1, a.name, "累计播放", a.plays, max)
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Txt(title, AS.caption().copy(fontSize = 12.sp, color = AS.Text3), Modifier.padding(start = 4.dp, bottom = 8.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(AS.CardRadius))
                .background(AS.Card)
                .padding(16.dp),
            content = content
        )
    }
}
