package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.MusicPlatform
import com.kyant.backdrop.catalog.appstore.music.Song
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 下一首缓存预热：开关 / 计费网络 / 本地或已下载 / 已有完整缓存 / 取流失败各自跳过，
 * 条件都满足时按当前音质取流并交给播放器预热，不改变正在播放的内容。
 */
@RunWith(AndroidJUnit4::class)
class PlaybackPrefetcherTest {

    private fun song(id: Long = 7, platform: MusicPlatform = MusicPlatform.Netease) =
        Song(id = id, name = "song-$id", artist = "a", durationMs = 1000L, platform = platform, sourceId = id.toString())

    private class Harness {
        var enabled = true
        var unmetered = true
        var localOrDownloaded = false
        var quality = "lossless"
        var complete = false
        var url: String? = "https://stream"
        val resolved = CopyOnWriteArrayList<Song>()
        val warmed = CopyOnWriteArrayList<String>()
        val log = CopyOnWriteArrayList<String>()

        fun prefetcher() = PlaybackPrefetcher(
            prefetchEnabled = {
                log += "enabled"
                enabled
            },
            unmetered = {
                log += "unmetered"
                unmetered
            },
            isLocalOrDownloaded = {
                log += "localOrDownloaded"
                localOrDownloaded
            },
            targetQuality = {
                log += "quality"
                quality
            },
            hasCompleteCache = { _, q ->
                log += "hasCache:$q"
                complete
            },
            resolveUrl = { s ->
                log += "resolve"
                resolved += s
                url
            },
            prefetchToCache = { id, q, u ->
                log += "warm"
                warmed += "$id|$q|$u"
            }
        )
    }

    @Test
    fun disabledSkipsWithoutAnyOtherCheck() = runBlocking {
        val h = Harness().apply { enabled = false }
        h.prefetcher().prefetch(song())

        assertEquals(listOf("enabled"), h.log.toList())
        assertTrue(h.warmed.isEmpty())
    }

    @Test
    fun meteredNetworkSkips() = runBlocking {
        val h = Harness().apply { unmetered = false }
        h.prefetcher().prefetch(song())

        assertEquals(listOf("enabled", "unmetered"), h.log.toList())
        assertTrue(h.resolved.isEmpty())
        assertTrue(h.warmed.isEmpty())
    }

    @Test
    fun localOrDownloadedSongSkips() = runBlocking {
        val h = Harness().apply { localOrDownloaded = true }
        h.prefetcher().prefetch(song())

        assertEquals(listOf("enabled", "unmetered", "localOrDownloaded"), h.log.toList())
        assertTrue(h.resolved.isEmpty())
        assertTrue(h.warmed.isEmpty())
    }

    @Test
    fun completeCacheSkipsResolve() = runBlocking {
        val h = Harness().apply { complete = true }
        h.prefetcher().prefetch(song())

        assertEquals(listOf("enabled", "unmetered", "localOrDownloaded", "quality", "hasCache:lossless"), h.log.toList())
        assertTrue(h.resolved.isEmpty())
        assertTrue(h.warmed.isEmpty())
    }

    @Test
    fun resolveFailureSkipsWarm() = runBlocking {
        val h = Harness().apply { url = null }
        h.prefetcher().prefetch(song())

        assertEquals(1, h.resolved.size)
        assertTrue(h.warmed.isEmpty())
    }

    @Test
    fun successWarmsCacheWithResolvedUrlAndCurrentQuality() = runBlocking {
        val h = Harness().apply { quality = "hires" }
        val target = song(id = 42)
        h.prefetcher().prefetch(target)

        assertEquals(listOf(target), h.resolved.toList())
        assertEquals(listOf("42|hires|https://stream"), h.warmed.toList())
        assertEquals("warm", h.log.last())
    }
}