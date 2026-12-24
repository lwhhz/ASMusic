package com.kyant.backdrop.catalog

import androidx.compose.ui.graphics.ImageBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.MusicBridge
import com.kyant.backdrop.catalog.appstore.music.MusicServices
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 全局 [MusicServices] 的桥接实例只能经 install/reset 替换。
 *
 * 桥接在 PlaybackService / 后台线程创建和释放，UI 与播放线程持续读取；这里验证
 * 替换后对所有线程立即可见，并且并发读写在任何时刻都拿到非空实例。
 */
@RunWith(AndroidJUnit4::class)
class MusicServicesTest {

    @After
    fun tearDown() {
        MusicServices.resetBridge()
        MusicServices.installWindowSnapshot(null)
    }

    @Test
    fun installAndResetReplaceBridge() {
        val first = object : MusicBridge {}
        val second = object : MusicBridge {}

        MusicServices.installBridge(first)
        assertSame(first, MusicServices.bridge)

        MusicServices.installBridge(second)
        assertSame(second, MusicServices.bridge)

        MusicServices.resetBridge()
        assertNotNull(MusicServices.bridge)
        assertTrue(MusicServices.bridge !== second)
    }

    @Test
    fun concurrentReadsAndInstallsNeverObserveNull() {
        val markers = List(4) { object : MusicBridge {} }
        val stop = AtomicBoolean(false)
        val errors = CopyOnWriteArrayList<String>()
        val readers = 4
        val pool = Executors.newFixedThreadPool(readers + 1)

        repeat(readers) {
            pool.execute {
                try {
                    while (!stop.get()) {
                        val current: MusicBridge? = MusicServices.bridge
                        if (current == null) errors.add("bridge 读取为 null")
                    }
                } catch (t: Throwable) {
                    errors.add(t.toString())
                }
            }
        }
        val writer = pool.submit {
            repeat(20_000) { i ->
                if (i % 5 == 0) MusicServices.resetBridge()
                else MusicServices.installBridge(markers[i % markers.size])
            }
            MusicServices.installBridge(markers[3])
        }

        writer.get(30, TimeUnit.SECONDS)
        stop.set(true)
        pool.shutdown()
        assertTrue("读取线程未退出", pool.awaitTermination(10, TimeUnit.SECONDS))

        assertTrue("并发访问异常: $errors", errors.isEmpty())
        assertSame(markers[3], MusicServices.bridge)
    }

    @Test
    fun windowSnapshotInstallAndClear() {
        val capture: (onDone: (ImageBitmap?) -> Unit) -> Unit = {}

        MusicServices.installWindowSnapshot(capture)
        assertSame(capture, MusicServices.captureWindowSnapshot)

        MusicServices.installWindowSnapshot(null)
        assertNull(MusicServices.captureWindowSnapshot)
    }
}