package com.kyant.backdrop.catalog.appstore.music

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.catalog.appstore.AS
import com.kyant.backdrop.catalog.appstore.ChevronRight
import com.kyant.backdrop.catalog.appstore.CircleButton
import com.kyant.backdrop.catalog.appstore.CircleKind
import com.kyant.backdrop.catalog.appstore.Txt
import com.kyant.backdrop.catalog.appstore.tap

/**
 * QQ / 酷狗 的平台版专辑页（M8/T18）。
 *
 * 布局逐项对齐网易云专辑页（MusicApp.PlaylistDetailPage, isAlbum = true）：
 * 240dp 封面 / ALBUM eyebrow / 30sp 标题 / 简介胶囊 / 播放全部 / 曲目行 / 底部汇总，
 * 唯一新增的是 eyebrow 旁边的平台标记胶囊。
 */
@Composable
fun PlatformAlbumPage(
    platform: MusicPlatform,
    sourceId: String,
    lazyState: LazyListState,
    onBack: () -> Unit,
    onOpenSong: (List<Song>, Song) -> Unit,
    onOpenIntro: (String, String) -> Unit = { _, _ -> }
) {
    val state = MusicServices.state
    val bridge = MusicServices.bridge
    var album by remember(platform, sourceId) { mutableStateOf<PlatformAlbum?>(null) }
    var loading by remember(platform, sourceId) { mutableStateOf(true) }
    LaunchedEffect(platform, sourceId) {
        loading = true
        album = runCatching { bridge.albumDetail(platform, sourceId) }.getOrNull()
        loading = false
    }
    val songs = album?.songs.orEmpty()
    val subtitle = album?.let {
        (if (it.artist.isNotBlank()) it.artist + " · " else "") + "共 " + it.songs.size + " 首"
    }
    LazyColumn(
        state = lazyState,
        modifier = Modifier.fillMaxSize().background(AS.Bg),
        contentPadding = PaddingValues(bottom = 250.dp)
    ) {
        item(key = "header") {
            Column {
                Row(Modifier.fillMaxWidth().padding(16.dp)) {
                    CircleButton(CircleKind.Back, onBack)
                }
                Box(
                    Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(240.dp)
                        .clip(RoundedCornerShape(20.dp))
                ) {
                    CoverImage(album?.coverUrl, sourceId.hashCode().toLong(), Modifier.fillMaxSize())
                }
                Spacer(Modifier.height(18.dp))
                Row(
                    Modifier.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Txt("ALBUM", AS.eyebrow())
                    Spacer(Modifier.width(8.dp))
                    PlatformBadge(platform)
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Txt(
                        album?.name ?: "专辑",
                        AS.largeTitle().copy(fontSize = 30.sp),
                        Modifier.weight(1f),
                        maxLines = 2
                    )
                    if (!album?.desc.isNullOrBlank()) {
                        Spacer(Modifier.width(12.dp))
                        Box(
                            Modifier.clip(RoundedCornerShape(999.dp)).background(AS.Card)
                                .tap { onOpenIntro(album?.name ?: "专辑简介", album?.desc.orEmpty()) }
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                        ) {
                            Txt("简介", AS.caption().copy(color = AS.Blue))
                        }
                    }
                }
                Txt(
                    subtitle ?: if (loading) "正在加载…" else "共 0 首",
                    AS.subtitle(),
                    Modifier.padding(horizontal = 16.dp),
                    maxLines = 1
                )
                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(999.dp))
                        .background(AS.Blue)
                        .tap { songs.firstOrNull()?.let { bridge.playFrom(songs, it) } }
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PlayPauseButton(
                        false,
                        { songs.firstOrNull()?.let { bridge.playFrom(songs, it) } },
                        size = 22.dp,
                        filled = false
                    )
                    Spacer(Modifier.width(10.dp))
                    Txt("播放全部", AS.body().copy(fontSize = 15.sp, color = Color.White))
                }
                Spacer(Modifier.height(20.dp))
                if (!album?.publishDate.isNullOrBlank()) {
                    Txt(
                        "发行 " + album!!.publishDate,
                        AS.caption().copy(color = AS.Text3),
                        Modifier.padding(horizontal = 16.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
        if (songs.isEmpty()) {
            item(key = "empty") {
                Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
                    Txt(if (loading) "正在加载…" else "这张专辑暂时没有可播放的歌曲", AS.caption())
                }
            }
        } else {
            itemsIndexed(songs, key = { _, song -> song.id }, contentType = { _, _ -> "song-row" }) { _, song ->
                Box(Modifier.padding(horizontal = 16.dp)) {
                    SongRow(
                        song,
                        playing = state.currentSong?.id == song.id && state.playing,
                        onOpen = { onOpenSong(songs, song) },
                        onPlay = { bridge.toggleSong(songs, song) }
                    )
                }
            }
            item(key = "summary") {
                Column {
                    Spacer(Modifier.height(18.dp))
                    Txt(
                        mediaSummary(songs),
                        AS.caption().copy(color = AS.Text3),
                        Modifier.padding(horizontal = 16.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }
}

/** QQ / 酷狗 的平台版歌手页（M8/T18），布局对齐 ArtistPage。 */
@Composable
fun PlatformArtistPage(
    platform: MusicPlatform,
    sourceId: String,
    scrollState: ScrollState,
    onBack: () -> Unit,
    onOpenSong: (List<Song>, Song) -> Unit,
    onOpenIntro: (String, String) -> Unit = { _, _ -> },
    onOpenAlbum: (String) -> Unit = {}
) {
    val state = MusicServices.state
    val bridge = MusicServices.bridge
    var artist by remember(platform, sourceId) { mutableStateOf<PlatformArtist?>(null) }
    var loading by remember(platform, sourceId) { mutableStateOf(true) }
    var tab by remember(platform, sourceId) { mutableIntStateOf(0) }
    LaunchedEffect(platform, sourceId) {
        loading = true
        artist = runCatching { bridge.artistDetail(platform, sourceId) }.getOrNull()
        loading = false
    }
    val songs = artist?.hotSongs.orEmpty()
    val albums = artist?.albums.orEmpty()
    val name = artist?.name?.takeIf { it.isNotBlank() } ?: "艺术家"
    val bio = artist?.desc?.takeIf { it.isNotBlank() } ?: artist?.brief?.takeIf { it.isNotBlank() }
    Column(
        Modifier.fillMaxSize().background(AS.Bg).verticalScroll(scrollState).padding(bottom = 250.dp)
    ) {
        Row(Modifier.fillMaxWidth().padding(16.dp)) {
            CircleButton(CircleKind.Back, onBack)
        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(Modifier.size(168.dp).clip(CircleShape).background(AS.Card)) {
                CoverImage(artist?.avatarUrl, sourceId.hashCode().toLong(), Modifier.fillMaxSize())
            }
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt("ARTIST", AS.eyebrow())
                Spacer(Modifier.width(8.dp))
                PlatformBadge(platform)
            }
            Spacer(Modifier.height(6.dp))
            Txt(name, AS.largeTitle().copy(fontSize = 30.sp), maxLines = 2)
            Spacer(Modifier.height(6.dp))
            Txt(
                if (loading) "正在加载…" else "热门歌曲 · " + songs.size + " 首",
                AS.subtitle(),
                maxLines = 1
            )
        }
        Spacer(Modifier.height(18.dp))
        Row(
            Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(999.dp))
                .background(AS.Blue)
                .tap { songs.firstOrNull()?.let { bridge.playFrom(songs, it) } }
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PlayPauseButton(
                false,
                { songs.firstOrNull()?.let { bridge.playFrom(songs, it) } },
                size = 22.dp,
                filled = false
            )
            Spacer(Modifier.width(10.dp))
            Txt("播放全部", AS.body().copy(fontSize = 15.sp, color = Color.White))
        }
        Spacer(Modifier.height(20.dp))
        if (bio != null) {
            Row(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(AS.Card)
                    .tap { onOpenIntro(name, bio) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Txt("艺术家简介", AS.body().copy(fontSize = 15.sp))
                    Spacer(Modifier.height(4.dp))
                    Txt(bio.replace("\n", " "), AS.caption(), maxLines = 2)
                }
                Spacer(Modifier.width(8.dp))
                ChevronRight(size = 12.dp)
            }
            Spacer(Modifier.height(16.dp))
        }
        Row(
            Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("单曲", "专辑").forEachIndexed { i, label ->
                Box(
                    Modifier.clip(RoundedCornerShape(999.dp))
                        .background(if (tab == i) AS.Blue else AS.Card)
                        .tap { tab = i }
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Txt(
                        label,
                        AS.body().copy(
                            fontSize = 14.sp,
                            color = if (tab == i) Color.White else AS.Text2
                        )
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        if (tab == 1) {
            if (loading) {
                Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
                    Txt("正在加载…", AS.caption())
                }
            } else if (albums.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
                    Txt("暂时没有这位歌手的专辑", AS.caption())
                }
            } else {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    albums.forEach { ref ->
                        PlaylistTile(
                            playlist = Playlist(
                                id = 0L,
                                name = ref.name,
                                subtitle = ref.publishDate,
                                coverUrl = ref.coverUrl,
                                songCount = 0,
                                kind = PlaylistKind.NewRelease
                            ),
                            onClick = { onOpenAlbum(ref.sourceId) }
                        )
                    }
                }
            }
        } else if (songs.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
                Txt(if (loading) "正在加载…" else "暂时没有这位歌手的歌曲", AS.caption())
            }
        } else {
            Column(Modifier.padding(horizontal = 16.dp)) {
                songs.forEach { song ->
                    SongRow(
                        song,
                        playing = state.currentSong?.id == song.id && state.playing,
                        onOpen = { onOpenSong(songs, song) },
                        onPlay = { bridge.toggleSong(songs, song) }
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Txt(
                mediaSummary(songs),
                AS.caption().copy(color = AS.Text3),
                Modifier.padding(horizontal = 16.dp)
            )
            Spacer(Modifier.height(10.dp))
        }
    }
}

private fun mediaSummary(songs: List<Song>): String {
    if (songs.isEmpty()) return "0 首"
    val minutes = songs.sumOf { it.durationMs } / 60_000L
    val hours = minutes / 60
    val rest = minutes % 60
    val duration = if (hours > 0) hours.toString() + " 小时 " + rest + " 分钟" else rest.toString() + " 分钟"
    return songs.size.toString() + " 首 · " + duration
}

/** 平台标记胶囊（与搜索页 tag 同色系）。 */
@Composable
private fun PlatformBadge(platform: MusicPlatform) {
    Box(
        Modifier.clip(RoundedCornerShape(999.dp)).background(Color(platform.argb))
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Txt(
            platform.shortLabel,
            AS.caption().copy(fontSize = 10.sp, color = Color.White.copy(alpha = .92f)),
            maxLines = 1
        )
    }
}
