package com.kyant.backdrop.catalog.appstore.music

import androidx.compose.foundation.background
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kyant.backdrop.catalog.appstore.AS
import com.kyant.backdrop.catalog.appstore.PageToolbar
import com.kyant.backdrop.catalog.appstore.ToolbarAction
import com.kyant.backdrop.catalog.appstore.Txt
import com.kyant.backdrop.catalog.appstore.tap
import kotlinx.coroutines.launch

/** Online playlists remain read-only; selected songs can be liked or collected elsewhere. */
@Composable
internal fun PlaylistManagement(songs: List<Song>, allowLike: Boolean, onDismiss: () -> Unit) {
    val bridge = MusicServices.bridge
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var busy by remember { mutableStateOf(false) }
    var targets by remember { mutableStateOf<List<CollectRow>?>(null) }
    var pickingTarget by remember { mutableStateOf(false) }
    var targetSongs by remember { mutableStateOf(emptyList<Song>()) }
    val selectedSongs = songs.filter { it.platformKey in selected }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(.85f)
                .clip(RoundedCornerShape(AS.CardRadius)).background(AS.Bg)
                .padding(vertical = AS.Space3)
        ) {
            PageToolbar(
                title = if (pickingTarget) "加入个人歌单" else "管理歌曲",
                onBack = { if (!busy) { if (pickingTarget) pickingTarget = false else onDismiss() } }
            ) {
                if (!pickingTarget) ToolbarAction("完成", onClick = onDismiss, enabled = !busy)
            }
            Column(Modifier.weight(1f).padding(horizontal = AS.PagePad)) {
                if (pickingTarget) {
                    Txt("网易云歌单暂时只读；QQ、酷狗歌曲只能加入本地歌单", AS.caption())
                    LazyColumn(Modifier.weight(1f)) {
                        if (targets == null) item { Txt("正在加载歌单…", AS.body()) }
                        else items(targets.orEmpty().filter { it.kind != CollectKind.Liked }) { target ->
                            val supported = target.kind == CollectKind.Local
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = AS.TwoLineRow)
                                    .tap {
                                        if (!supported) bridge.showToast("网易云歌单暂不支持写入")
                                        else if (!busy) {
                                            busy = true
                                            scope.launch {
                                                val existing = bridge.localPlaylists().firstOrNull { it.id == target.localId }
                                                val existingKeys = existing?.songs.orEmpty().map { it.platformKey }.toHashSet()
                                                val additions = targetSongs.distinctBy { it.platformKey }.filterNot { it.platformKey in existingKeys }
                                                val message = when {
                                                    existing == null -> "歌单已删除"
                                                    additions.isEmpty() -> "所选歌曲已在歌单中"
                                                    bridge.addSongsToLocalPlaylist(target.localId, additions) -> "已加入 "+additions.size+" 首"
                                                    else -> "加入歌单失败"
                                                }
                                                bridge.showToast(message)
                                                busy = false
                                                pickingTarget = false
                                            }
                                        }
                                    },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Txt(target.name, AS.body().copy(color = if (supported) AS.Text else AS.Text3), Modifier.weight(1f))
                                if (!supported) Txt("暂不支持写入", AS.caption())
                            }
                        }
                    }
                } else {
                    Txt("已选择 "+selected.size+" 首 · 网易云歌单暂不支持移出或重排", AS.caption())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        ToolbarAction(
                            label = if (selected.size == songs.size) "取消全选" else "全选",
                            onClick = { selected = if (selected.size == songs.size) emptySet() else songs.map { it.platformKey }.toSet() },
                            enabled = !busy
                        )
                        Txt(if (busy) "处理中…" else "", AS.caption())
                    }
                    LazyColumn(Modifier.weight(1f)) {
                        items(songs, key = { it.platformKey }) { song ->
                            val checked = song.platformKey in selected
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = AS.TwoLineRow)
                                    .background(if (checked) AS.Card else AS.Bg)
                                    .toggleable(value = checked, enabled = !busy, role = Role.Checkbox) { checkedNow ->
                                        selected = if (checkedNow) selected + song.platformKey else selected - song.platformKey
                                    },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                PlaylistSelectionMark(checked)
                                Spacer(Modifier.width(AS.Space3))
                                Column(Modifier.weight(1f)) {
                                    Txt(song.name, AS.rowTitle(), maxLines = 1)
                                    Txt(song.artist, AS.subtitle(), maxLines = 1)
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        if (allowLike) ToolbarAction("加我喜欢", enabled = !busy, onClick = {
                            if (selectedSongs.isEmpty()) bridge.showToast("请先选择歌曲")
                            else if (!busy) {
                                busy = true
                                scope.launch {
                                    var succeeded = 0
                                    selectedSongs.forEach { song ->
                                        if (song.platform == MusicPlatform.Netease && runCatching { bridge.likeSong(song.id, true) }.getOrDefault(false)) succeeded++
                                    }
                                    bridge.showToast("已加入我喜欢 "+succeeded+" 首，失败或不支持 "+(selectedSongs.size - succeeded)+" 首")
                                    busy = false
                                }
                            }
                        })
                        ToolbarAction("加歌单", enabled = !busy, onClick = {
                            if (selectedSongs.isEmpty()) bridge.showToast("请先选择歌曲")
                            else if (!busy) {
                                targetSongs = selectedSongs
                                pickingTarget = true
                                targets = null
                                scope.launch {
                                    targets = runCatching { bridge.collectTargets(targetSongs.first()) }.getOrDefault(emptyList())
                                }
                            }
                        })
                        ToolbarAction("下载", enabled = !busy, onClick = {
                            if (selectedSongs.isEmpty()) bridge.showToast("请先选择歌曲")
                            else if (!busy) bridge.downloadSongs(selectedSongs)
                        })
                    }
                }
            }
        }
    }
}
