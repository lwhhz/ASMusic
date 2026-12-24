package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.Song
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 取流并同步品质状态：默认用目标音质、可显式覆盖音质；成功时返回地址并按开关写回实际档位；
 * 失败时返回 null 并按开关清空品质；关闭状态更新时只取地址不改播放状态。
 */
@RunWith(AndroidJUnit4::class)
class PlaybackUrlResolverTest {

    private fun song(id: Long = 3) =
        Song(id = id, name = "song-$id", artist = "a", durationMs = 1000L, sourceId = id.toString())

    private class Harness {
        var target = "lossless"
        var resolved: ResolvedStream? = ResolvedStream("https://stream", "hires")
        val log = CopyOnWriteArrayList<String>()
        var cleared = 0
        val marked = CopyOnWriteArrayList<String>()

        fun resolver() = PlaybackUrlResolver(
            targetQuality = {
                log += "target"
                target
            },
            resolveStream = { _, quality ->
                log += "resolve:$quality"
                resolved
            },
            onQualityUnavailable = {
                log += "clearQuality"
                cleared++
            },
            onScriptQuality = { level ->
                log += "mark:$level"
                marked += level
            }
        )

        companion object {
            // nothing
        }
    }

    @Test
    fun usesTargetQualityWhenNoOverrideGiven() = runBlocking {
        val h = Harness()
        val url = h.resolver().resolve(song())

        assertEquals("https://stream", url)
        assertEquals(listOf("target", "resolve:lossless", "mark:hires"), h.log.toList())
        assertEquals(listOf("hires"), h.marked.toList())
    }

    @Test
    fun explicitQualityOverridesTarget() = runBlocking {
        val h = Harness()
        val url = h.resolver().resolve(song(), qualityLevel = "standard")

        assertEquals("https://stream", url)
        assertEquals(listOf("resolve:standard", "mark:hires"), h.log.toList())
        assertTrue(h.log.none { it == "target" })
    }

    @Test
    fun failedResolveClearsQualityWhenUpdating() = runBlocking {
        val h = Harness().apply { resolved = null }
        val url = h.resolver().resolve(song())

        assertNull(url)
        assertEquals(1, h.cleared)
        assertTrue(h.marked.isEmpty())
        assertEquals(listOf("target", "resolve:lossless", "clearQuality"), h.log.toList())
    }

    @Test
    fun failedResolveLeavesStateAloneWhenNotUpdating() = runBlocking {
        val h = Harness().apply { resolved = null }
        val url = h.resolver().resolve(song(), updatePlaybackQuality = false)

        assertNull(url)
        assertEquals(0, h.cleared)
        assertTrue(h.marked.isEmpty())
        assertEquals(listOf("target", "resolve:lossless"), h.log.toList())
    }

    @Test
    fun successDoesNotTouchQualityStateWhenNotUpdating() = runBlocking {
        val h = Harness()
        val url = h.resolver().resolve(song(), updatePlaybackQuality = false)

        assertEquals("https://stream", url)
        assertEquals(0, h.cleared)
        assertTrue(h.marked.isEmpty())
        assertEquals(listOf("target", "resolve:lossless"), h.log.toList())
    }

    @Test
    fun explicitQualityWorksWithoutUpdatingState() = runBlocking {
        val h = Harness().apply { resolved = ResolvedStream("https://prefetch", "standard") }
        val url = h.resolver().resolve(song(id = 9), updatePlaybackQuality = false, qualityLevel = "exhigh")

        assertEquals("https://prefetch", url)
        assertEquals(listOf("resolve:exhigh"), h.log.toList())
    }
}