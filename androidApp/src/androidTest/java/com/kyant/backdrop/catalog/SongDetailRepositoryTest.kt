package com.kyant.backdrop.catalog

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.ArtistInfo
import com.kyant.backdrop.catalog.appstore.music.MusicLoadErrorKind
import com.kyant.backdrop.catalog.appstore.music.MusicLoadResult
import com.kyant.backdrop.catalog.appstore.music.MusicPlatform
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
 * 歌曲 / 专辑 / 歌手详情缓存仓库：缓存命中与后台刷新、本地与合成 id 短路、
 * 拉取失败回落旧缓存、无旧缓存保留错误分类。
 */
@RunWith(AndroidJUnit4::class)
class SongDetailRepositoryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val cache = MusicCache(context)

    @Before
    fun clearTestEntries() {
        (940001L..940010L).forEach {
            sha1File("albumdesc2:$it").delete()
            sha1File("artistinfo:$it").delete()
            sha1File("song3:$it").delete()
        }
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

    private fun song(id: Long, name: String = "s$id", platform: MusicPlatform = MusicPlatform.Netease) =
        Song(id = id, name = name, artist = "artist$id", platform = platform)

    private class Fakes {
        val albumDescCalls = CopyOnWriteArrayList<Long>()
        val artistInfoCalls = CopyOnWriteArrayList<Long>()
        val songDetailCalls = CopyOnWriteArrayList<Long>()
        val refreshKeys = CopyOnWriteArrayList<String>()
        var localSong: (Long) -> Song? = { null }
        var currentSong: () -> Song? = { null }
        var foreign: (Long) -> Boolean = { false }
        var albumDesc: suspend (Long) -> String? = { null }
        var artistInfo: suspend (Long) -> ArtistInfo? = { null }
        var songDetail: suspend (Long) -> MusicLoadResult<Song?> = { MusicLoadResult(null) }
    }

    private fun repo(f: Fakes) = SongDetailRepository(
        readCache = { key, maxAgeMs -> cache.read(key, maxAgeMs) },
        writeCache = { key, data -> cache.write(key, data) },
        refreshSongInBackground = { key, fetch ->
            f.refreshKeys.add(key)
            runBlocking { fetch()?.let { cache.write(key, songToJson(it)) } }
        },
        localSong = { id -> f.localSong(id) },
        currentSong = { f.currentSong() },
        isForeignSong = { id -> f.foreign(id) },
        fetchAlbumDescription = { id -> f.albumDescCalls.add(id); f.albumDesc(id) },
        fetchArtistInfo = { id -> f.artistInfoCalls.add(id); f.artistInfo(id) },
        fetchSongDetailResult = { id -> f.songDetailCalls.add(id); f.songDetail(id) }
    )

    // ---- albumDescription ----

    @Test
    fun albumDescriptionCacheHitSkipsFetchAndBlankCacheFallsThrough() = runBlocking {
        val id = 940001L
        cache.write("albumdesc2:$id", JSONObject().put("d", "旧简介"))
        val f = Fakes().apply { albumDesc = { "新简介" } }
        val repo = repo(f)

        assertEquals("旧简介", repo.albumDescription(id))
        assertEquals(0, f.albumDescCalls.size)

        // 缓存为空白文本时应重新拉取并覆盖
        cache.write("albumdesc2:$id", JSONObject().put("d", "   "))
        assertEquals("新简介", repo.albumDescription(id))
        assertEquals(1, f.albumDescCalls.size)
        assertEquals("新简介", repo.albumDescription(id))
        assertEquals(1, f.albumDescCalls.size)
    }

    @Test
    fun albumDescriptionFailureFallsBackToStaleOrNull() = runBlocking {
        val id = 940002L
        val f = Fakes().apply { albumDesc = { throw IllegalStateException("net") } }
        val repo = repo(f)

        assertNull(repo.albumDescription(id))

        cache.write("albumdesc2:$id", JSONObject().put("d", "过期简介"))
        ageEntry("albumdesc2:$id", 30L * 24 * 3_600_000L)
        assertEquals("过期简介", repo.albumDescription(id))
    }

    // ---- artistInfo ----

    @Test
    fun artistInfoCacheHitReconstructsFieldsAndBlankAvatarBecomesNull() = runBlocking {
        val id = 940003L
        cache.write(
            "artistinfo:$id",
            JSONObject().put("avatar", "https://a/1.jpg").put("brief", "简介").put("desc", "详细介绍")
        )
        val f = Fakes().apply { artistInfo = { error("缓存命中不应请求") } }

        val info = repo(f).artistInfo(id)

        assertEquals(ArtistInfo(id, "https://a/1.jpg", "简介", "详细介绍"), info)
        assertEquals(0, f.artistInfoCalls.size)

        cache.write("artistinfo:$id", JSONObject().put("avatar", "").put("brief", "").put("desc", ""))
        assertNull(repo(f).artistInfo(id)?.avatarUrl)
    }

    @Test
    fun artistInfoMissFetchesWritesCacheAndReturnsNullOnEmpty() = runBlocking {
        val id = 940004L
        val info = ArtistInfo(id, "https://a/2.jpg", "b", "d")
        val f = Fakes().apply { artistInfo = { info } }
        val repo = repo(f)

        assertEquals(info, repo.artistInfo(id))
        assertEquals(1, f.artistInfoCalls.size)
        assertTrue(sha1File("artistinfo:$id").exists())
        // 第二次命中缓存
        assertEquals(info, repo.artistInfo(id))
        assertEquals(1, f.artistInfoCalls.size)

        val id2 = 940005L
        val f2 = Fakes().apply { artistInfo = { null } }
        assertNull(repo(f2).artistInfo(id2))
        assertFalse(sha1File("artistinfo:$id2").exists())
    }

    // ---- songDetailResult ----

    @Test
    fun songDetailShortCircuitsForLocalCurrentLocalAndForeignSongs() = runBlocking {
        val local = song(940006L, "本地", MusicPlatform.Local)
        val f = Fakes().apply { localSong = { id -> if (id == 940006L) local else null } }
        val repo = repo(f)
        assertEquals(local, repo.songDetailResult(940006L).value)

        val current = song(940007L, "当前本地", MusicPlatform.Local)
        val f2 = Fakes().apply { currentSong = { current } }
        assertEquals(current, repo(f2).songDetailResult(940007L).value)

        val f3 = Fakes().apply { foreign = { it == 940008L } }
        assertNull(repo(f3).songDetailResult(940008L).value)

        assertTrue(f.songDetailCalls.isEmpty())
        assertTrue(f2.songDetailCalls.isEmpty())
        assertTrue(f3.songDetailCalls.isEmpty())
    }

    @Test
    fun songDetailCacheHitReturnsCachedAndRefreshesInBackground() = runBlocking {
        val id = 940009L
        cache.write("song3:$id", songToJson(song(id, "old")))
        val f = Fakes().apply { songDetail = { MusicLoadResult(song(id, "new")) } }
        val repo = repo(f)

        val first = repo.songDetailResult(id)
        assertEquals("old", first.value?.name)
        assertEquals(listOf("song3:$id"), f.refreshKeys)
        assertEquals(listOf(id), f.songDetailCalls)

        val second = repo.songDetailResult(id)
        assertEquals("new", second.value?.name)
    }

    @Test
    fun songDetailMissFetchesAndWritesCache() = runBlocking {
        val id = 940010L
        val fresh = song(id, "fresh")
        val f = Fakes().apply { songDetail = { MusicLoadResult(fresh) } }
        val repo = repo(f)

        val result = repo.songDetailResult(id)

        assertEquals(fresh, result.value)
        assertNull(result.error)
        assertTrue(sha1File("song3:$id").exists())
        assertEquals(listOf(id), f.songDetailCalls)
        assertTrue(f.refreshKeys.isEmpty())
    }

    @Test
    fun songDetailFailureFallsBackToStaleCacheOrKeepsClassifiedError() = runBlocking {
        val id = 940001L
        val errorResult = MusicLoadResult<Song?>(null, NeteaseErrorClassifier.network())
        val f = Fakes().apply { songDetail = { errorResult } }
        val repo = repo(f)

        // 没有旧缓存：保留错误分类
        val failed = repo.songDetailResult(id)
        assertNull(failed.value)
        assertEquals(MusicLoadErrorKind.Network, failed.error?.kind)

        // 有旧缓存（即使已过期）：返回旧数据且不带错误
        cache.write("song3:$id", songToJson(song(id, "stale")))
        ageEntry("song3:$id", 30L * 24 * 3_600_000L)
        val stale = repo.songDetailResult(id)
        assertEquals("stale", stale.value?.name)
        assertNull(stale.error)
    }

    @Test
    fun songDetailFetchThrowsWithoutCacheBecomesNetworkError() = runBlocking {
        val id = 940002L
        val f = Fakes().apply { songDetail = { throw IllegalStateException("boom") } }

        val result = repo(f).songDetailResult(id)

        assertNull(result.value)
        assertEquals(MusicLoadErrorKind.Network, result.error?.kind)
        assertEquals("网络不可用，请检查网络后重试", result.error?.message)
    }
}