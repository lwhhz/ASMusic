package com.kyant.backdrop.catalog.appstore.music

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.catalog.appstore.AS
import com.kyant.backdrop.catalog.appstore.PageToolbar
import com.kyant.backdrop.catalog.appstore.ToolbarAction
import com.kyant.backdrop.catalog.appstore.Txt
import com.kyant.backdrop.catalog.appstore.tap
import kotlinx.coroutines.CancellationException

@Composable
internal fun LocalMusicPage(
    onBack: () -> Unit,
    onOpenSong: (List<Song>, Song) -> Unit,
    onCollect: (Song) -> Unit,
    downloadsOnly: Boolean = false
) {
    val state = MusicServices.state
    val bridge = MusicServices.bridge
    var hasPermission by remember(bridge, downloadsOnly) { mutableStateOf(downloadsOnly || bridge.hasLocalMusicPermission()) }
    var requestingPermission by remember(bridge, downloadsOnly) { mutableStateOf(false) }
    var permissionDenied by remember(bridge, downloadsOnly) { mutableStateOf(false) }
    var rescan by remember(bridge, downloadsOnly) { mutableStateOf(0) }
    var loading by remember(bridge, downloadsOnly) { mutableStateOf(hasPermission) }
    var failed by remember(bridge, downloadsOnly) { mutableStateOf(false) }
    var songs by remember(bridge, downloadsOnly) { mutableStateOf(emptyList<Song>()) }

    LaunchedEffect(bridge, downloadsOnly, hasPermission, rescan) {
        if (!hasPermission) {
            loading = false
            songs = emptyList()
            return@LaunchedEffect
        }
        loading = true
        failed = false
        try {
            val scanned = if (downloadsOnly) bridge.scanDownloadedMusic() else bridge.scanLocalMusic()
            songs = scanned.filter { it.platform == MusicPlatform.Local }.distinctBy { it.platformKey }
            // The scanner may return an empty result if permission was revoked mid-query.
            if (!downloadsOnly && !bridge.hasLocalMusicPermission()) {
                hasPermission = false
                permissionDenied = true
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            hasPermission = downloadsOnly || bridge.hasLocalMusicPermission()
            failed = hasPermission
            if (!hasPermission) permissionDenied = true
        } finally {
            loading = false
        }
    }

    Column(Modifier.fillMaxSize().background(AS.Bg)) {
        PageToolbar(if (downloadsOnly) "已下载" else "本地音乐", onBack) {
            if (hasPermission && !loading) ToolbarAction("刷新", onClick = {
                hasPermission = downloadsOnly || bridge.hasLocalMusicPermission()
                rescan++
            })
        }
        if (!hasPermission || loading || failed || songs.isEmpty()) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = AS.PagePad, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val message = when {
                    downloadsOnly && loading -> "正在读取已下载歌曲…"
                    downloadsOnly && failed -> "无法读取已下载歌曲，请刷新重试。"
                    downloadsOnly -> "暂无已下载歌曲。可在歌单管理中下载。"
                    requestingPermission -> "正在等待音乐访问授权…"
                    !hasPermission && permissionDenied -> "无法读取本机音乐。你也可以在系统设置中授予音乐访问权限。"
                    !hasPermission -> "允许访问音乐后，即可浏览和播放本机歌曲。"
                    loading -> "正在扫描本机音乐…"
                    failed -> "读取本机音乐失败，请重试。"
                    else -> "没有找到本机歌曲。添加音乐文件后可以刷新。"
                }
                Txt(message, AS.subtitle())
                if (!hasPermission && !requestingPermission) {
                    PlaylistOrderAction("允许访问音乐") {
                        if (bridge.hasLocalMusicPermission()) {
                            hasPermission = true
                            permissionDenied = false
                        } else {
                            requestingPermission = true
                            bridge.requestLocalMusicPermission { granted ->
                                requestingPermission = false
                                hasPermission = granted
                                permissionDenied = !granted
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = AS.PagePad, end = AS.PagePad, bottom = LocalDockClearance.current)
            ) {
                items(songs, key = { it.platformKey }, contentType = { "local-song" }) { song ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SongRow(
                            song = song,
                            playing = state.currentSong?.platformKey == song.platformKey && state.playing,
                            onOpen = { onOpenSong(songs, song) },
                            onPlay = { bridge.toggleSong(songs, song) },
                            modifier = Modifier.weight(1f)
                        )
                        Box(Modifier.size(AS.TouchTarget).tap { onCollect(song) }, contentAlignment = Alignment.Center) {
                            Image(
                                Iconoir.heart,
                                contentDescription = "将" + song.name + "收藏到本地歌单",
                                modifier = Modifier.size(20.dp),
                                colorFilter = ColorFilter.tint(AS.Blue)
                            )
                        }
                    }
                }
            }
        }
    }
}
