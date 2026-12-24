package com.kyant.backdrop.catalog

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.PlayStats
import com.kyant.backdrop.catalog.appstore.music.Playlist
import com.kyant.backdrop.catalog.appstore.music.PlaylistKind
import com.kyant.backdrop.catalog.appstore.music.Song
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

/**
 * 缓存优先读取器：TTL 内命中后台刷新、未命中写缓存、空结果与过期旧缓存回落、
 * 歌单回退默认值、统计缓存；后台任务在测试里同步执行以便断言。
 */
@RunWith(AndroidJUnit4::class)
class CacheFirstLoaderTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val cache = MusicCache(context)

    private val songKeys = listOf("cf_songs_hit", "cf_songs_miss", "cf_songs_empty", "cf_songs_stale", "cf_songs_null")
    private val playlistKeys = listOf("cf_pl_hit", "cf_pl_miss", "cf_pl_stale")
    private val statsKey = "cf_stats_key"

    @Before
    fun clearTestEntries() {
        (songKeys + playlistKeys + statsKey).forEach { sha1File(it).delete() }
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

    private fun playlist(id: Long, name: String = "p$id") =
        Playlist(id = id, name = name, subtitle = "", kind = PlaylistKind.Custom)

    private fun stats(total: Int) = PlayStats(
        totalPlays = total,
        todayMinutes = 1,
        weekMinutes = 2,
        streakDays = 3,
        topSongs = emptyList(),
        topArtists = emptyList(),
        hourly = emptyList()
    )

    private class Fakes {
        val statsCalls = AtomicInteger(0)
        var stats: suspend () -> PlayStats? = { null }
    }

    /** 后台 lambda 同步执行，便于断言刷新后的缓存。 */
    private fun loader(f: Fakes) = CacheFirstLoader(
        cache = cache,
        fetchStats = { f.statsCalls.incrementAndGet(); f.stats() },
        launchBackground = { block -> runBlocking { block() } },
        statsKey = statsKey
    )

    @Test
    fun songsCacheHitReturnsCachedThenRefreshesInBackground() = runBlocking {
        val key = "cf_songs_hit"
        cache.write(key, songsToJson(listOf(song(1, "old"))))
        val fetchCalls = AtomicInteger(0)
        val loader = loader(Fakes())

        val result = loader.cachedSongs(key) {
            fetchCalls.incrementAndGet()
            listOf(song(2, "new"))
        }

        assertEquals("old", result?.single()?.name)
        // 后台刷新已同步完成并更新缓存
        assertEquals(1, fetchCalls.get())
        val second = loader.cachedSongs(key) { listOf(song(3, "newer")) }
        assertEquals("new", second?.single()?.name)
    }

    @Test
    fun songsMissFetchesWritesCacheAndServesFresh() = runBlocking {
        val key = "cf_songs_miss"
        val fetchCalls = AtomicInteger(0)
        val loader = loader(Fakes())

        val result = loader.cachedSongs(key) {
            fetchCalls.incrementAndGet()
            listOf(song(10, "fresh"))
        }

        assertEquals("fresh", result?.single()?.name)
        assertEquals(1, fetchCalls.get())
        // 第二次命中缓存，不再阻塞拉取（只有后台刷新）
        val second = loader.cachedSongs(key) {
            fetchCalls.incrementAndGet()
            listOf(song(11, "again"))
        }
        assertEquals("fresh", second?.single()?.name)
        assertEquals(2, fetchCalls.get())
    }

    @Test
    fun songsEmptyResultWithoutAllowEmptyFallsBackToExpiredCache() = runBlocking {
        val key = "cf_songs_stale"
        cache.write(key, songsToJson(listOf(song(20, "stale"))))
        ageEntry(key, 30L * 24 * 3_600_000L)
        val loader = loader(Fakes())

        val result = loader.cachedSongs(key) { emptyList() }

        assertEquals("stale", result?.single()?.name)
    }

    @Test
    fun songsNullResultFallsBackToExpiredCacheOrReturnsNull() = runBlocking {
        val key = "cf_songs_stale"
        cache.write(key, songsToJson(listOf(song(30, "stale"))))
        ageEntry(key, 30L * 24 * 3_600_000L)
        val loader = loader(Fakes())
        assertEquals("stale", loader.cachedSongs(key) { null }?.single()?.name)

        assertNull(loader.cachedSongs("cf_songs_null") { null })
    }

    @Test
    fun songsAllowEmptyAcceptsEmptyFreshResult() = runBlocking {
        val key = "cf_songs_empty"
        val loader = loader(Fakes())

        val result = loader.cachedSongs(key, allowEmpty = true) { emptyList() }

        assertEquals(emptyList<Song>(), result)
        assertTrue(sha1File(key).exists())
    }

    @Test
    fun refreshInBackgroundSkipsEmptyUnlessKeepWhenEmpty() = runBlocking {
        val key = "cf_songs_hit"
        cache.write(key, songsToJson(listOf(song(40, "keep"))))
        val loader = loader(Fakes())

        loader.refreshInBackground(key, fetch = { emptyList<Song>() }, encode = { songsToJson(it) })
        assertEquals("keep", songsFromJson(cache.read(key)).single().name)

        loader.refreshInBackground(key, fetch = { emptyList<Song>() }, encode = { songsToJson(it) }, keepWhenEmpty = true)
        assertTrue("keepWhenEmpty=true 时允许写空列表", songsFromJson(cache.read(key)).isEmpty())
    }

    @Test
    fun playlistsCacheHitReturnsCachedAndRefreshes() = runBlocking {
        val key = "cf_pl_hit"
        cache.write(key, playlistsToJson(listOf(playlist(1, "old"))))
        val loader = loader(Fakes())

        val result = loader.cachedPlaylists(key, emptyList()) { listOf(playlist(2, "new")) }

        assertEquals("old", result.single().name)
        val second = loader.cachedPlaylists(key, emptyList()) { listOf(playlist(3, "newer")) }
        assertEquals("new", second.single().name)
    }

    @Test
    fun playlistsMissUsesFallbackAndExpiredCacheOnFailure() = runBlocking {
        val missKey = "cf_pl_miss"
        val loader = loader(Fakes())
        val fallback = listOf(playlist(9, "fallback"))

        assertEquals(fallback, loader.cachedPlaylists(missKey, fallback) { null })
        assertEquals(fallback, loader.cachedPlaylists(missKey, fallback) { emptyList() })

        val staleKey = "cf_pl_stale"
        cache.write(staleKey, playlistsToJson(listOf(playlist(5, "stale"))))
        ageEntry(staleKey, 10L * 24 * 3_600_000L)
        assertEquals("stale", loader.cachedPlaylists(staleKey, fallback) { null }.single().name)
    }

    @Test
    fun remoteStatsCachesFreshAndServesCachedOnFailure() = runBlocking {
        val f = Fakes().apply { stats = { stats(100) } }
        val loader = loader(f)

        val fresh = loader.remoteStats()
        assertEquals(100, fresh?.totalPlays)
        assertEquals(1, f.statsCalls.get())
        assertTrue(sha1File(statsKey).exists())

        // 命中缓存：直接返回旧值并后台刷新
        f.stats = { stats(200) }
        val cached = loader.remoteStats()
        assertEquals(100, cached?.totalPlays)
        assertEquals(2, f.statsCalls.get())
        assertEquals(200, loader.remoteStats()?.totalPlays)
    }

    @Test
    fun remoteStatsFailureFallsBackToStaleCacheOrNull() = runBlocking {
        val f = Fakes().apply { stats = { stats(50) } }
        val loader = loader(f)
        loader.remoteStats()

        f.stats = { null }
        ageEntry(statsKey, 10L * 24 * 3_600_000L)
        assertEquals(50, loader.remoteStats()?.totalPlays)

        sha1File(statsKey).delete()
        assertNull(loader.remoteStats())
    }
}