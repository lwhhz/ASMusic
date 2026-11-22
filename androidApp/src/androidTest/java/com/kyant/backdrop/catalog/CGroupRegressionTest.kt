package com.kyant.backdrop.catalog

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * 阶段 4 C 组（列表与歌单）的黑盒回归。
 *
 * 只依赖无障碍树里的文本与控件，不碰内部实现；断言失败时把当前界面截图写到
 * /sdcard/Android/data/com.asmusic.app/files/stage4/ 方便事后核对。
 *
 * 数据前提（当前测试设备上已存在）：本地歌单「周杰伦」1 首、网易云歌单「…喜欢的音乐」91 首、
 * 已下载曲目「otukare - 楽音」。
 */
@RunWith(AndroidJUnit4::class)
class CGroupRegressionTest {

    private val pkg = "com.asmusic.app"
    private val device: UiDevice
        get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val context
        get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val outDir: File by lazy {
        File(context.getExternalFilesDir(null), "stage4").apply { mkdirs() }
    }

    @Before
    fun bringToFront() {
        // 不能在这里 force-stop：instrumentation 与宿主应用同进程，force-stop 会把自己杀掉。
        device.executeShellCommand("am start -n $pkg/com.kyant.backdrop.catalog.MainActivity")
        device.wait(Until.hasObject(By.pkg(pkg).depth(0)), 20_000)
        Thread.sleep(1200)
        normalizeToTabBar()
    }

    @After
    fun leaveAtTabBar() {
        normalizeToTabBar()
    }

    /** 把应用带回一级标签页：反复返回，直到五个标签出现在屏幕底部。 */
    private fun normalizeToTabBar() {
        repeat(4) {
            if (hasTabBar()) return
            device.pressBack()
            Thread.sleep(600)
        }
    }

    private fun hasTabBar(): Boolean {
        val h = device.displayHeight
        val labels = listOf("今天", "新歌", "我的", "统计", "搜索")
        return labels.any { label ->
            device.findObjects(By.text(label)).any { it.visibleBounds.bottom > h * 0.85 }
        }
    }

    private fun shot(name: String) {
        val bmp: Bitmap = device.takeScreenshot() ?: return
        FileOutputStream(File(outDir, name + ".png")).use {
            bmp.compress(Bitmap.CompressFormat.PNG, 90, it)
        }
    }

    private fun find(text: String, timeout: Long = 8000): UiObject2? =
        device.wait(Until.findObject(By.text(text)), timeout)

    private fun mustFind(text: String, timeout: Long = 8000): UiObject2 =
        find(text, timeout) ?: run {
            shot("fail-" + text.replace(Regex("[^a-zA-Z0-9]"), "_"))
            throw AssertionError("找不到文本：$text")
        }

    private fun clickText(text: String, timeout: Long = 8000) {
        mustFind(text, timeout).click()
        Thread.sleep(500)
    }

    /** 把列表拉回顶部：向下拖几次。 */
    private fun scrollToTop(times: Int = 5) {
        repeat(times) {
            device.swipe(540, 700, 540, 1900, 20)
            Thread.sleep(350)
        }
        Thread.sleep(500)
    }

    private fun findTolerant(text: String, timeout: Long = 1200): UiObject2? =
        device.wait(Until.findObject(By.textContains(text)), timeout)

    /** 先找（允许包含匹配）；找不到就上下两个方向各滑几次再找。 */
    private fun scrollFind(text: String, swipes: Int = 3): UiObject2? {
        findTolerant(text, 1500)?.let { return it }
        repeat(swipes) {
            device.swipe(540, 1600, 540, 800, 20)
            Thread.sleep(600)
            findTolerant(text, 1200)?.let { return it }
        }
        repeat(swipes + 2) {
            device.swipe(540, 800, 540, 1700, 20)
            Thread.sleep(600)
            findTolerant(text, 1200)?.let { return it }
        }
        return findTolerant(text, 800)
    }

    private fun clickScroll(text: String) {
        val node = scrollFind(text) ?: run {
            shot("fail-" + text.replace(Regex("[^a-zA-Z0-9]"), "_"))
            throw AssertionError("滚动后仍找不到文本：$text")
        }
        node.click()
        Thread.sleep(500)
    }

    /**
     * 往对话框输入框写值：直接 setText 不会弹输入法；只有真的弹了输入法才按一次返回收键盘。
     */
    private fun setDialogText(value: String, confirmLabel: String) {
        val field = device.wait(Until.findObject(By.clazz("android.widget.EditText")), 6000)
            ?: throw AssertionError("对话框里没有输入框")
        field.text = value
        Thread.sleep(500)
        if (find(confirmLabel, 2500) == null) {
            device.pressBack()
            Thread.sleep(500)
        }
    }

    /** 底部标签：取 y 靠下的那个同名节点，避开页面大标题。 */
    private fun tapTab(label: String) {
        val h = device.displayHeight
        val nodes = device.findObjects(By.text(label))
        val tab = nodes.lastOrNull { it.visibleBounds.bottom > h * 0.85 }
            ?: nodes.lastOrNull()
            ?: throw AssertionError("找不到标签：$label")
        tab.click()
        Thread.sleep(900)
    }

    private fun has(text: String, timeout: Long = 3000, contains: Boolean = false): Boolean =
        device.wait(
            if (contains) Until.hasObject(By.textContains(text)) else Until.hasObject(By.text(text)),
            timeout
        )

    private fun back() {
        device.pressBack()
        Thread.sleep(500)
    }

    /** 本地音乐首次进入会请求媒体权限：点掉应用说明与系统对话框。 */
    private fun grantMediaIfAsked() {
        if (has("允许访问音乐", 3000)) {
            clickText("允许访问音乐")
            Thread.sleep(1500)
            find("始终允许", 4000)?.click() ?: find("允许", 4000)?.click()
            Thread.sleep(2000)
        }
    }

    @Test
    fun c1_mineEntriesOpen() {
        tapTab("我的")
        val markers = listOf(
            "账号与登录" to "音乐平台",
            "设置" to "默认音质",
            "本地音乐" to "刷新",
            "已下载" to "刷新"
        )
        for ((entry, marker) in markers) {
            clickText(entry)
            Thread.sleep(1500)
            grantMediaIfAsked()
            assertTrue("「$entry」打开后未看到「$marker」", has(marker, 6000, contains = true))
            shot("c1-" + entry)
            back()
            Thread.sleep(800)
        }
    }

    @Test
    fun c2_localPlaylistLifecycle() {
        tapTab("我的")
        clickText("新建")
        setDialogText("qa-tmp", "创建")
        clickText("创建")
        Thread.sleep(1500)
        assertTrue("新建后列表里没有 qa-tmp", has("qa-tmp", 6000, contains = true))
        shot("c2-created")

        clickText("qa-tmp")
        Thread.sleep(1200)
        clickText("改名")
        setDialogText("qa-renamed", "保存")
        clickText("保存")
        Thread.sleep(1500)
        assertTrue("改名后标题仍是旧名", has("qa-renamed", 6000, contains = true))
        shot("c2-renamed")

        clickText("删除")
        assertTrue("没有出现删除确认", has("删除这个本地歌单？", 6000, contains = true))
        val dialogDelete = device.findObjects(By.text("删除"))
            .lastOrNull { it.visibleBounds.centerY() > device.displayHeight / 3 }
            ?: throw AssertionError("确认对话框里没有删除按钮")
        dialogDelete.click()
        Thread.sleep(1500)
        assertFalse("删除后仍能看到该歌单", has("qa-renamed", 2500, contains = true))
        shot("c2-deleted")
    }

    /**
     * 已知失败项（缺陷待修）：进入管理模式后「全选」点不动、批量操作栏在屏幕上不可见。
     * 已确认的现象：管理模式能进入、行内复选框存在，但底部的批量操作栏被一体化底栏的
     * 播放器行遮住（截图为证）；点在「全选」位置上不会改变选中计数。
     * 缺陷修复前该用例保持红色，修复后应自动转绿。
     */
    @Test
    fun c3_manageModeSelectAll() {
        tapTab("我的")
        scrollToTop()
        clickScroll("周杰伦")
        Thread.sleep(1200)
        assertTrue("歌单页没有管理入口", has("管理", 6000))
        clickText("管理")
        assertTrue("管理模式没有全选", has("全选", 4000))
        shot("c3-manage")
        clickText("全选")
        Thread.sleep(800)
        assertTrue("全选后没有出现「已选 1 首」", has("已选 1 首", 4000, contains = true))
        shot("c3-select-all")
        clickText("完成")
    }

    @Test
    fun c5_onlinePlaylistReadOnly() {
        tapTab("我的")
        scrollToTop()
        clickScroll("KIKO_CAT_canony喜欢的音乐")
        assertTrue("在线歌单没有加载出 91 首", has("共 91 首", 12000, contains = true))
        shot("c5-online")
        assertFalse("在线歌单不该有改名", device.findObjects(By.text("改名")).isNotEmpty())
        assertFalse("在线歌单不该有删除", device.findObjects(By.text("删除")).isNotEmpty())
        back()
    }

    @Test
    fun c7_localMusicList() {
        tapTab("我的")
        clickText("本地音乐")
        Thread.sleep(2000)
        grantMediaIfAsked()
        assertTrue("本地音乐页没有刷新入口", has("刷新", 6000, contains = true))
        val texts = device.findObjects(By.clazz("android.widget.TextView"))
        assertTrue("本地音乐列表内容过少（" + texts.size + " 个文本节点）", texts.size >= 6)
        shot("c7-local")
        back()
    }

    @Test
    fun c8_downloadsList() {
        tapTab("我的")
        clickText("已下载")
        Thread.sleep(1500)
        assertTrue("已下载页没有刷新入口", has("刷新", 6000, contains = true))
        assertTrue("已下载页没有看到 otukare", has("otukare", 5000, contains = true))
        shot("c8-downloads")
        back()
    }
}
