package com.kyant.backdrop.catalog.appstore.music

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.catalog.appstore.AS
import com.kyant.backdrop.catalog.appstore.SheetCloseButton
import com.kyant.backdrop.catalog.appstore.SheetTitle
import com.kyant.backdrop.catalog.appstore.Txt
import com.kyant.backdrop.catalog.appstore.tap
import kotlinx.coroutines.launch

/**
 * 收藏抽屉（P1）：点红心后从底部弹出。
 *
 * - 「我喜欢」与本地歌单支持 加入 / 取消 双向操作；
 * - 网易云歌单当前写接口未实现：已包含→「已在歌单中」，未包含→「暂不支持写入」，均置灰；
 * - QQ/酷狗歌曲只能加入本地歌单；
 * - 本地歌单的新建在「我的」页，不在抽屉里。
 */
@Composable
fun CollectSheet(visible: Boolean, song: Song?, onDismiss: () -> Unit) {
    val bridge = MusicServices.bridge
    val scope = rememberCoroutineScope()
    val progress by animateFloatAsState(
        if (visible) 1f else 0f,
        animationSpec = spring(dampingRatio = AS.SheetDamping, stiffness = AS.SheetStiffness)
    )
    if (progress < .001f) return
    var rows by remember(song?.id) { mutableStateOf<List<CollectRow>>(emptyList()) }
    var loading by remember(song?.id) { mutableStateOf(false) }

    LaunchedEffect(visible, song?.id) {
        val target = song ?: return@LaunchedEffect
        if (!visible) return@LaunchedEffect
        loading = true
        rows = runCatching { bridge.collectTargets(target) }.getOrDefault(emptyList())
        loading = false
    }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize()
                .background(Color.Black.copy(alpha = AS.SheetScrimAlpha * progress.coerceIn(0f, 1f)))
                .tap(onDismiss)
        )
        Column(
            Modifier.align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(.66f)
                .offset { IntOffset(0, ((1f - progress) * 900.dp.toPx()).toInt()) }
                .clip(RoundedCornerShape(topStart = AS.SheetRadius, topEnd = AS.SheetRadius))
                .background(AS.Card)
                .padding(horizontal = 16.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().height(64.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    SheetTitle("收藏到歌单")
                    Spacer(Modifier.height(2.dp))
                    Txt(song?.name ?: "", AS.caption().copy(fontSize = 11.sp), maxLines = 1)
                }
                SheetCloseButton(onDismiss)
            }

            if (loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Txt("正在加载歌单…", AS.subtitle())
                }
            } else if (rows.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Txt("还没有可用的歌单", AS.subtitle())
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(rows, key = { _, row -> row.kind.name + "|" + row.id + "|" + row.localId }) { _, row ->
                        val dim = !row.enabled
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .tap {
                                    val target = song ?: return@tap
                                    if (!row.enabled) {
                                        if (row.note.isNotBlank()) bridge.showToast(row.note)
                                        return@tap
                                    }
                                    val add = !row.contains
                                    scope.launch {
                                        val outcome = bridge.collectTo(target, row, add)
                                        bridge.showToast(
                                            when (outcome) {
                                                CollectOutcome.Added ->
                                                    (if (add) "已加入「" else "已从「") + row.name + "」" + (if (add) "" else "移除")
                                                CollectOutcome.AlreadyThere -> "「" + row.name + "」已是目标状态"
                                                CollectOutcome.Unsupported -> "该歌单暂不支持写入"
                                                CollectOutcome.Failed -> "操作失败，请稍后重试"
                                            }
                                        )
                                        rows = runCatching { bridge.collectTargets(target) }.getOrDefault(rows)
                                    }
                                }
                                .padding(vertical = 8.dp, horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                                if (row.kind == CollectKind.Liked) {
                                    androidx.compose.foundation.Image(
                                        imageVector = Iconoir.heart,
                                        contentDescription = null,
                                        modifier = Modifier.size(22.dp),
                                        colorFilter = ColorFilter.tint(if (row.contains) Color(0xFFFF4D6A) else AS.Blue)
                                    )
                                } else {
                                    CoverImage(row.coverUrl, row.id + row.localId.hashCode(), Modifier.fillMaxSize())
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Txt(
                                    row.name,
                                    AS.rowTitle().copy(fontSize = 15.sp, color = if (dim) AS.Text3 else AS.Text),
                                    maxLines = 1
                                )
                                if (row.note.isNotBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    Txt(row.note, AS.caption().copy(fontSize = 11.sp), maxLines = 1)
                                }
                            }
                            CollectCheck(checked = row.contains, enabled = row.enabled)
                        }
                    }
                    item {
                        Spacer(Modifier.height(10.dp))
                        Txt("本地歌单在「我的」页新建", AS.caption().copy(fontSize = 11.sp), Modifier.padding(horizontal = 6.dp))
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }
}
@Composable
private fun CollectCheck(checked: Boolean, enabled: Boolean) {
    val tint = when {
        !enabled -> AS.Text3.copy(alpha = .45f)
        checked -> AS.Blue
        else -> AS.Text3
    }
    Box(
        Modifier.size(22.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (checked && enabled) AS.Blue else Color.Transparent)
            .border(1.5.dp, tint, RoundedCornerShape(6.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (checked) Txt("✓", AS.caption().copy(fontSize = 12.sp, color = Color.White))
    }
}
