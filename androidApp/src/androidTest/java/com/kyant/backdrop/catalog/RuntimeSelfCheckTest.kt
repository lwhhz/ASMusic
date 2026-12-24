package com.kyant.backdrop.catalog

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.SelfCheckItem
import com.kyant.backdrop.catalog.appstore.music.SelfCheckLevel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * 运行环境快速自检：脚本启用/缺失文件（含 id 清洗）、Node 可执行文件与健康检查、
 * 通知与后台权限各失败分支的文案与通过状态。
 */
@RunWith(AndroidJUnit4::class)
class RuntimeSelfCheckTest {

    private lateinit var root: File
    private lateinit var sourcesDir: File
    private lateinit var executable: File

    @Before
    fun setUp() {
        root = File(ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir, "selfcheck_${System.nanoTime()}")
        sourcesDir = File(root, "node_sources").apply { mkdirs() }
        executable = File(root, "libnode_exec.so")
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun script(id: String, name: String = "脚本$id", enabled: Boolean = true) =
        AppConfig.ScriptRecord(
            id = id,
            name = name,
            version = "1.0",
            description = "",
            enabled = enabled,
            content = "// js"
        )

    private class Fakes {
        var enabled: List<AppConfig.ScriptRecord> = emptyList()
        var ensureNode: () -> Boolean = { true }
        var lastError: () -> String? = { null }
        var notification: () -> Boolean = { true }
        var battery: () -> Boolean = { true }
        val ensureCalls = AtomicInteger(0)
    }

    private fun check(f: Fakes): List<SelfCheckItem> = RuntimeSelfCheck(
        enabledScripts = { f.enabled },
        nodeExecutable = executable,
        sourcesDir = sourcesDir,
        ensureNode = { f.ensureCalls.incrementAndGet(); f.ensureNode() },
        nodeLastError = f.lastError,
        notificationPermissionGranted = f.notification,
        batteryUnrestricted = f.battery
    ).checkRuntime()

    private fun List<SelfCheckItem>.byLabel(label: String): SelfCheckItem =
        first { it.label == label }

    @Test
    fun allHealthyReportsSixPassingItemsInOrder() {
        executable.writeText("bin")
        sourcesDir.resolve("abc.js").writeText("// js")
        val f = Fakes().apply { enabled = listOf(script("abc", "源A"), script("def", "源B")) }
        sourcesDir.resolve("def.js").writeText("// js")

        val items = check(f)

        assertEquals(
            listOf("JS 音源脚本", "Node 可执行文件", "音源文件", "Node 解析服务", "通知权限", "后台常驻权限"),
            items.map { it.label }
        )
        assertTrue(items.all { it.ok })
        assertTrue(items.all { it.level == SelfCheckLevel.Pass })
        assertEquals("2 个已启用 · 源A, 源B", items.byLabel("JS 音源脚本").detail)
        assertEquals("已安装", items.byLabel("Node 可执行文件").detail)
        assertEquals("全部脚本文件可读", items.byLabel("音源文件").detail)
        assertEquals("健康检查通过", items.byLabel("Node 解析服务").detail)
        assertEquals("系统媒体控制可用", items.byLabel("通知权限").detail)
        assertEquals("完全允许后台行为", items.byLabel("后台常驻权限").detail)
        assertEquals(1, f.ensureCalls.get())
    }

    @Test
    fun noEnabledScriptsIsOkWithHint() {
        executable.writeText("bin")
        val f = Fakes().apply { enabled = emptyList() }

        val items = check(f)

        val js = items.byLabel("JS 音源脚本")
        assertTrue(js.ok)
        assertEquals("未启用（网易云歌曲自动回退官方接口）", js.detail)
        val files = items.byLabel("音源文件")
        assertTrue(files.ok)
        assertEquals("全部脚本文件可读", files.detail)
    }

    @Test
    fun missingScriptFilesAreCountedWithSanitizedIds() {
        executable.writeText("bin")
        // id 含非法字符：落盘文件名应清洗为 foo_bar.js / bad_id.js
        sourcesDir.resolve("foo_bar.js").writeText("// js")
        val f = Fakes().apply {
            enabled = listOf(script("foo/bar", "A"), script("bad id", "B"), script("disabled", enabled = false))
        }

        val files = check(f).byLabel("音源文件")

        assertFalse(files.ok)
        assertEquals(SelfCheckLevel.Fail, files.level)
        assertEquals("1 个脚本文件缺失，可一键修复", files.detail)
    }

    @Test
    fun missingNodeExecutableIsReported() {
        // 不创建 executable
        sourcesDir.resolve("abc.js").writeText("// js")
        val f = Fakes().apply { enabled = listOf(script("abc")) }

        val item = check(f).byLabel("Node 可执行文件")

        assertFalse(item.ok)
        assertEquals("缺少 libnode_exec.so", item.detail)
    }

    @Test
    fun unhealthyNodeUsesLastErrorOrDefaultMessage() {
        executable.writeText("bin")
        val f = Fakes().apply { ensureNode = { false }; lastError = { null } }

        val defaultItem = check(f).byLabel("Node 解析服务")
        assertFalse(defaultItem.ok)
        assertEquals("未启动或端口 32123 无响应", defaultItem.detail)

        f.lastError = { "端口 32123 被占用" }
        val customItem = check(f).byLabel("Node 解析服务")
        assertFalse(customItem.ok)
        assertEquals("端口 32123 被占用", customItem.detail)
    }

    @Test
    fun notificationAndBatteryFailuresShowActionableHints() {
        executable.writeText("bin")
        val f = Fakes().apply {
            notification = { false }
            battery = { false }
        }

        val items = check(f)

        val notif = items.byLabel("通知权限")
        assertFalse(notif.ok)
        assertEquals("通知被关闭，媒体控制可能不可见", notif.detail)
        val battery = items.byLabel("后台常驻权限")
        assertFalse(battery.ok)
        assertEquals("建议设为无限制，避免解析服务被回收", battery.detail)
        // 其他项仍为通过
        assertTrue(items.byLabel("Node 解析服务").ok)
    }
}