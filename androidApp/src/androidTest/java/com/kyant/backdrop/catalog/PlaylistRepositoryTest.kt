package com.kyant.backdrop.catalog

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.Fixtures
import com.kyant.backdrop.catalog.appstore.music.Playlist
import com.kyant.backdrop.catalog.appstore.music.PlaylistKind
import com.kyant.backdrop.catalog.appstore.music.Song
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * 歌单歌曲查询：虚拟卡片从今日卡片取歌、真实歌单缓存命中后台刷新、
 * 未命中写缓存、空列表不写缓存、失败回落过期缓存或无缓存时报错。
 */
@RunWith(AndroidJUnit4::class)
class PlaylistRepositoryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val cache = MusicCache(context)

    @Before
    fun clearTestEntries() {
        (930001L..930010L).forEach { sha1File("pl:$it").delete() }
    }

    private fun sha1File(key: String): File {
        val name = MessageDigest.getInstance("SHA-1").digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(File(context.filesDir, "music_cache/data"), "$name.json")
    }

    private fun ageEntry(key: String, ageMs: Long) {
        val file = sha1File(key)
        val envelope = JSONObject(file.readText()).put("t", System.currentTimeMillis() - ageMs)
        file.writeText(envelope.toString())
    }

    private fun song(id: Long, name: String = "s$id") =
        Song(id = id, name = name, artist = "artist$id")

    private class Fakes {
        val fetchCalls = CopyOnWriteArrayList<Long>()
        val refreshKeys = CopyOnWriteArrayList<String>()
        var todayCards: List<Playlist> = emptyList()
        var fetch: suspend (Long) -> List<Song>? = { null }
    }

    private fun repo(f: Fakes) = PlaylistRepository(
        readCache = { key, maxAgeMs -> cache.read(key, maxAgeMs) },
        writeCache = { key, data -> cache.write(key, data) },
        refreshInBackground = { key, fetch ->
            f.refreshKeys.add(key)
            // 测试里同步执行后台刷新，便于断言缓存内容
            runBlocking { fetch()?.let { cache.write(key, songsToJson(it)) } }
        },
        todayCards = { f.todayCards },
        fetchPlaylistSongs = { id ->
            f.fetchCalls.add(id)
            f.fetch(id)
        }
    )

    @Test
    fun virtualCardReturnsSongsFromTodayCardsWithoutFetching() = runBlocking {
        val f = Fakes().apply {
            todayCards = listOf(
                Playlist(
                    id = Fixtures.DAILY_CARD_ID,
                    name = "每日推荐",
                    subtitle = "",
                    kind = PlaylistKind.Daily,
                    songs = listOf(song(1), song(2))
                )
            )
        }

        val result = repo(f).playlistSongsResult(Fixtures.DAILY_CARD_ID)

        assertEquals(listOf(1L, 2L), result.value.map { it.id })
        assertNull(result.error)
        assertTrue(f.fetchCalls.isEmpty())
    }

    @Test
    fun missingVirtualCardReturnsFriendlyError() = runBlocking {
        val f = Fakes().apply { todayCards = emptyList() }

        val result = repo(f).playlistSongsResult(Fixtures.FM_CARD_ID)

        assertTrue(result.value.isEmpty())
        assertEquals("歌单加载失败，请稍后重试", result.error?.message)
        assertTrue(f.fetchCalls.isEmpty())
    }

    @Test
    fun cacheHitReturnsCachedAndRefreshesInBackground() = runBlocking {
        val id = 930003L
        cache.write("pl:$id", songsToJson(listOf(song(1, "old"))))
        val f = Fakes().apply { fetch = { listOf(song(2, "new")) } }
        val repo = repo(f)

        val first = repo.playlistSongsResult(id)

        assertEquals("old", first.value.single().name)
        assertEquals(listOf("pl:$id"), f.refreshKeys)
        assertEquals(listOf(id), f.fetchCalls)

        // 后台刷新已把缓存更新为新结果
        val second = repo.playlistSongsResult(id)
        assertEquals("new", second.value.single().name)
    }

    @Test
    fun cacheMissFetchesFreshAndWritesCache() = runBlocking {
        val id = 930004L
        val f = Fakes().apply { fetch = { listOf(song(5, "fresh"), song(6)) } }
        val repo = repo(f)

        val result = repo.playlistSongsResult(id)

        assertEquals(listOf(5L, 6L), result.value.map { it.id })
        assertNull(result.error)
        assertTrue(sha1File("pl:$id").exists())
        assertEquals(1, f.fetchCalls.size)
        assertTrue("未命中拉取不应触发后台刷新", f.refreshKeys.isEmpty())
    }

    @Test
    fun freshEmptyListIsReturnedWithoutWritingCache() = runBlocking {
        val id = 930005L
        val f = Fakes().apply { fetch = { emptyList() } }

        val result = repo(f).playlistSongsResult(id)

        assertTrue(result.value.isEmpty())
        assertNull(result.error)
        assertFalse("空歌单结果不应写入缓存", sha1File("pl:$id").exists())
        assertEquals(listOf(id), f.fetchCalls)
    }

    @Test
    fun fetchFailureFallsBackToExpiredCache() = runBlocking {
        val id = 930006L
        cache.write("pl:$id", songsToJson(listOf(song(7, "stale"))))
        ageEntry("pl:$id", 30L * 24 * 3_600_000L)
        val f = Fakes().apply { fetch = { throw IllegalStateException("network down") } }

        val result = repo(f).playlistSongsResult(id)

        assertEquals("stale", result.value.single().name)
        assertNull(result.error)
        assertTrue(f.refreshKeys.isEmpty())
    }

    @Test
    fun fetchFailureWithoutCacheReturnsNetworkError() = runBlocking {
        val id = 930007L
        val f = Fakes().apply { fetch = { null } }

        val result = repo(f).playlistSongsResult(id)

        assertTrue(result.value.isEmpty())
        assertEquals("歌单加载失败，请检查网络后重试", result.error?.message)
        assertEquals(1, f.fetchCalls.size)
    }

    @Test
    fun nullFetchWithOnlyEmptyStaleCacheReturnsError() = runBlocking {
        val id = 930008L
        cache.write("pl:$id", songsToJson(emptyList()))
        val f = Fakes().apply { fetch = { null } }

        val result = repo(f).playlistSongsResult(id)

        assertTrue(result.value.isEmpty())
        assertEquals("歌单加载失败，请检查网络后重试", result.error?.message)
    }
}