package com.kyant.backdrop.catalog

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.AudioQuality
import com.kyant.backdrop.catalog.appstore.music.CommentItem
import com.kyant.backdrop.catalog.appstore.music.MusicState
import com.kyant.backdrop.catalog.appstore.music.SongQuality
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * 歌曲扩展信息仓库：评论缓存与后台刷新、全部评论回退、可选音质短缓存。
 *
 * 用真实 MusicCache（每个用例独立歌曲 id + 用例前清理），通过改写缓存信封里的
 * 时间戳来模拟过期条目；网络抓取全部用假实现。
 */
@RunWith(AndroidJUnit4::class)
class SongExtrasRepositoryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val cache = MusicCache(context)

    @Before
    fun clearTestEntries() {
        (920001L..920010L).forEach {
            cacheFile("comments:$it").delete()
            cacheFile("allcomments2:$it").delete()
        }
    }

    private fun sha1(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun cacheFile(key: String) = File(File(context.filesDir, "music_cache/data"), sha1(key) + ".json")

    private fun ageEntry(key: String, ageMs: Long) {
        val file = cacheFile(key)
        val envelope = JSONObject(file.readText()).put("t", System.currentTimeMillis() - ageMs)
        file.writeText(envelope.toString())
    }

    private fun comment(id: Long, content: String = "c$id") =
        CommentItem(id = id, user = "u$id", content = content)

    private class Fakes {
        val commentCalls = CopyOnWriteArrayList<Long>()
        val allCommentCalls = CopyOnWriteArrayList<Long>()
        val qualityCalls = CopyOnWriteArrayList<Long>()
        val backgroundKeys = CopyOnWriteArrayList<String>()
        var fetchComments: suspend (Long) -> List<CommentItem>? = { null }
        var fetchAllComments: suspend (Long) -> List<CommentItem>? = { null }
        var fetchQualities: suspend (Long) -> List<SongQuality>? = { null }
        var foreign = false
    }

    private fun repo(state: MusicState, f: Fakes) = SongExtrasRepository(
        state = state,
        isForeignSong = { f.foreign },
        readCache = { key, maxAgeMs -> cache.read(key, maxAgeMs) },
        writeCache = { key, data -> cache.write(key, data) },
        refreshCommentsInBackground = { key, _ -> f.backgroundKeys.add(key) },
        fetchComments = { id -> f.commentCalls.add(id); f.fetchComments(id) },
        fetchAllComments = { id -> f.allCommentCalls.add(id); f.fetchAllComments(id) },
        fetchQualities = { id -> f.qualityCalls.add(id); f.fetchQualities(id) }
    )

    @Test
    fun foreignSongsShortCircuitAllThreeQueries() = runBlocking {
        val f = Fakes().apply { foreign = true }
        val state = MusicState()
        val repo = repo(state, f)

        assertTrue(repo.comments(920001L).isEmpty())
        assertTrue(repo.allComments(920001L).isEmpty())
        assertTrue(repo.songQualities(920001L).isEmpty())
        assertTrue(f.commentCalls.isEmpty())
        assertTrue(f.allCommentCalls.isEmpty())
        assertTrue(f.qualityCalls.isEmpty())
    }

    @Test
    fun commentsCacheHitReturnsCachedAndRequestsBackgroundRefresh() = runBlocking {
        val id = 920002L
        cache.write("comments:$id", commentsToJson(listOf(comment(1L, "cached"))))
        val f = Fakes().apply { fetchComments = { error("不应发起阻塞请求") } }
        val repo = repo(MusicState(), f)

        val result = repo.comments(id)

        assertEquals("cached", result.single().content)
        assertTrue(f.commentCalls.isEmpty())
        assertEquals(listOf("comments:$id"), f.backgroundKeys)
    }

    @Test
    fun commentsFreshResultWritesCacheAndNextCallHitsCache() = runBlocking {
        val id = 920003L
        val f = Fakes().apply { fetchComments = { listOf(comment(7L, "fresh")) } }
        val repo = repo(MusicState(), f)

        val first = repo.comments(id)
        assertEquals("fresh", first.single().content)
        assertEquals(listOf(id), f.commentCalls)
        assertTrue(f.backgroundKeys.isEmpty())

        val second = repo.comments(id)
        assertEquals("fresh", second.single().content)
        assertEquals("第二次应命中缓存", 1, f.commentCalls.size)
        assertEquals(listOf("comments:$id"), f.backgroundKeys)
    }

    @Test
    fun commentsEmptyResultReturnsEmptyWithoutPlaceholder() = runBlocking {
        val f = Fakes().apply { fetchComments = { null } }
        val repo = repo(MusicState(), f)

        assertTrue(repo.comments(920004L).isEmpty())

        val f2 = Fakes().apply { fetchComments = { emptyList() } }
        assertTrue(repo(MusicState(), f2).comments(920004L).isEmpty())
    }

    @Test
    fun commentsFallBackToExpiredCacheWhenFetchFails() = runBlocking {
        val id = 920005L
        cache.write("comments:$id", commentsToJson(listOf(comment(1L, "stale"))))
        ageEntry("comments:$id", 2 * 24 * 3_600_000L)
        val f = Fakes().apply { fetchComments = { null } }
        val repo = repo(MusicState(), f)

        val result = repo.comments(id)

        assertEquals("stale", result.single().content)
        assertEquals(1, f.commentCalls.size)
        assertTrue("过期回落不应触发后台刷新", f.backgroundKeys.isEmpty())
    }

    @Test
    fun allCommentsUsesCacheThenFreshThenFallsBackToComments() = runBlocking {
        val id = 920006L
        val f = Fakes().apply {
            fetchAllComments = { listOf(comment(1L, "all")) }
            fetchComments = { listOf(comment(2L, "hot")) }
        }
        val repo = repo(MusicState(), f)

        val fresh = repo.allComments(id)
        assertEquals("all", fresh.single().content)
        assertEquals(listOf(id), f.allCommentCalls)

        // 再查命中缓存，不再请求
        val cached = repo.allComments(id)
        assertEquals("all", cached.single().content)
        assertEquals(1, f.allCommentCalls.size)

        // 全部评论为空时回退到热门评论
        val id2 = 920007L
        val f2 = Fakes().apply {
            fetchAllComments = { emptyList() }
            fetchComments = { listOf(comment(3L, "fallback")) }
        }
        val fallback = repo(MusicState(), f2).allComments(id2)
        assertEquals("fallback", fallback.single().content)
        assertEquals(listOf(id2), f2.allCommentCalls)
        assertEquals(listOf(id2), f2.commentCalls)
    }

    @Test
    fun songQualitiesCachesInMemoryAndUpdatesState() = runBlocking {
        val id = 920008L
        val qualities = listOf(SongQuality(AudioQuality.Standard), SongQuality(AudioQuality.Exhigh))
        val f = Fakes().apply { fetchQualities = { qualities } }
        val state = MusicState()
        val repo = repo(state, f)

        assertEquals(qualities, repo.songQualities(id))
        assertEquals(qualities, state.availableQualities)
        assertEquals(listOf(id), f.qualityCalls)

        assertEquals(qualities, repo.songQualities(id))
        assertEquals("第二次应命中进程内缓存", 1, f.qualityCalls.size)
    }

    @Test
    fun songQualitiesFailureReturnsEmptyAndRetriesNextTime() = runBlocking {
        val id = 920009L
        val f = Fakes().apply { fetchQualities = { error("boom") } }
        val state = MusicState()
        val repo = repo(state, f)

        assertTrue(repo.songQualities(id).isEmpty())
        assertTrue(state.availableQualities.isEmpty())

        // 失败不缓存，下次仍会重试
        assertTrue(repo.songQualities(id).isEmpty())
        assertEquals(2, f.qualityCalls.size)
    }
}