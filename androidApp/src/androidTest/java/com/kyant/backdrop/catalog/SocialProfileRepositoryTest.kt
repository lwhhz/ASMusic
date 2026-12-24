package com.kyant.backdrop.catalog

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.SongSocial
import com.kyant.backdrop.catalog.appstore.music.UserProfile
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 歌曲互动与账号资料缓存仓库：合成 id 短路、TTL 命中后台刷新、失败/空结果回落旧缓存、
 * 资料解析后回调同步全局状态。
 */
@RunWith(AndroidJUnit4::class)
class SocialProfileRepositoryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val cache = MusicCache(context)

    @Before
    fun clearTestEntries() {
        clearAll()
    }

    @After
    fun cleanup() {
        clearAll()
    }

    private fun clearAll() {
        (940101L..940110L).forEach { sha1File("social:$it").delete() }
        sha1File("profile").delete()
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

    private class Fakes {
        val socialCalls = CopyOnWriteArrayList<Long>()
        val profileCalls = CopyOnWriteArrayList<Int>()
        val socialRefreshKeys = CopyOnWriteArrayList<String>()
        val profileRefreshKeys = CopyOnWriteArrayList<String>()
        val resolved = CopyOnWriteArrayList<UserProfile>()
        var foreign: (Long) -> Boolean = { false }
        var social: suspend (Long) -> SongSocial? = { null }
        var profile: suspend () -> UserProfile? = { null }
    }

    private fun repo(f: Fakes) = SocialProfileRepository(
        readCache = { key, maxAgeMs -> cache.read(key, maxAgeMs) },
        writeCache = { key, data -> cache.write(key, data) },
        refreshSocialInBackground = { key, fetch ->
            f.socialRefreshKeys.add(key)
            runBlocking { fetch()?.let { cache.write(key, socialToJson(it)) } }
        },
        refreshProfileInBackground = { key, fetch ->
            f.profileRefreshKeys.add(key)
            runBlocking { fetch()?.let { cache.write(key, profileToJson(it)) } }
        },
        isForeignSong = { id -> f.foreign(id) },
        fetchSongSocial = { id -> f.socialCalls.add(id); f.social(id) },
        fetchProfile = { f.profileCalls.add(1); f.profile() },
        onProfileResolved = { p -> f.resolved.add(p) }
    )

    // ---- songSocial ----

    @Test
    fun songSocialForeignIdShortCircuits() = runBlocking {
        val f = Fakes().apply { foreign = { it == 940101L } }
        assertNull(repo(f).songSocial(940101L))
        assertTrue(f.socialCalls.isEmpty())
        assertTrue(f.socialRefreshKeys.isEmpty())
    }

    @Test
    fun songSocialCacheHitReturnsCachedAndRefreshesInBackground() = runBlocking {
        val id = 940102L
        cache.write("social:$id", JSONObject().put("like", 10).put("comments", 2))
        val f = Fakes().apply { social = { SongSocial(likeCount = 99, commentCount = 5) } }
        val repo = repo(f)

        val first = repo.songSocial(id)
        assertEquals(10, first?.likeCount)
        assertEquals(2, first?.commentCount)
        assertEquals(listOf("social:$id"), f.socialRefreshKeys)
        assertEquals(listOf(id), f.socialCalls)

        // 后台刷新已写入新值，下一次命中新缓存
        val second = repo.songSocial(id)
        assertEquals(99, second?.likeCount)
    }

    @Test
    fun songSocialInvalidCacheFallsThroughToFresh() = runBlocking {
        val id = 940103L
        cache.write("social:$id", JSONObject().put("unrelated", true))
        val f = Fakes().apply { social = { SongSocial(likeCount = 7, commentCount = 0) } }
        val repo = repo(f)

        val result = repo.songSocial(id)

        assertEquals(7, result?.likeCount)
        assertEquals(0, result?.commentCount)
        assertEquals(listOf(id), f.socialCalls)
        assertTrue(f.socialRefreshKeys.isEmpty())
        assertTrue(sha1File("social:$id").exists())
    }

    @Test
    fun songSocialFailureFallsBackToStaleOrNull() = runBlocking {
        val id = 940104L
        val f = Fakes().apply { social = { throw IllegalStateException("net") } }
        val repo = repo(f)

        assertNull(repo.songSocial(id))

        cache.write("social:$id", JSONObject().put("like", 3).put("comments", 4))
        ageEntry("social:$id", 30L * 24 * 3_600_000L)
        val stale = repo.songSocial(id)
        assertEquals(3, stale?.likeCount)
        assertEquals(4, stale?.commentCount)
    }

    // ---- profile ----

    @Test
    fun profileCacheHitReturnsCachedRefreshesAndSyncsState() = runBlocking {
        val cached = UserProfile(userId = 1001L, nickname = "缓存昵称", avatarUrl = "https://a/1.jpg", vip = true)
        cache.write("profile", profileToJson(cached))
        val f = Fakes().apply {
            profile = { UserProfile(userId = 1001L, nickname = "新昵称", avatarUrl = null, vip = false) }
        }
        val repo = repo(f)

        val result = repo.profile()

        assertEquals(cached, result)
        assertEquals(listOf("profile"), f.profileRefreshKeys)
        assertEquals(1, f.profileCalls.size)
        assertEquals(listOf(cached), f.resolved)

        val second = repo.profile()
        assertEquals("新昵称", second?.nickname)
    }

    @Test
    fun profileExpiredCacheFetchesFreshAndWrites() = runBlocking {
        cache.write(
            "profile",
            profileToJson(UserProfile(1001L, "旧昵称", "https://a/old.jpg", false))
        )
        ageEntry("profile", 2 * 3_600_000L)
        val fresh = UserProfile(1001L, "新昵称", "https://a/new.jpg", true)
        val f = Fakes().apply { profile = { fresh } }
        val repo = repo(f)

        val result = repo.profile()

        assertEquals(fresh, result)
        assertEquals(1, f.profileCalls.size)
        assertTrue(f.profileRefreshKeys.isEmpty())
        assertEquals(listOf(fresh), f.resolved)
        assertEquals(fresh, cache.read("profile", 3_600_000L)?.let { profileFromJson(it) })
    }

    @Test
    fun profileFreshNullFallsBackToStaleOrNull() = runBlocking {
        val f = Fakes().apply { profile = { null } }
        val repo = repo(f)

        assertNull(repo.profile())
        assertTrue(f.resolved.isEmpty())

        val stale = UserProfile(1002L, "过期昵称", null, false)
        cache.write("profile", profileToJson(stale))
        ageEntry("profile", 5 * 3_600_000L)
        assertEquals(stale, repo.profile())
        assertEquals(listOf(stale), f.resolved)

        // 旧缓存也无效（缺少 userId）时返回 null
        cache.write("profile", JSONObject().put("nickname", "坏数据"))
        ageEntry("profile", 5 * 3_600_000L)
        assertNull(repo.profile())
    }

    @Test
    fun profileInvalidFreshCacheFallsThroughToFetch() = runBlocking {
        cache.write("profile", JSONObject())
        val fresh = UserProfile(1003L, "刚拉的", null, false)
        val f = Fakes().apply { profile = { fresh } }
        val repo = repo(f)

        val result = repo.profile()

        assertEquals(fresh, result)
        assertTrue(f.profileCalls.isNotEmpty())
        assertTrue(f.profileRefreshKeys.contains("profile"))
        assertEquals(listOf(fresh), f.resolved)
    }
}