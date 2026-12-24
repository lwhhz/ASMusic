package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.CacheInfo
import com.kyant.backdrop.catalog.appstore.music.SelfCheckItem
import com.kyant.backdrop.catalog.appstore.music.SelfCheckLevel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 软件全面自检编排：八组顺序与通过态、未登录/缺 ABI/堆内存告警、网络与账号失败、
 * Node 失败原因回落、脚本三态、存储与权限告警、计时文案、缓存占用缺省。
 */
@RunWith(AndroidJUnit4::class)
class FullSelfCheckRunnerTest {

    private class Fakes {
        var rt = FullSelfCheckRunner.RuntimeInfo(
            versionName = "1.4.0", versionCode = 140, sdkInt = 34, release = "14",
            manufacturer = "Google", model = "Pixel", supportedAbis = listOf("arm64-v8a"),
            heapUsedMb = 100L, heapMaxMb = 512L
        )
        var direct = true
        var server = "http://127.0.0.1:3000"
        var hostOk = true
        var songName: String? = "晴天"
        var loggedIn = true
        var nickname: String? = "云村用户"
        var accounts: List<Pair<String, String?>> = listOf("QQ 音乐" to "小Q")
        var health: Pair<String?, String?>? = "ok" to "ok"
        var playback = FullSelfCheckRunner.PlaybackInfo(
            hasSong = true, currentText = "晴天 - 周杰伦", queueSize = 3,
            playing = true, positionMs = 65_000L, durationMs = 269_000L, urlCacheSize = 2
        )
        var files: List<Pair<String, Long?>> = listOf(
            "libnode.so" to 4_500_000L,
            "libnode_exec.so" to 100_000L,
            "libc++_shared.so" to 2_000_000L
        )
        var nodeOk = true
        var nodeError: String? = null
        var scripts: List<String> = listOf("测试源")
        var missing = 0
        var toggles: Triple<Boolean, Boolean, Boolean> = Triple(true, false, true)
        var cacheOk = true
        var cacheInfo: CacheInfo? = CacheInfo(
            dataBytes = 3L * 1024 * 1024,
            imageBytes = 5L * 1024 * 1024,
            audioBytes = 7L * 1024 * 1024
        )
        var usableMb = 20_480L
        var notification = true
        var battery = true
    }

    private fun runner(f: Fakes = Fakes(), now: () -> Long = { 1_000L }) = FullSelfCheckRunner(
        runtimeInfo = { f.rt },
        directMode = { f.direct },
        serverUrl = { f.server },
        probeHost = { f.hostOk },
        probeSongName = { f.songName },
        loggedIn = { f.loggedIn },
        profileNickname = { f.nickname },
        platformAccounts = { f.accounts },
        serviceHealth = { f.health },
        playbackInfo = { f.playback },
        nativeFiles = { f.files },
        ensureNode = { f.nodeOk },
        nodeLastError = { f.nodeError },
        enabledScriptNames = { f.scripts },
        missingScriptCount = { f.missing },
        lyricToggles = { f.toggles },
        cacheProbe = { f.cacheOk },
        cacheInfo = { f.cacheInfo },
        usableMb = { f.usableMb },
        notificationGranted = { f.notification },
        batteryAllowed = { f.battery },
        now = now
    )

    private fun check(f: Fakes = Fakes(), now: () -> Long = { 1_000L }): List<SelfCheckItem> =
        runBlocking { runner(f, now).run() }

    private fun List<SelfCheckItem>.item(group: String, label: String): SelfCheckItem =
        first { it.group == group && it.label == label }

    @Test
    fun healthyRunCoversEightGroupsInOrderAndAllPass() {
        val items = check()

        val groups = items.map { it.group }.distinct()
        assertEquals(
            listOf("运行环境", "网络与接口", "平台账号", "播放内核", "Node 运行时", "音源与歌词源", "缓存与存储", "权限与后台"),
            groups
        )
        assertTrue("健康环境不应有非 Pass 项", items.all { it.level == SelfCheckLevel.Pass })
        assertEquals("1.4.0 (140)", items.item("运行环境", "应用版本").detail)
        assertEquals("播放中 1:05 / 4:29", items.item("播放内核", "播放器实例").detail.removePrefix("ExoPlayer 已创建 · "))
        assertTrue(items.item("运行环境", "CPU 架构").detail.contains("arm64-v8a"))
        assertEquals("4.3 MB", items.item("Node 运行时", "libnode.so").detail)
        assertTrue(items.item("缓存与存储", "缓存占用").detail.contains("音频 7 MB · 图像 5 MB · 数据 3 MB"))
        assertEquals("20.0 GB", items.item("缓存与存储", "可用空间").detail)
        assertEquals("1 个已启用 · 测试源", items.item("音源与歌词源", "音源脚本").detail)
    }

    @Test
    fun runtimeWarningsWhenMissingArm64OrHighHeap() {
        val f = Fakes().apply {
            rt = rt.copy(supportedAbis = listOf("x86_64"), heapUsedMb = 500L, heapMaxMb = 512L)
        }
        val items = check(f)

        val abi = items.item("运行环境", "CPU 架构")
        assertEquals(SelfCheckLevel.Warn, abi.level)
        assertTrue(abi.detail.contains("未提供 arm64-v8a，Node 音源不可用"))
        val heap = items.item("运行环境", "堆内存")
        assertEquals(SelfCheckLevel.Warn, heap.level)
        assertTrue(heap.detail.contains("97%"))
        assertTrue(heap.detail.contains("接近上限，可能被系统回收"))
    }

    @Test
    fun networkAccountAndServiceFailuresAreReportedPerItem() {
        val f = Fakes().apply {
            hostOk = false
            songName = null
            loggedIn = true
            nickname = null
            accounts = emptyList()
            health = null
        }
        val items = check(f, now = { t += 25; t })

        val host = items.item("网络与接口", "域名连通")
        assertEquals(SelfCheckLevel.Fail, host.level)
        assertEquals("music.163.com 不可达（25ms）", host.detail)
        assertEquals(SelfCheckLevel.Fail, items.item("网络与接口", "网易云接口").level)
        assertEquals("cookie 已失效，请重新扫码登录", items.item("网络与接口", "账号状态").detail)
        assertEquals(SelfCheckLevel.Warn, items.item("平台账号", "QQ / 酷狗").level)
        assertEquals(SelfCheckLevel.Warn, items.item("平台账号", "内置服务").level)
    }

    @Test
    fun notLoggedInAndProxyHostLabel() {
        val f = Fakes().apply {
            direct = false
            server = "https://music.example.com:8443/api"
            loggedIn = false
        }
        val items = check(f)

        val host = items.item("网络与接口", "域名连通")
        assertEquals(SelfCheckLevel.Pass, host.level)
        assertTrue(host.detail.startsWith("代理 music.example.com:8443 · "))
        val account = items.item("网络与接口", "账号状态")
        assertEquals(SelfCheckLevel.Warn, account.level)
        assertEquals("未登录 · 仅能匿名搜索与试听", account.detail)
    }

    @Test
    fun nodeFailureUsesLastErrorOrFallbackMessageAndMissingFileFails() {
        val f = Fakes().apply {
            nodeOk = false
            nodeError = "端口被占用"
            files = listOf("libnode.so" to null, "libnode_exec.so" to 100_000L)
        }
        val items = check(f, now = { t += 10; t })

        assertEquals(SelfCheckLevel.Fail, items.item("Node 运行时", "libnode.so").level)
        assertTrue(items.item("Node 运行时", "libnode.so").detail.contains("缺失"))
        val service = items.item("Node 运行时", "解析服务")
        assertEquals(SelfCheckLevel.Fail, service.level)
        assertEquals("端口被占用", service.detail)

        f.nodeError = null
        val fallback = check(f, now = { 500L }).item("Node 运行时", "解析服务")
        assertTrue(fallback.detail.contains("端口 32123 无响应"))
    }

    @Test
    fun scriptVerdictMapsToWarnOrFail() {
        val noScripts = Fakes().apply { scripts = emptyList() }
        val warnItem = check(noScripts).item("音源与歌词源", "音源脚本")
        assertEquals(SelfCheckLevel.Warn, warnItem.level)
        assertTrue(warnItem.detail.contains("回退官方接口"))

        val missing = Fakes().apply { missing = 2 }
        val failItem = check(missing).item("音源与歌词源", "音源脚本")
        assertEquals(SelfCheckLevel.Fail, failItem.level)
        assertTrue(failItem.detail.contains("2 个脚本文件缺失"))
    }

    @Test
    fun storageCacheAndPermissionWarnings() {
        val f = Fakes().apply {
            cacheOk = false
            cacheInfo = null
            usableMb = 100L
            notification = false
            battery = false
        }
        val items = check(f, now = { t += 7; t })

        val cache = items.item("缓存与存储", "缓存读写")
        assertEquals(SelfCheckLevel.Fail, cache.level)
        assertEquals("缓存目录不可写，设置里的清理功能会失效", cache.detail)
        assertNull("缓存信息读不到时不应产出缓存占用项", items.firstOrNull { it.label == "缓存占用" })
        val space = items.item("缓存与存储", "可用空间")
        assertEquals(SelfCheckLevel.Warn, space.level)
        assertTrue(space.detail.contains("空间不足，缓存与下载可能失败"))
        assertEquals(SelfCheckLevel.Warn, items.item("权限与后台", "通知权限").level)
        assertEquals(SelfCheckLevel.Warn, items.item("权限与后台", "后台常驻").level)
    }

    private var t = 0L
}