package com.kyant.backdrop.catalog.appstore.music

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.catalog.appstore.AS
import com.kyant.backdrop.catalog.appstore.PageToolbar
import com.kyant.backdrop.catalog.appstore.ToolbarAction
import com.kyant.backdrop.catalog.appstore.Txt
import com.kyant.backdrop.catalog.appstore.tap
import kotlinx.coroutines.launch

/** 本地歌单页（P3 + P2.2）：改名/删除、管理模式（多选、全选、移出、加我喜欢、加入其它本地歌单）。 */
@Composable
fun LocalPlaylistPage(
    playlistId: String,
    scrollState: androidx.compose.foundation.lazy.LazyListState,
    onBack: () -> Unit,
    onOpenSong: (List<Song>, Song) -> Unit,
    modifier: Modifier = Modifier
) {
    val state = MusicServices.state
    val bridge = MusicServices.bridge
    val scope = rememberCoroutineScope()
    var playlist by remember(playlistId) { mutableStateOf<LocalPlaylist?>(state.localPlaylists.firstOrNull { it.id == playlistId }) }
    var managing by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var renameOpen by remember { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }
    var pickerOpen by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }

    LaunchedEffect(playlistId, state.localPlaylists) {
        playlist = state.localPlaylists.firstOrNull { it.id == playlistId }
        selected = selected.filter { id -> playlist?.songs?.any { it.id == id } == true }.toSet()
    }
    val originalSongs = playlist?.songs.orEmpty()
    var songOrder by remember(playlistId) { mutableStateOf(emptyList<String>()) }
    val songs = orderPlaylistEntries(originalSongs, songOrder) { it.platformKey }
    val songKeys = songs.map { it.platformKey }
    val selectedSongs = songs.filter { it.id in selected }

    Box(modifier.fillMaxSize().background(AS.Bg)) {
        LazyColumn(
            state = scrollState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                bottom = if (managing) maxOf(260.dp, LocalDockClearance.current) else LocalDockClearance.current
            )
        ) {
            item {
            PageToolbar(title = playlist?.name ?: "本地歌单", onBack = onBack) {
                if (songs.isNotEmpty()) {
                    ToolbarAction(if (managing) "完成" else "管理", onClick = {
                        if (managing) {
                            scope.launch {
                                if (songKeys != originalSongs.map { it.platformKey } &&
                                    !bridge.reorderLocalPlaylist(playlistId, songKeys)
                                ) {
                                    songOrder = emptyList()
                                    bridge.showToast("歌曲顺序保存失败")
                                }
                            }
                            selected = emptySet()
                        }
                        managing = !managing
                    })
                }
                if (!managing) {
                    ToolbarAction("改名", onClick = { draft = playlist?.name.orEmpty(); renameOpen = true })
                    ToolbarAction("删除", onClick = { deleteOpen = true })
                }
            }
            }
            item {
                Txt(songs.size.toString() + " 首 · 本地", AS.caption(), Modifier.padding(horizontal = AS.PagePad))
            }

            if (songs.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(vertical = 60.dp), contentAlignment = Alignment.Center) {
                        Txt("这个本地歌单还没有歌曲，在播放页点红心加入", AS.subtitle())
                    }
                }
            } else if (managing) {
                items(songs, key = { it.platformKey }) { song ->
                            val checked = song.id in selected
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = AS.PagePad).height(AS.TwoLineRow)
                                    .background(if (checked) AS.Card else AS.Bg),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    Modifier.weight(1f).height(AS.TwoLineRow)
                                        .toggleable(value = checked, role = Role.Checkbox) { checkedNow ->
                                            selected = if (checkedNow) selected + song.id else selected - song.id
                                        },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    PlaylistSelectionMark(checked)
                                    Spacer(Modifier.width(AS.Space3))
                                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(AS.ControlRadius))) {
                                        CoverImage(song.coverUrl, song.id, Modifier.fillMaxSize(), requestEdge = 256)
                                    }
                                    Spacer(Modifier.width(AS.Space3))
                                    Column(Modifier.weight(1f)) {
                                        Txt(song.name, AS.rowTitle(), maxLines = 1)
                                        Txt(song.artist, AS.subtitle(), maxLines = 1)
                                    }
                                }
                                PlaylistOrderHandle(song.platformKey, song.name, songKeys, AS.TwoLineRow.value.toInt()) { songOrder = it }
                            }
                }
            } else {
                items(songs, key = { it.platformKey }) { song ->
                    Box(Modifier.padding(horizontal = AS.PagePad)) {
                        SongRow(
                            song,
                            playing = state.currentSong?.id == song.id && state.playing,
                            onOpen = { onOpenSong(songs, song) },
                            onPlay = { bridge.toggleSong(songs, song) },
                            showSourceTag = true
                        )
                    }
                }
            }
        }

        if (managing) {
            // 批量操作栏必须抬到播放器底栏之上：底栏是后绘制、覆盖整条底部的，
            // 直接 align(BottomCenter) 会被它盖住，「全选」等按钮既看不见也点不到（C3 缺陷）。
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .padding(bottom = LocalDockClearance.current)
            ) {
            Column(
                Modifier.fillMaxWidth()
                    .background(AS.Card).padding(horizontal = AS.PagePad, vertical = AS.Space3)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Txt(
                        if (selected.isEmpty()) "未选择歌曲" else "已选 " + selected.size + " 首",
                        AS.caption()
                    )
                    Spacer(Modifier.weight(1f))
                    ToolbarAction(if (selected.size == songs.size) "取消全选" else "全选", onClick = {
                        selected = if (selected.size == songs.size) emptySet() else songs.map { it.id }.toSet()
                    })
                }
                Spacer(Modifier.height(AS.Space2))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    ToolbarAction("移出", enabled = selected.isNotEmpty(), onClick = {
                        val keys = selectedSongs.map { it.platformKey }.toSet()
                        scope.launch {
                            bridge.removeSongsFromLocalPlaylist(playlistId, keys)
                            bridge.showToast("已移出 " + keys.size + " 首")
                            selected = emptySet()
                        }
                    })
                    ToolbarAction("加我喜欢", enabled = selected.isNotEmpty(), onClick = {
                        scope.launch {
                            var ok = 0
                            var skipped = 0
                            selectedSongs.forEach { song ->
                                if (song.platform == MusicPlatform.Netease) {
                                    if (runCatching { bridge.likeSong(song.id, true) }.getOrDefault(false)) ok++
                                    else skipped++
                                } else skipped++
                            }
                            bridge.showToast(
                                "已加入我喜欢 " + ok + " 首" + (if (skipped > 0) "，" + skipped + " 首不支持" else "")
                            )
                            selected = emptySet()
                        }
                    })
                    ToolbarAction("加歌单", enabled = selected.isNotEmpty(), onClick = { pickerOpen = true })
                    ToolbarAction("下载", enabled = selectedSongs.any { it.platform != MusicPlatform.Local }, onClick = {
                        bridge.downloadSongs(selectedSongs.filter { it.platform != MusicPlatform.Local })
                    })
                }
            }
            }
        }
    }

    if (pickerOpen) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { pickerOpen = false }) {
            Column(Modifier.clip(RoundedCornerShape(AS.CardRadius)).background(AS.Card).padding(AS.PagePad)) {
                Txt("加入其它本地歌单", AS.rowTitle())
                Spacer(Modifier.height(AS.Space2))
                val others = state.localPlaylists.filter { it.id != playlistId }
                if (others.isEmpty()) {
                    Txt("还没有其它本地歌单", AS.subtitle())
                } else {
                    others.forEach { target ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = AS.TouchTarget)
                                .tap {
                                    pickerOpen = false
                                    scope.launch {
                                        bridge.addSongsToLocalPlaylist(target.id, selectedSongs)
                                        bridge.showToast("已加入「" + target.name + "」")
                                        selected = emptySet()
                                    }
                                },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Txt(target.name, AS.body(), Modifier.weight(1f), maxLines = 1)
                            Txt(target.songs.size.toString() + " 首", AS.caption())
                        }
                    }
                }
                Spacer(Modifier.height(AS.Space2))
                ToolbarAction("取消", onClick = { pickerOpen = false }, modifier = Modifier.align(Alignment.End))
            }
        }
    }

    if (renameOpen) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { renameOpen = false }) {
            Column(Modifier.clip(RoundedCornerShape(AS.CardRadius)).background(AS.Card).padding(AS.PagePad)) {
                Txt("重命名歌单", AS.rowTitle())
                Spacer(Modifier.height(AS.Space3))
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    textStyle = AS.body(),
                    cursorBrush = SolidColor(AS.Blue),
                    modifier = Modifier.fillMaxWidth().heightIn(min = AS.TouchTarget).clip(RoundedCornerShape(AS.ControlRadius))
                        .background(AS.CardElevated).padding(horizontal = AS.Space3, vertical = AS.Space3)
                )
                Spacer(Modifier.height(AS.PagePad))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    ToolbarAction("取消", onClick = { renameOpen = false })
                    ToolbarAction("保存", onClick = {
                        val name = draft.trim()
                        renameOpen = false
                        if (name.isNotBlank()) scope.launch { bridge.renameLocalPlaylist(playlistId, name) }
                    })
                }
            }
        }
    }

    if (deleteOpen) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { deleteOpen = false }) {
            Column(Modifier.clip(RoundedCornerShape(AS.CardRadius)).background(AS.Card).padding(AS.PagePad)) {
                Txt("删除这个本地歌单？", AS.rowTitle())
                Spacer(Modifier.height(AS.Space2))
                Txt("歌单内歌曲不会被删除", AS.subtitle())
                Spacer(Modifier.height(AS.PagePad))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    ToolbarAction("取消", onClick = { deleteOpen = false })
                    Box(
                        Modifier.widthIn(min = AS.TouchTarget).heightIn(min = AS.TouchTarget)
                            .clickable(role = Role.Button) {
                                deleteOpen = false
                                scope.launch { bridge.deleteLocalPlaylist(playlistId); onBack() }
                            }
                            .padding(horizontal = AS.Space2),
                        contentAlignment = Alignment.Center
                    ) { Txt("删除", AS.callout().copy(color = AS.Red)) }
                }
            }
        }
    }
}

/** Visual indicator. The parent row supplies the checkbox semantics and click action. */
@Composable
internal fun PlaylistSelectionMark(checked: Boolean) {
    val shape = RoundedCornerShape(AS.ControlRadius / 2)
    Box(
        Modifier.size(24.dp)
            .clearAndSetSemantics { }
            .clip(shape)
            .background(if (checked) AS.Blue else Color.Transparent)
            .border(1.dp, if (checked) AS.Blue else AS.Text3, shape),
        contentAlignment = Alignment.Center
    ) {
        if (checked) Txt("✓", AS.caption().copy(color = AS.Text))
    }
}
