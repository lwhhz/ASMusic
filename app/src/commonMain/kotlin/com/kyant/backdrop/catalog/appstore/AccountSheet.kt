package com.kyant.backdrop.catalog.appstore

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.catalog.appstore.music.Iconoir
import com.kyant.backdrop.catalog.appstore.music.MusicServices
import com.kyant.backdrop.catalog.appstore.music.SelfCheckItem
import kotlinx.coroutines.launch
import com.kyant.backdrop.catalog.appstore.music.formatBytes

/**
 * 设置：按「用户意图」分成七组，每个功能只有一处入口。
 *
 * 页面本身只是一个列表：所有子页都是同一个导航栈里的下一层，返回即出栈，
 * 因此从任何一项进子页再返回，都会回到这一页（并保留滚动位置）。
 */
@Composable
fun SettingsSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    scrollState: ScrollState = rememberScrollState(),
    onAccounts: () -> Unit = {},
    onLogout: () -> Unit = {},
    onScriptImport: () -> Unit = {},
    onCache: () -> Unit = {},
    onQuality: () -> Unit = {},
    onFullSelfCheck: () -> Unit = {},
    barStyle: String = "classic",
    onBarStyle: (String) -> Unit = {},
    onOpenFineTune: (com.kyant.backdrop.catalog.appstore.music.FineTuneGroup) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state = MusicServices.state
    var logoutConfirm by remember { mutableStateOf(false) }
    var checkOpen by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var checkItems by remember { mutableStateOf<List<SelfCheckItem>>(emptyList()) }
    val checkScope = rememberCoroutineScope()
    fun runCheck(repair: Boolean) {
        checkOpen = true
        checking = true
        checkScope.launch {
            checkItems = runCatching {
                if (repair) MusicServices.bridge.selfRepair()
                else MusicServices.bridge.selfCheck()
            }.getOrElse {
                listOf(SelfCheckItem("自检失败", false, it.message ?: "未知错误"))
            }
            checking = false
        }
    }
    val progress by animateFloatAsState(
        if (visible) 1f else 0f,
        animationSpec = spring(dampingRatio = AS.SheetDamping, stiffness = AS.SheetStiffness)
    )
    LaunchedEffect(visible) {
        if (visible) {
            MusicServices.bridge.refreshBackgroundPermission()
            state.cacheInfo = runCatching { MusicServices.bridge.cacheInfo() }
                .getOrDefault(state.cacheInfo)
        }
    }
    if (progress < 0.001f) return

    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = AS.SheetScrimAlpha * progress.coerceIn(0f, 1f)))
                .tap(onDismiss)
        )

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(.86f)
                .offset { IntOffset(0, ((1f - progress) * 900.dp.toPx()).toInt()) }
                .clip(RoundedCornerShape(topStart = AS.SheetRadius, topEnd = AS.SheetRadius))
                .background(AS.Card)
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp)
        ) {
            // Title row
            CenteredSheetHeader("设置", onDismiss)

            Spacer(Modifier.height(8.dp))

            // 界面风格：经典悬浮 / 一体化（底栏+播放器）
            com.kyant.backdrop.catalog.appstore.music.SettingsCard {
                Row(
                    Modifier.fillMaxWidth().height(44.dp).tap { onBarStyle("classic") },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Txt("经典悬浮", AS.body().copy(fontSize = 15.sp), Modifier.weight(1f))
                    if (barStyle == "classic") Txt("✓", AS.body().copy(color = AS.Blue))
                }
                com.kyant.backdrop.catalog.appstore.music.SettingDivider()
                Row(
                    Modifier.fillMaxWidth().height(44.dp).tap { onBarStyle("merged") },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Txt("一体化底栏", AS.body().copy(fontSize = 15.sp), Modifier.weight(1f))
                    if (barStyle == "merged") Txt("✓", AS.body().copy(color = AS.Blue))
                }
            }

            // Profile card
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(84.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(AS.CardElevated)
                    .tap(onAccounts)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AvatarArt(size = 52.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Txt(
                        state.nickname ?: if (state.loggedIn) "已登录" else "未登录",
                        AS.rowTitle().copy(fontSize = 18.sp),
                        maxLines = 1
                    )
                    Txt(
                        if (state.loggedInPlatforms.isNotEmpty())
                            "已登录 " + state.loggedInPlatforms.size + " 个平台 · 点击管理"
                        else "点击登录音乐账号",
                        AS.subtitle()
                    )
                }
                Chevron()
            }

            Spacer(Modifier.height(22.dp))
            GroupLabel("账号")
            SheetGroup {
                SheetValueRow(
                    "默认音质",
                    "WiFi ${com.kyant.backdrop.catalog.appstore.music.AudioQuality.from(state.wifiQuality).label} · 移动 ${com.kyant.backdrop.catalog.appstore.music.AudioQuality.from(state.mobileQuality).label}",
                    onQuality
                )
                SheetDivider()
                BackgroundPermissionRow(state.backgroundAllowed) {
                    MusicServices.bridge.openBackgroundSettings()
                }
                if (state.loggedIn) {
                    SheetDivider()
                    SheetLinkRow("退出登录", onClick = { logoutConfirm = true }, color = Color(0xFFFF453A))
                }
            }

            Spacer(Modifier.height(22.dp))
            GroupLabel("播放")
            SheetGroup {
                SheetLinkRow("播放胶囊", onClick = {
                    onOpenFineTune(com.kyant.backdrop.catalog.appstore.music.FineTuneGroup.Capsule)
                })
                SheetDivider()
                SheetValueRow("缓存与预加载", formatBytes(state.audioCacheLimitMb * 1024L * 1024L), onClick = {
                    onOpenFineTune(com.kyant.backdrop.catalog.appstore.music.FineTuneGroup.Cache)
                })
                SheetDivider()
                SheetValueRow("缓存管理", formatBytes(state.cacheInfo.totalBytes), onCache)
            }

            Spacer(Modifier.height(22.dp))
            GroupLabel("外观")
            SheetGroup {
                SheetValueRow(
                    "顶栏与详情页",
                    if (state.detailTopStyle == com.kyant.backdrop.catalog.appstore.music.DetailTopStyle.Solid) "纯色"
                    else "Haze",
                    onClick = {
                        onOpenFineTune(com.kyant.backdrop.catalog.appstore.music.FineTuneGroup.Appearance)
                    }
                )
                SheetDivider()
                SheetLinkRow("分享海报", onClick = {
                    onOpenFineTune(com.kyant.backdrop.catalog.appstore.music.FineTuneGroup.Poster)
                })
            }

            Spacer(Modifier.height(22.dp))
            GroupLabel("歌词")
            SheetGroup {
                SheetLinkRow("卡片歌词", onClick = {
                    onOpenFineTune(com.kyant.backdrop.catalog.appstore.music.FineTuneGroup.Lyrics)
                })
                SheetDivider()
                SheetLinkRow("沉浸式歌词", onClick = {
                    onOpenFineTune(com.kyant.backdrop.catalog.appstore.music.FineTuneGroup.Immersive)
                })
                SheetDivider()
                SheetLinkRow("沉浸式歌词背景", onClick = {
                    onOpenFineTune(com.kyant.backdrop.catalog.appstore.music.FineTuneGroup.Fluid)
                })
            }

            Spacer(Modifier.height(22.dp))
            GroupLabel("歌词源")
            SheetGroup {
                SheetValueRow(
                    "TTML 与酷狗 KRC",
                    when {
                        state.amllTtmlEnabled && state.kugouKrcEnabled -> "全部开启"
                        state.amllTtmlEnabled -> "仅 TTML"
                        state.kugouKrcEnabled -> "仅 KRC"
                        else -> "全部关闭"
                    },
                    onClick = {
                        onOpenFineTune(com.kyant.backdrop.catalog.appstore.music.FineTuneGroup.Source)
                    }
                )
            }

            Spacer(Modifier.height(22.dp))
            GroupLabel("音源")
            SheetGroup {
                SheetValueRow(
                    "JS 音乐源脚本",
                    if (state.scripts.isEmpty()) "未导入" else "${state.scripts.count { it.enabled }} / ${state.scripts.size} 已启用",
                    onScriptImport
                )
            }

            Spacer(Modifier.height(22.dp))
            GroupLabel("维护")
            SheetGroup {
                SheetLinkRow("软件全面自检", onFullSelfCheck)
                SheetDivider()
                SheetLinkRow("自检与修复", { runCheck(false) })
                SheetDivider()
                SheetValueRow("版本", MusicServices.bridge.appVersion.ifBlank { "1.3.62" }, onClick = null)
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    if (logoutConfirm) {
        LogoutConfirmDialog(
            onDismiss = { logoutConfirm = false },
            onConfirm = {
                logoutConfirm = false
                onLogout()
            }
        )
    }

    if (checkOpen) {
        SelfCheckDialog(
            items = checkItems,
            checking = checking,
            onRecheck = { runCheck(false) },
            onRepair = { runCheck(true) },
            onDismiss = { checkOpen = false }
        )
    }
}

@Composable
private fun GroupLabel(text: String) {
    Txt(text, AS.caption().copy(color = AS.Text3), Modifier.padding(start = 4.dp, bottom = 8.dp))
}

/**
 * 后台常驻权限行。只有真正缺少权限时才创建那条呼吸动画：把它放在这里而不是
 * SettingsSheet 顶部，是为了让面板关闭（子树离开组合）时动画能真正停下，
 * 否则 InfiniteTransition 会在整个进程生命周期里每帧唤醒一次 Choreographer。
 */
@Composable
private fun BackgroundPermissionRow(allowed: Boolean, onClick: () -> Unit) {
    if (allowed) {
        SheetValueRow("后台常驻权限", "完全允许", onClick)
        return
    }
    val pulse = rememberInfiniteTransition(label = "background-permission").animateFloat(
        initialValue = 0.15f,
        targetValue = 0.55f,
        animationSpec = infiniteRepeatable(tween(720), RepeatMode.Reverse),
        label = "background-pulse"
    )
    Box(
        Modifier
            .fillMaxWidth()
            .background(AS.Blue.copy(alpha = 0.08f + 0.12f * pulse.value))
    ) {
        SheetValueRow("后台常驻权限", "去设置", onClick)
    }
}

@Composable
private fun LogoutConfirmDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .width(290.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(AS.CardElevated)
        ) {
            Txt(
                "退出登录",
                AS.rowTitle().copy(fontSize = 17.sp, textAlign = TextAlign.Center),
                Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 6.dp)
            )
            Txt(
                "退出后需要重新扫码登录。本机播放统计、缓存和音源脚本会保留。",
                AS.caption().copy(textAlign = TextAlign.Center),
                Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 20.dp)
            )
            Box(Modifier.fillMaxWidth().height(1.dp).background(AS.Separator))
            Row(Modifier.fillMaxWidth().height(50.dp)) {
                Box(
                    Modifier.weight(1f).fillMaxHeight().tap(onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Txt("取消", AS.body().copy(color = AS.Blue))
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(AS.Separator))
                Box(
                    Modifier.weight(1f).fillMaxHeight().tap(onConfirm),
                    contentAlignment = Alignment.Center
                ) {
                    Txt("退出登录", AS.body().copy(color = Color(0xFFFF453A), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold))
                }
            }
        }
    }
}


@Composable
private fun SelfCheckDialog(
    items: List<SelfCheckItem>,
    checking: Boolean,
    onRecheck: () -> Unit,
    onRepair: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .width(320.dp)
                .heightIn(max = 560.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(AS.CardElevated)
        ) {
            Txt(
                "自检与修复",
                AS.rowTitle().copy(fontSize = 17.sp, textAlign = TextAlign.Center),
                Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 4.dp)
            )
            Txt(
                "检查 JS 音源、Node 解析服务、权限与媒体控制。",
                AS.caption().copy(textAlign = TextAlign.Center),
                Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 12.dp)
            )
            if (checking) {
                Txt("正在检测…", AS.subtitle().copy(textAlign = TextAlign.Center), Modifier.fillMaxWidth().padding(24.dp))
            } else {
                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)
                ) {
                    items.forEach { item ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 7.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(
                                Modifier
                                    .padding(top = 4.dp)
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (item.ok) Color(0xFF34C759) else Color(0xFFFF453A))
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Txt(item.label, AS.body().copy(fontSize = 14.sp))
                                Txt(item.detail, AS.caption().copy(fontSize = 11.sp))
                            }
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(AS.Separator))
            Row(Modifier.fillMaxWidth().height(50.dp)) {
                Box(
                    Modifier.weight(1f).fillMaxHeight().tap(onRecheck),
                    contentAlignment = Alignment.Center
                ) {
                    Txt("重新检测", AS.body().copy(color = AS.Blue))
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(AS.Separator))
                Box(
                    Modifier.weight(1f).fillMaxHeight().tap(onRepair),
                    contentAlignment = Alignment.Center
                ) {
                    Txt("一键修复", AS.body().copy(color = Color(0xFF34C759), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold))
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(AS.Separator))
            Box(
                Modifier.fillMaxWidth().heightIn(min = AS.TouchTarget).tap(onDismiss),
                contentAlignment = Alignment.Center
            ) {
                Txt("关闭", AS.subtitle())
            }
        }
    }
}

@Composable
internal fun SheetTitle(title: String, modifier: Modifier = Modifier) {
    androidx.compose.foundation.text.BasicText(
        text = title,
        style = AS.rowTitle(),
        modifier = modifier.semantics { heading() },
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
internal fun SheetCloseButton(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = AS.CardElevated
) {
    Box(
        modifier
            .size(AS.TouchTarget)
            .semantics { contentDescription = "关闭" }
            .clickable(
                interactionSource = null,
                indication = null,
                role = Role.Button,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(32.dp).clip(CircleShape).background(containerColor),
            contentAlignment = Alignment.Center
        ) {
            Image(
                imageVector = Iconoir.close,
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                colorFilter = ColorFilter.tint(AS.Text)
            )
        }
    }
}

@Composable
internal fun CenteredSheetHeader(title: String, onDismiss: () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 64.dp), contentAlignment = Alignment.Center) {
        SheetTitle(title, Modifier.padding(horizontal = AS.TouchTarget))
        SheetCloseButton(onDismiss, Modifier.align(Alignment.CenterEnd))
    }
}

@Composable
private fun SheetGroup(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(AS.CardElevated)
    ) { content() }
}

@Composable
private fun SheetDivider() {
    Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(1.dp).background(AS.Separator))
}

@Composable
private fun SheetLinkRow(label: String, onClick: () -> Unit = {}, color: Color? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp) // iOS26: 单行列表行 44
            .tap(onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Txt(label, if (color != null) AS.body().copy(color = color) else AS.body())
        Chevron()
    }
}

@Composable
private fun SheetValueRow(label: String, value: String, onClick: (() -> Unit)?) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp) // iOS26: 单行列表行 44
            .then(if (onClick != null) Modifier.tap(onClick) else Modifier)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Txt(label, AS.body())
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt(value, AS.subtitle())
            if (onClick != null) {
                Spacer(Modifier.width(6.dp))
                Chevron()
            }
        }
    }
}

/**
 * 账号与登录（三级页）：三个平台的登录状态集中在这里，点某一行打开对应平台的二维码弹窗。
 *
 * 和设置页一样是「栈里的一个覆层」：返回即出栈，设置页的滚动位置不受影响。
 */
@Composable
fun AccountsPage(
    visible: Boolean,
    onDismiss: () -> Unit,
    scrollState: ScrollState = rememberScrollState(),
    onLogin: (com.kyant.backdrop.catalog.appstore.music.MusicPlatform) -> Unit = {},
    onLogout: (com.kyant.backdrop.catalog.appstore.music.MusicPlatform) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state = MusicServices.state
    val progress by animateFloatAsState(
        if (visible) 1f else 0f,
        animationSpec = spring(dampingRatio = AS.SheetDamping, stiffness = AS.SheetStiffness)
    )
    if (progress < 0.001f) return

    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = AS.SheetScrimAlpha * progress.coerceIn(0f, 1f)))
                .tap(onDismiss)
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(.86f)
                .offset { IntOffset(0, ((1f - progress) * 900.dp.toPx()).toInt()) }
                .clip(RoundedCornerShape(topStart = AS.SheetRadius, topEnd = AS.SheetRadius))
                .background(AS.Card)
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp)
        ) {
            CenteredSheetHeader("账号与登录", onDismiss)
            Spacer(Modifier.height(8.dp))
            var avatarPicker by remember { mutableStateOf(false) }
            GroupLabel("音乐平台")
            SheetGroup {
                com.kyant.backdrop.catalog.appstore.music.MusicPlatform.remote.forEachIndexed { index, platform ->
                    if (index > 0) SheetDivider()
                    PlatformAccountRow(
                        platform = platform,
                        account = state.accountOf(platform),
                        onLogin = { onLogin(platform) },
                        onLogout = { onLogout(platform) }
                    )
                }
            }
            Spacer(Modifier.height(22.dp))
            GroupLabel("聚合搜索")
            SheetGroup {
                val searchable = state.loggedInPlatforms
                val bridgeRef = MusicServices.bridge
                if (searchable.isEmpty()) {
                    Txt(
                        "登录平台后可选择哪些平台参与聚合搜索",
                        AS.subtitle().copy(fontSize = 13.sp),
                        Modifier.padding(16.dp)
                    )
                } else {
                    searchable.forEachIndexed { index, platform ->
                        if (index > 0) SheetDivider()
                        Box(Modifier.padding(horizontal = 16.dp)) {
                            com.kyant.backdrop.catalog.appstore.music.SettingSwitchRow(
                                title = platform.label,
                                subtitle = if (bridgeRef.isPlatformSearchEnabled(platform)) "参与聚合搜索" else "不参与聚合搜索",
                                checked = bridgeRef.isPlatformSearchEnabled(platform),
                                onChange = { bridgeRef.setPlatformSearchEnabled(platform, it) }
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(22.dp))
            GroupLabel("头像")
            SheetGroup {
                val avatarLabel = when (val src = state.avatarSource) {
                    is com.kyant.backdrop.catalog.appstore.music.AvatarSource.Local -> "本地图片"
                    is com.kyant.backdrop.catalog.appstore.music.AvatarSource.Platform -> src.platform.label + " 头像"
                    else -> "跟随主账号"
                }
                SheetValueRow("当前头像", avatarLabel, onClick = { avatarPicker = true })
            }

            if (avatarPicker) {
                AvatarPickerDialog(visible = true, onDismiss = { avatarPicker = false })
            }
            Spacer(Modifier.height(12.dp))
            Txt(
                "登录后该平台会参与聚合搜索；cookie 只保存在本机，可随时退出。",
                AS.caption().copy(color = AS.Text3)
            )
            Spacer(Modifier.height(26.dp))
        }
    }
}

@Composable
private fun PlatformAccountRow(
    platform: com.kyant.backdrop.catalog.appstore.music.MusicPlatform,
    account: com.kyant.backdrop.catalog.appstore.music.PlatformAccount?,
    onLogin: () -> Unit,
    onLogout: () -> Unit
) {
    val loggedIn = account?.loggedIn == true
    Row(
        Modifier
            .fillMaxWidth()
            .height(60.dp) // iOS26: 双行列表行 60
            .then(if (loggedIn) Modifier else Modifier.tap(onLogin))
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(platform.argb)),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.foundation.Image(
                imageVector = when (platform) {
                    com.kyant.backdrop.catalog.appstore.music.MusicPlatform.Netease ->
                        com.kyant.backdrop.catalog.appstore.music.PlatformLogos.Netease
                    com.kyant.backdrop.catalog.appstore.music.MusicPlatform.QQMusic ->
                        com.kyant.backdrop.catalog.appstore.music.PlatformLogos.QQMusic
                    com.kyant.backdrop.catalog.appstore.music.MusicPlatform.Kugou ->
                        com.kyant.backdrop.catalog.appstore.music.PlatformLogos.Kugou
                    // 本地不是可登录平台，账号页不会渲染到它；这里只为穷尽分支。
                    com.kyant.backdrop.catalog.appstore.music.MusicPlatform.Local ->
                        com.kyant.backdrop.catalog.appstore.music.Iconoir.tabMine
                },
                contentDescription = platform.label,
                modifier = Modifier.size(22.dp),
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color.White)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Txt(account?.nickname ?: platform.label, AS.rowTitle().copy(fontSize = 15.sp), maxLines = 1)
            Txt(
                if (loggedIn) "已登录 · " + platform.label else "未登录",
                AS.subtitle().copy(fontSize = 12.sp),
                maxLines = 1
            )
        }
        Box(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(AS.CardElevated)
                .tap(if (loggedIn) onLogout else onLogin)
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Txt(
                if (loggedIn) "退出" else "登录",
                AS.caption().copy(fontSize = 12.sp, color = if (loggedIn) Color(0xFFFF453A) else AS.Blue)
            )
        }
    }
}

@Composable
private fun AvatarPickerDialog(
    visible: Boolean,
    onDismiss: () -> Unit
) {
    if (!visible) return
    val state = MusicServices.state
    val bridge = MusicServices.bridge
    val pick = com.kyant.backdrop.catalog.appstore.music.rememberImageImport { path ->
        bridge.setAvatarSource(com.kyant.backdrop.catalog.appstore.music.AvatarSource.Local(path))
        onDismiss()
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .clip(RoundedCornerShape(AS.CardRadius))
                .background(AS.Card)
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Txt("选择头像", AS.rowTitle().copy(fontSize = 16.sp))
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                AvatarChoice(
                    label = "默认",
                    color = AS.Text3,
                    selected = state.avatarSource is com.kyant.backdrop.catalog.appstore.music.AvatarSource.Default,
                    onClick = {
                        bridge.setAvatarSource(com.kyant.backdrop.catalog.appstore.music.AvatarSource.Default)
                        onDismiss()
                    }
                )
                state.loggedInPlatforms.forEach { platform ->
                    AvatarChoice(
                        label = platform.shortLabel,
                        color = Color(platform.argb),
                        selected = (state.avatarSource as? com.kyant.backdrop.catalog.appstore.music.AvatarSource.Platform)?.platform == platform,
                        onClick = {
                            bridge.setAvatarSource(com.kyant.backdrop.catalog.appstore.music.AvatarSource.Platform(platform))
                            onDismiss()
                        }
                    )
                }
                AvatarChoice(
                    label = "本地",
                    color = AS.Blue,
                    selected = state.avatarSource is com.kyant.backdrop.catalog.appstore.music.AvatarSource.Local,
                    onClick = pick
                )
            }
            Spacer(Modifier.height(14.dp))
            Txt(
                "选「本地」会打开系统相册，图片复制到应用私有目录",
                AS.caption().copy(fontSize = 11.sp, color = AS.Text3)
            )
        }
    }
}

@Composable
private fun AvatarChoice(
    label: String,
    color: Color,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(if (selected) AS.Blue else Color.Transparent)
                .padding(2.dp)
                .clip(CircleShape)
                .background(color.copy(alpha = .3f))
                .tap(onClick),
            contentAlignment = Alignment.Center
        ) {
            Txt(label.take(2), AS.body().copy(fontSize = 13.sp, color = Color.White))
        }
        Spacer(Modifier.height(6.dp))
        Txt(label, AS.caption().copy(fontSize = 11.sp, color = if (selected) AS.Blue else AS.Text3))
    }
}

@Composable
private fun Chevron() {
    androidx.compose.foundation.Image(
        imageVector = com.kyant.backdrop.catalog.appstore.music.Iconoir.arrowRight,
        contentDescription = null,
        modifier = Modifier.size(13.dp),
        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(AS.Text3)
    )
}
