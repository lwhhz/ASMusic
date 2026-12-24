package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.MusicPlatform
import com.kyant.backdrop.catalog.appstore.music.MusicState
import com.kyant.backdrop.catalog.appstore.music.Song
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 平台索引的恢复 / 导出 / 限流落盘。
 *
 * 重点是三件事：重启后能识别非网易云歌曲、落盘条数截断到最新 500 条、
 * 并发搜索触发的“记住歌曲”不会同时写多份设置。
 */
@RunWith(AndroidJUnit4::class)
class PlatformIndexStoreTest {

    private fun song(id: Long, platform: MusicPlatform) = Song(
        id = id,
        name = "曲目 $id",
        artist = "测试歌手",
        platform = platform,
        sourceId = "src-$id"
    )

    @Test
    fun encodeThenRestoreKeepsPlatformAndSourceId() {
        var backing = ""
        val store = PlatformIndexStore(read = { backing }, write = { backing = it })
        val state = MusicState()
        state.rememberPlatform(101L, MusicPlatform.QQMusic, "qq-101")
        state.rememberPlatform(102L, MusicPlatform.Kugou, "kg-102")
        state.rememberPlatform(103L, MusicPlatform.Netease, "wy-103")

        val json = store.encode(state)
        assertEquals(3, JSONArray(json).length())

        val restored = MusicState()
        PlatformIndexStore(read = { json }, write = {}).restore(restored)

        assertEquals(3, restored.platformIndex.size)
        assertEquals(MusicPlatform.QQMusic, restored.platformIndex[101L]?.platform)
        assertEquals("qq-101", restored.platformIndex[101L]?.sourceId)
        assertEquals(MusicPlatform.Kugou, restored.platformIndex[102L]?.platform)
        assertEquals("kg-102", restored.platformIndex[102L]?.sourceId)
        assertEquals(MusicPlatform.Netease, restored.platformIndex[103L]?.platform)
    }

    @Test
    fun restoreIgnoresBrokenEntriesAndUnknownPlatforms() {
        val json = """
            [
              {"id": 1, "p": "tx", "s": "ok"},
              {"id": 0, "p": "tx", "s": "zero-id"},
              {"id": 2, "p": "unknown", "s": "bad-platform"},
              "not-an-object"
            ]
        """.trimIndent()
        val state = MusicState()
        PlatformIndexStore(read = { json }, write = {}).restore(state)

        assertEquals(1, state.platformIndex.size)
        assertEquals("ok", state.platformIndex[1L]?.sourceId)
        assertNull(state.platformIndex[2L])

        // 坏 JSON 不能抛异常，也不影响已有状态
        PlatformIndexStore(read = { "{broken" }, write = {}).restore(state)
        assertEquals(1, state.platformIndex.size)
    }

    @Test
    fun encodeKeepsOnlyNewestFiveHundredEntries() {
        val state = MusicState()
        for (id in 0L until 520L) {
            state.rememberPlatform(1000L + id, MusicPlatform.QQMusic, "s-$id")
        }

        val arr = JSONArray(PlatformIndexStore(read = { "" }, write = {}).encode(state))

        assertEquals(PlatformIndexStore.MAX_PERSISTED, arr.length())
        assertEquals(1000L + 20L, arr.getJSONObject(0).optLong("id"))
        assertEquals(1000L + 519L, arr.getJSONObject(arr.length() - 1).optLong("id"))
    }

    @Test
    fun neteaseSongsDoNotTriggerWrites() {
        var writes = 0
        var clock = 1_000_000L
        val store = PlatformIndexStore(read = { "" }, write = { writes++ }, now = { clock })
        val state = MusicState()

        state.rememberPlatform(1L, MusicPlatform.Netease, "wy-1")
        store.onSongRemembered(state, song(1L, MusicPlatform.Netease))

        assertEquals(0, writes)
    }

    @Test
    fun nonNeteaseWritesAreThrottledToThirtySeconds() {
        var backing = ""
        var writes = 0
        var clock = 1_000_000L
        val store = PlatformIndexStore(
            read = { backing },
            write = { backing = it; writes++ },
            now = { clock }
        )
        val state = MusicState()

        state.rememberPlatform(11L, MusicPlatform.QQMusic, "qq-11")
        store.onSongRemembered(state, song(11L, MusicPlatform.QQMusic))
        assertEquals(1, writes)
        assertTrue(backing.contains("qq-11"))

        // 10 秒后再记住一首：仍在 30 秒限流窗口内，不写盘
        clock += 10_000L
        state.rememberPlatform(12L, MusicPlatform.Kugou, "kg-12")
        store.onSongRemembered(state, song(12L, MusicPlatform.Kugou))
        assertEquals(1, writes)
        assertTrue(!backing.contains("kg-12"))

        // 满 30 秒后写入包含最新条目的完整索引
        clock += 20_000L
        store.onSongRemembered(state, song(12L, MusicPlatform.Kugou))
        assertEquals(2, writes)
        assertTrue(backing.contains("kg-12"))
        assertTrue(backing.contains("qq-11"))
    }

    @Test
    fun concurrentRememberOnlyWritesOncePerWindow() {
        val writes = AtomicInteger(0)
        val clock = 2_000_000L
        val store = PlatformIndexStore(
            read = { "" },
            write = { writes.incrementAndGet() },
            now = { clock }
        )
        val state = MusicState()
        val threads = 8
        val ready = CountDownLatch(1)
        val done = CountDownLatch(threads)
        val pool = Executors.newFixedThreadPool(threads)

        repeat(threads) { t ->
            pool.execute {
                try {
                    ready.await()
                    val id = 5000L + t
                    state.rememberPlatform(id, MusicPlatform.QQMusic, "s-$id")
                    store.onSongRemembered(state, song(id, MusicPlatform.QQMusic))
                } finally {
                    done.countDown()
                }
            }
        }
        ready.countDown()
        assertTrue(done.await(30, TimeUnit.SECONDS))
        pool.shutdownNow()

        assertEquals(1, writes.get())
    }
}