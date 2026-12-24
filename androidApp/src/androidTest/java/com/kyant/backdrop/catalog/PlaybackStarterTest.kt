package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.MusicPlatform
import com.kyant.backdrop.catalog.appstore.music.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 单曲起播流程：先清理并立即记账、本地文件直播并补 seek、本地不可读提示、完整缓存跳过解析、
 * 解析失败提示、waitForCache 先整首缓冲、被更新起播取代后丢弃结果。
 */
@RunWith(AndroidJUnit4::class)
class PlaybackStarterTest {

    private class FakeOutput(private val log: MutableList<String>) : PlaybackOutput {
        var cached = false
        var afterCacheCheck: () -> Unit = {}
        override fun stopNow() { log += "stopNow" }
        override fun playLocal(song: Song, uri: String) { log += "playLocal:$uri" }
        override fun playCached(song: Song, quality: String) { log += "playCached:$quality" }
        override fun playUrl(song: Song, url: String, quality: String) { log += "playUrl:$url:$quality" }
        override fun seek(ms: Long) { log += "seek:$ms" }
        override suspend fun hasCompleteCache(songId: Long, quality: String, sizeBytes: Long): Boolean {
            log += "hasCompleteCache:$quality"
            afterCacheCheck()
            return cached
        }
        override suspend fun prefetchToCache(songId: Long, quality: String, url: String) {
            log += "prefetchToCache:$url"
        }
    }

    private class Harness {
        val log = CopyOnWriteArrayList<String>()
        val output = FakeOutput(log)
        var localUri: String? = null
        var url: String? = "https://example.com/a.mp3"
        var quality = "lossless"
        var waitForCache = false
        var token = 0
        var job: Job? = null
        var pendingSeek: Long? = null
        var failure = "无法播放"
        val unavailable = CopyOnWriteArrayList<String>()
        var onLocalUri: () -> Unit = {}
        var onResolve: () -> Unit = {}
        var clock = 1_000L

        fun starter(scope: CoroutineScope) = PlaybackStarter(
            scope = scope,
            output = output,
            cancelQualitySwitch = { log += "cancelQualitySwitch" },
            cancelPlayJob = { log += "cancelPlayJob" },
            cancelPrefetch = { log += "cancelPrefetch" },
            setPlayJob = { job = it },
            nextToken = { ++token },
            currentToken = { token },
            beginProgressSession = { log += "beginProgressSession" },
            markStarted = { log += "markStarted" },
            clearPendingSeek = { pendingSeek = null; log += "clearPendingSeek" },
            takePendingSeek = { pendingSeek.also { pendingSeek = null } },
            prefetchSong = { log += "prefetch" },
            localPlaybackUri = { onLocalUri(); localUri },
            targetQuality = { quality },
            beforeResolve = { log += "beforeResolve" },
            resolveUrl = { onResolve(); url },
            shouldWaitForCache = { waitForCache },
            failureMessage = { failure },
            onPlaybackUnavailable = { unavailable += it; log += "unavailable" },
            onStreamPlayed = { log += "onStreamPlayed" },
            timingLog = { line -> log += "timing:$line" },
            now = { clock }
        )
    }

    private fun song(id: Long = 1, platform: MusicPlatform = MusicPlatform.Netease) =
        Song(id = id, name = "song-$id", artist = "artist-$id", durationMs = 180_000L, platform = platform)

    private fun run(h: Harness, song: Song = song()): Harness = runBlocking {
        h.starter(this).start(song)
        h.job?.join()
        h
    }

    @Test
    fun startCancelsAndMarksStartedBeforeAsyncWork() {
        val h = run(Harness())

        val head = h.log.takeWhile { it != "prefetch" && !it.startsWith("hasCompleteCache") }
        assertEquals(
            listOf(
                "cancelQualitySwitch", "cancelPlayJob", "cancelPrefetch", "stopNow",
                "beginProgressSession", "markStarted", "clearPendingSeek", "beforeResolve"
            ),
            head
        )
        assertTrue(h.log.contains("prefetch"))
    }

    @Test
    fun localFilePlaysDirectlyAndAppliesSeekArrivedWhileResolving() {
        val h = Harness().apply {
            localUri = "file:///music/a.flac"
            onLocalUri = { pendingSeek = 42_000L }
        }
        run(h)

        val local = h.log.indexOf("playLocal:file:///music/a.flac")
        assertTrue(local >= 0)
        assertEquals("seek:42000", h.log[local + 1])
        assertTrue(h.log.none { it.startsWith("hasCompleteCache") || it.startsWith("playUrl") })
    }

    @Test
    fun unreadableLocalSongReportsUnavailable() {
        val h = run(Harness(), song = song(platform = MusicPlatform.Local))

        assertEquals(listOf("无法读取本地歌曲，请重新扫描音乐库"), h.unavailable.toList())
        assertTrue(h.log.none { it.startsWith("playUrl") || it.startsWith("playLocal") })
    }

    @Test
    fun completeCacheSkipsResolutionAndStillSchedulesPrefetch() {
        val h = Harness()
        h.output.cached = true
        h.output.afterCacheCheck = { h.pendingSeek = 5_000L }
        run(h)

        assertTrue(h.log.contains("playCached:lossless"))
        assertTrue(h.log.contains("onStreamPlayed"))
        assertTrue(h.log.contains("seek:5000"))
        assertTrue(h.log.none { it.startsWith("playUrl") || it.startsWith("timing:start song=1 resolve=") })
        val timing = h.log.single { it.contains("cacheCheck=") }
        assertTrue(timing.contains("cached=true"))
    }

    @Test
    fun missingUrlReportsFailureMessage() {
        val h = Harness().apply {
            url = null
            failure = "取流失败"
        }
        run(h)

        assertEquals(listOf("取流失败"), h.unavailable.toList())
        assertTrue(h.log.none { it.startsWith("playUrl") || it == "onStreamPlayed" })
        val timing = h.log.single { it.contains("resolve=") }
        assertTrue(timing.endsWith("url=null"))
    }

    @Test
    fun waitForCacheBuffersBeforePlayUrl() {
        val h = Harness().apply { waitForCache = true }
        run(h)

        val buffer = h.log.indexOf("prefetchToCache:https://example.com/a.mp3")
        val play = h.log.indexOf("playUrl:https://example.com/a.mp3:lossless")
        assertTrue(buffer >= 0 && play > buffer)
        assertTrue(h.log.contains("onStreamPlayed"))
        val timing = h.log.single { it.contains("resolve=") }
        assertTrue(timing.endsWith("url=ok"))
    }

    @Test
    fun newerStartSupersedesStaleResolution() {
        val h = Harness().apply {
            onResolve = { token++ } // 解析期间又点了一首
        }
        run(h)

        assertFalse("被取代的起播不应播放", h.log.any { it.startsWith("playUrl") })
        assertTrue(h.log.none { it == "onStreamPlayed" })
    }
}