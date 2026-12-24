package com.kyant.backdrop.catalog.appstore.music

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.catalog.appstore.AS
import com.kyant.backdrop.catalog.appstore.ChipRow
import com.kyant.backdrop.catalog.appstore.PageToolbar
import com.kyant.backdrop.catalog.appstore.CircleButton
import com.kyant.backdrop.catalog.appstore.CircleKind
import com.kyant.backdrop.catalog.appstore.LargeHeader
import com.kyant.backdrop.catalog.appstore.SectionHeader
import com.kyant.backdrop.catalog.appstore.Txt
import com.kyant.backdrop.catalog.appstore.tap
import kotlinx.coroutines.delay

private val SearchBottomSpace @Composable get() = LocalDockClearance.current
private val SearchHotTerms = listOf("周杰伦", "陈奕迅", "民谣", "深夜", "华语流行")

/**
 * 搜索首页（一级）：只有输入框、搜索历史、热门搜索与推荐歌曲。
 *
 * 搜索结果被拆到二级页面（[MusicSearchResultsPage]）后，这里不再渲染结果，
 * 所以「搜完再按返回」会回到首页而不是直接退出 App。
 */
@Composable
fun MusicSearchHomePage(
    scrollState: ScrollState,
    query: String,
    onQuery: (String) -> Unit,
    onSubmit: (String) -> Unit,
    onAvatar: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state = MusicServices.state
    val bridge = MusicServices.bridge
    var recommended by remember { mutableStateOf<List<Song>>(emptyList()) }
    var clearConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(state.loggedIn) {
        recommended = runCatching { bridge.dailySongs() }.getOrDefault(emptyList())
    }

    Column(
        modifier.fillMaxSize().verticalScroll(scrollState).padding(bottom = SearchBottomSpace)
    ) {
        LargeHeader("搜索", onAvatar)
        SearchHomeField(
            query = query,
            onQuery = onQuery,
            onSubmit = { if (query.isNotBlank()) onSubmit(query.trim()) },
            modifier = Modifier.padding(horizontal = AS.PagePad)
        )
        Spacer(Modifier.height(16.dp))

        if (query.isNotBlank()) {
            Row(
                Modifier
                    .padding(horizontal = AS.PagePad)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(AS.Card)
                    .tap { onSubmit(query.trim()) }
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Txt(
                    "搜索「" + query.trim() + "」",
                    AS.body().copy(fontSize = 15.sp),
                    Modifier.weight(1f),
                    maxLines = 1
                )
                Txt("回车搜索", AS.caption().copy(color = AS.Text3))
            }
            Spacer(Modifier.height(22.dp))
        }

        val history = bridge.searchHistory()
        if (history.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = AS.PagePad),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionHeader("搜索历史", null)
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .tap { clearConfirm = true }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) { Txt("清空", AS.caption().copy(color = AS.Blue)) }
            }
            Spacer(Modifier.height(8.dp))
            Column(Modifier.padding(horizontal = AS.PagePad)) {
                history.forEach { keyword ->
                    Row(
                        Modifier.fillMaxWidth().height(AS.SingleLineRow).tap { onSubmit(keyword) },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        androidx.compose.foundation.Image(
                            imageVector = Iconoir.tabSearch,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(AS.Text3)
                        )
                        Spacer(Modifier.width(10.dp))
                        Txt(keyword, AS.body().copy(fontSize = 15.sp), Modifier.weight(1f), maxLines = 1)
                        Box(
                            Modifier.size(AS.TouchTarget).tap { bridge.removeSearchHistory(keyword) },
                            contentAlignment = Alignment.Center
                        ) {
                            androidx.compose.foundation.Image(
                                imageVector = Iconoir.close,
                                contentDescription = "删除",
                                modifier = Modifier.size(13.dp),
                                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(AS.Text3)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(26.dp))
        }

        if (clearConfirm) {
            androidx.compose.ui.window.Dialog(onDismissRequest = { clearConfirm = false }) {
                Column(
                    Modifier.clip(RoundedCornerShape(AS.CardRadius)).background(AS.Card).padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Txt("清空搜索历史？", AS.rowTitle().copy(fontSize = 16.sp))
                    Spacer(Modifier.height(8.dp))
                    Txt("将删除全部 " + history.size + " 条记录", AS.subtitle())
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            Modifier.clip(RoundedCornerShape(12.dp)).background(AS.CardElevated)
                                .tap { clearConfirm = false }
                                .padding(horizontal = 18.dp, vertical = 10.dp)
                        ) { Txt("取消", AS.body().copy(fontSize = 14.sp)) }
                        Box(
                            Modifier.clip(RoundedCornerShape(12.dp)).background(AS.Blue)
                                .tap { bridge.clearSearchHistory(); clearConfirm = false }
                                .padding(horizontal = 18.dp, vertical = 10.dp)
                        ) { Txt("清空", AS.body().copy(fontSize = 14.sp, color = Color.White)) }
                    }
                }
            }
        }

        SectionHeader("热门搜索", null, Modifier.padding(horizontal = AS.PagePad))
        Spacer(Modifier.height(12.dp))
        ChipRow(
            SearchHotTerms, null, { index -> if (index != null) onSubmit(SearchHotTerms[index]) },
            Modifier.padding(horizontal = AS.PagePad)
        )
        Spacer(Modifier.height(26.dp))
        SectionHeader("推荐歌曲", null, Modifier.padding(horizontal = AS.PagePad))
        Spacer(Modifier.height(12.dp))
        Column(Modifier.padding(horizontal = AS.PagePad)) {
            val picks = recommended.take(6)
            if (picks.isEmpty()) {
                Txt("登录网易云后这里会出现为你推荐的歌曲", AS.subtitle())
            } else {
                picks.forEach { song ->
                    SongRow(
                        song,
                        playing = state.currentSong?.id == song.id && state.playing,
                        onOpen = { onSubmit(song.name) },
                        onPlay = { bridge.toggleSong(picks, song) }
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/**
 * 搜索结果页（二级）：从搜索首页回车/点历史后 push 进来，返回键回到首页。
 */
@Composable
fun MusicSearchResultsPage(
    query: String,
    scrollState: ScrollState,
    onBack: () -> Unit,
    onOpenSong: (List<Song>, Song) -> Unit,
    onOpenPlaylist: (Long) -> Unit = {},
    onOpenPlatformAlbum: (MusicPlatform, String) -> Unit = { _, _ -> },
    onOpenPlatformArtist: (MusicPlatform, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val state = MusicServices.state
    val bridge = MusicServices.bridge
    var results by remember(query) { mutableStateOf(SearchResults()) }
    var loading by remember(query) { mutableStateOf(true) }
    var errorMessage by remember(query) { mutableStateOf<String?>(null) }
    var retryTick by remember(query) { mutableStateOf(0) }
    var resultTab by rememberSaveable { mutableStateOf(0) }

    LaunchedEffect(query, retryTick) {
        loading = true
        errorMessage = null
        if (query.isBlank()) {
            results = SearchResults()
        } else {
            val fetched = runCatching { bridge.searchMulti(query) }
            results = fetched.getOrElse { SearchResults() }
            errorMessage = fetched.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
                ?: results.platformErrors.joinToString("；") { it.message }.takeIf { it.isNotBlank() }
        }
        loading = false
        // 记录时机（S2）：查询稳定 800ms 且结果非空才写入历史。
        if (query.isNotBlank() && !results.isEmpty) {
            delay(800)
            bridge.addSearchHistory(query.trim())
        }
    }

    Column(
        modifier.fillMaxSize().verticalScroll(scrollState).padding(bottom = SearchBottomSpace)
    ) {
        PageToolbar("搜索结果", onBack)
        // 点查询条 = 返回首页继续编辑（首页保留这次输入）。
        Row(
            Modifier
                .padding(horizontal = AS.PagePad)
                .fillMaxWidth()
                .height(36.dp) // iOS26: 搜索框 36pt
                .clip(RoundedCornerShape(AS.ControlRadius))
                .background(AS.Card)
                .tap(onBack)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            androidx.compose.foundation.Image(
                imageVector = Iconoir.tabSearch,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(AS.Text2)
            )
            Spacer(Modifier.width(10.dp))
            Txt(query, AS.body().copy(fontSize = 16.sp), Modifier.weight(1f), maxLines = 1)
        }
        Spacer(Modifier.height(18.dp))

        if (loading && results.isEmpty) {
            Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) {
                Txt("正在搜索…", AS.subtitle())
            }
        } else if (results.isEmpty && errorMessage != null) {
            LoadErrorState(
                title = "搜索失败",
                message = errorMessage.orEmpty(),
                onRetry = { retryTick++ }
            )
        } else if (results.isEmpty) {
            Column(
                Modifier.fillMaxWidth().padding(top = 60.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Txt("没有找到结果", AS.sectionTitle())
                Spacer(Modifier.height(8.dp))
                Txt("试试其他歌曲、艺术家或专辑名", AS.subtitle())
            }
        } else {
            if (results.platformErrors.isNotEmpty()) {
                Txt(
                    "部分平台搜索失败：" + results.platformErrors.joinToString("；") { it.message },
                    AS.caption().copy(color = AS.Text2),
                    Modifier.padding(horizontal = AS.PagePad).padding(bottom = 10.dp)
                )
            }
            Row(
                Modifier.padding(horizontal = AS.PagePad),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("单曲", "专辑", "艺人").forEachIndexed { i, label ->
                    Box(
                        Modifier.clip(RoundedCornerShape(999.dp))
                            .background(if (resultTab == i) AS.Blue else AS.Card)
                            .tap { resultTab = i }
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Txt(
                            label,
                            AS.body().copy(fontSize = 14.sp, color = if (resultTab == i) Color.White else AS.Text2)
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))

            if (resultTab == 0) {
                Column(Modifier.padding(horizontal = AS.PagePad)) {
                    results.songs.forEach { song ->
                        SongRow(
                            song,
                            playing = state.currentSong?.id == song.id && state.playing,
                            onOpen = { onOpenSong(results.songs, song) },
                            onPlay = { bridge.toggleSong(results.songs, song) },
                            showSourceTag = true
                        )
                    }
                }
            }
            if (resultTab == 1) {
                if (results.albums.isEmpty()) {
                    Box(Modifier.fillMaxWidth().padding(top = 40.dp), contentAlignment = Alignment.Center) {
                        Txt("没有找到相关专辑", AS.subtitle())
                    }
                } else {
                    Column(Modifier.padding(horizontal = AS.PagePad)) {
                        results.albums.forEach { album ->
                            Row(
                                Modifier.fillMaxWidth().height(AS.ArtworkRow).tap {
                                    if (album.platform == MusicPlatform.Netease) {
                                        onOpenPlaylist(album.id)
                                    } else if (album.sourceId.isNotBlank()) {
                                        onOpenPlatformAlbum(album.platform, album.sourceId)
                                    }
                                },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(Modifier.size(48.dp).clip(RoundedCornerShape(10.dp))) {
                                    CoverImage(album.coverUrl, album.id, Modifier.fillMaxSize())
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Txt(album.name, AS.rowTitle(), maxLines = 1)
                                    Txt(album.artist, AS.subtitle().copy(fontSize = 13.sp), maxLines = 1)
                                }
                                if (album.platform != MusicPlatform.Netease) SearchPlatformTag(album.platform)
                            }
                        }
                    }
                }
            }
            if (resultTab == 2) {
                if (results.artists.isEmpty()) {
                    Box(Modifier.fillMaxWidth().padding(top = 40.dp), contentAlignment = Alignment.Center) {
                        Txt("没有找到相关艺人", AS.subtitle())
                    }
                } else {
                    Column(Modifier.padding(horizontal = AS.PagePad)) {
                        results.artists.forEach { artist ->
                            Row(
                                Modifier.fillMaxWidth().height(AS.TwoLineRow).tap {
                                    // 网易云艺人搜索结果在二级页面里没有「改 query」的意义，保持不响应；
                                    // 平台艺人直接进平台歌手页。
                                    if (artist.platform != MusicPlatform.Netease && artist.sourceId.isNotBlank()) {
                                        onOpenPlatformArtist(artist.platform, artist.sourceId)
                                    }
                                },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(Modifier.size(40.dp).clip(RoundedCornerShape(20.dp))) {
                                    CoverImage(artist.coverUrl, artist.id, Modifier.fillMaxSize())
                                }
                                Spacer(Modifier.width(12.dp))
                                Txt(artist.name, AS.rowTitle(), Modifier.weight(1f))
                                if (artist.platform != MusicPlatform.Netease) SearchPlatformTag(artist.platform)
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SearchHomeField(
    query: String,
    onQuery: (String) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(36.dp) // iOS26: 搜索框 36pt
            .clip(RoundedCornerShape(AS.ControlRadius))
            .background(AS.Card)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        androidx.compose.foundation.Image(
            imageVector = Iconoir.tabSearch,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(AS.Text2)
        )
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            value = query,
            onValueChange = onQuery,
            singleLine = true,
            textStyle = AS.body().copy(fontSize = 16.sp),
            cursorBrush = SolidColor(AS.Blue),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Txt("歌曲、艺术家、专辑", AS.body().copy(color = AS.Text3, fontSize = 16.sp), maxLines = 1)
                    }
                    inner()
                }
            }
        )
    }
}

/** 搜索结果页的平台标记。 */
@Composable
private fun SearchPlatformTag(platform: MusicPlatform) {
    Box(
        Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color(platform.argb))
            .padding(horizontal = 4.dp, vertical = 1.dp)
    ) {
        Txt(
            platform.shortLabel,
            AS.caption().copy(fontSize = 10.sp, color = Color.White.copy(alpha = .92f)),
            maxLines = 1
        )
    }
}
