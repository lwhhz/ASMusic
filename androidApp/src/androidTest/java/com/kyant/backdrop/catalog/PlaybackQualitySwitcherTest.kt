package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.AudioQuality
import com.kyant.backdrop.catalog.appstore.music.MusicPlatform
import com.kyant.backdrop.catalog.appstore.music.PlaybackQualitySwitchGate
import com.kyant.backdrop.catalog.appstore.music.Song
import com.kyant.backdrop.catalog.appstore.music.SongQuality
import com.kyant.backdrop.catalog.appstore.music.platformKey
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

private fun song(id: Long, platform: MusicPlatform = MusicPlatform.Netease) =
    Song(id = id, name = "song-$id", artist = "a", durationMs = 200_000L, platform = platform, sourceId = id.toString())

/**
 * 手动切音质：本地 / 已下载只提示、成功时原地重建并保持暂停态与进度、未指定档位用默认、
 * 解析失败保留旧状态并提示、被更新请求 / 取消取代、切歌后旧结果不生效。
 */
@RunWith(AndroidJUnit4::class)
class PlaybackQualitySwitcherTest {

    private class Harness {
        var current: Song? = song(1)
        var downloaded: Set<String> = emptySet()
        var defaultQuality = "lossless"
        var positionMs = 30_000L
        var playing = false
        var resolve: suspend (Song, String) -> ResolvedStream? = { _, q -> ResolvedStream("https://x/$q", q) }
        val plays = CopyOnWriteArrayList<String>()
        val applied = CopyOnWriteArrayList<String>()
        val toasts = CopyOnWriteArrayList<String>()
        var writes = 0
        val scope = CoroutineScope(Dispatchers.Unconfined)
        private val gate = PlaybackQualitySwitchGate()

        fun switcher() = PlaybackQualitySwitcher(
            scope = scope,
            gate = gate,
            currentSong = { current },
            downloadedKeys = { downloaded },
            defaultQuality = { defaultQuality },
            resolveStream = { s, q -> resolve(s, q) },
            currentPositionMs = { positionMs },
            isPlaying = { playing },
            playUrl = { s, url, quality, autoPlay, startPos ->
                plays += "${s.id}|$url|$quality|$autoPlay|$startPos"
            },
            applyResult = { override, quality, pos, wasPlaying ->
                applied += "$override|${quality.level}|$pos|$wasPlaying"
            },
            writeSnapshot = { writes++ },
            toast = { toasts += it },
            failureMessage = { p -> "切音质失败:${p.label}" }
        ).also { sw = it }

        lateinit var sw: PlaybackQualitySwitcher
    }

    @Test
    fun localOrDownloadedSongOnlyToasts() {
        val h = Harness().apply { current = song(3, MusicPlatform.Local) }
        h.switcher().request("hires")

        assertEquals(listOf("本地文件使用保存时的音质"), h.toasts.toList())
        assertTrue(h.plays.isEmpty())

        val h2 = Harness().apply { downloaded = setOf(song(1).platformKey) }
        h2.switcher().request("hires")
        assertEquals(listOf("本地文件使用保存时的音质"), h2.toasts.toList())
        assertTrue(h2.plays.isEmpty())
    }

    @Test
    fun successfulSwitchReplaysInPlaceAndKeepsPausedState() {
        val h = Harness()
        h.switcher().request("hires")

        assertEquals("1|https://x/hires|hires|false|30000", h.plays.single())
        val expectedQuality = SongQuality(AudioQuality.from("hires")).level
        assertEquals("hires|$expectedQuality|30000|false", h.applied.single())
        assertEquals(1, h.writes)
        assertTrue(h.toasts.isEmpty())
    }

    @Test
    fun nullLevelUsesDefaultQuality() {
        val h = Harness().apply {
            defaultQuality = "exhigh"
            playing = true
            positionMs = -5L
        }
        h.switcher().request(null)

        assertEquals("1|https://x/exhigh|exhigh|true|0", h.plays.single())
        assertEquals("null|${SongQuality(AudioQuality.from("exhigh")).level}|0|true", h.applied.single())
    }

    @Test
    fun failedResolveKeepsOldStateAndToasts() {
        val h = Harness().apply { resolve = { _, _ -> null } }
        h.switcher().request("lossless")

        assertEquals(listOf("切音质失败:网易云音乐"), h.toasts.toList())
        assertTrue(h.plays.isEmpty())
        assertTrue(h.applied.isEmpty())
        assertEquals(0, h.writes)
    }

    @Test
    fun newerRequestSupersedesOlder() {
        runBlocking {
            val first = CompletableDeferred<ResolvedStream?>()
            val second = CompletableDeferred<ResolvedStream?>()
            val h = Harness().apply {
                resolve = { _, q -> if (q == "first") first.await() else second.await() }
            }
            val sw = h.switcher()

            sw.request("first")
            sw.request("second")
            second.complete(ResolvedStream("https://x/second", "second"))
            first.complete(ResolvedStream("https://x/first", "first"))

            assertEquals(listOf("1|https://x/second|second|false|30000"), h.plays.toList())
            assertEquals(1, h.writes)
        }
    }

    @Test
    fun cancelPreventsPendingResultFromApplying() {
        runBlocking {
            val pending = CompletableDeferred<ResolvedStream?>()
            val h = Harness().apply { resolve = { _, _ -> pending.await() } }
            val sw = h.switcher()

            sw.request("hires")
            sw.cancel()
            pending.complete(ResolvedStream("https://x/hires", "hires"))

            assertTrue(h.plays.isEmpty())
            assertTrue(h.applied.isEmpty())
            assertEquals(0, h.writes)
        }
    }

    @Test
    fun songChangedWhileResolvingIgnoresOldResult() {
        val h = Harness()
        h.resolve = { _, q ->
            h.current = song(9) // 解析期间切了歌
            ResolvedStream("https://x/$q", q)
        }
        h.switcher().request("hires")

        assertTrue(h.plays.isEmpty())
        assertTrue(h.applied.isEmpty())
        assertEquals(0, h.writes)
    }

    @Test
    fun noCurrentSongDoesNothing() {
        val h = Harness().apply { current = null }
        h.switcher().request("hires")

        assertTrue(h.plays.isEmpty())
        assertTrue(h.toasts.isEmpty())
    }
}