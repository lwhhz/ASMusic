package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kyant.backdrop.catalog.appstore.music.CollectKind
import com.kyant.backdrop.catalog.appstore.music.CollectOutcome
import com.kyant.backdrop.catalog.appstore.music.CollectRow
import com.kyant.backdrop.catalog.appstore.music.MusicLoadError
import com.kyant.backdrop.catalog.appstore.music.MusicLoadErrorKind
import com.kyant.backdrop.catalog.appstore.music.MusicLoadResult
import com.kyant.backdrop.catalog.appstore.music.MusicPlatform
import com.kyant.backdrop.catalog.appstore.music.MusicState
import com.kyant.backdrop.catalog.appstore.music.Playlist
import com.kyant.backdrop.catalog.appstore.music.Song
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * 收藏抽屉：目标行枚举（喜欢 + 网易云歌单 + 本地歌单）与收藏/取消结果。
 *
 * 重点锁住：非网易云歌曲的「喜欢」不可点、歌单成员失败不缓存空集合（否则 5 分钟内
 * 误报“未包含”）、本地歌单写入直接落到 LocalPlaylistRepository。
 */
@RunWith(AndroidJUnit4::class)
class CollectRepositoryTest {

    private lateinit var root: File
    private lateinit var state: MusicState
    private lateinit var localRepo: LocalPlaylistRepository

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        root = File(context.cacheDir, "collect_repo_test_${System.nanoTime()}")
        root.deleteRecursively()
        root.mkdirs()
        state = MusicState()
        localRepo = LocalPlaylistRepository(LocalPlaylistStore(root), state) { null }
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun song(id: Long, platform: MusicPlatform = MusicPlatform.Netease) = Song(
        id = id,
        name = "Song $id",
        artist = "Artist",
        album = "Album",
        durationMs = 180_000L,
        platform = platform,
        sourceId = id.toString()
    )

    private fun playlist(id: Long, name: String, cover: String? = null) =
        Playlist(id = id, name = name, subtitle = "", coverUrl = cover)

    private class Env {
        var playlists: suspend () -> List<Playlist> = { emptyList() }
        var songsResult: suspend (Long) -> MusicLoadResult<List<Song>> = { MusicLoadResult(emptyList()) }
        var like: suspend (Long, Boolean) -> Boolean = { _, _ -> true }
        val memberCalls = AtomicInteger(0)
    }

    private fun repoOf(env: Env) = CollectRepository(
        state = state,
        localPlaylists = localRepo,
        personalPlaylists = { env.playlists() },
        playlistSongsResult = { id ->
            env.memberCalls.incrementAndGet()
            env.songsResult(id)
        },
        likeSong = { id, add -> env.like(id, add) }
    )

    @Test
    fun targetsIncludeLikedNeteasePlaylistsAndLocalPlaylists() = runBlocking {
        val env = Env()
        env.playlists = {
            listOf(playlist(10L, "通勤", "http://c1"), playlist(11L, "运动", "http://c2"))
        }
        env.songsResult = { id ->
            if (id == 10L) MusicLoadResult(listOf(song(100L))) else MusicLoadResult(listOf(song(200L)))
        }
        val localId = localRepo.create("本地收藏")!!.id
        localRepo.addSongs(localId, listOf(song(100L)))
        state.setLiked(100L, true)

        val rows = repoOf(env).targets(song(100L))

        assertEquals(4, rows.size)
        val liked = rows.first { it.kind == CollectKind.Liked }
        assertTrue(liked.contains)
        assertTrue(liked.enabled)
        assertEquals("", liked.note)

        val commute = rows.first { it.kind == CollectKind.Netease && it.id == 10L }
        assertTrue(commute.contains)
        assertEquals("已在歌单中", commute.note)
        assertFalse(commute.enabled)
        assertEquals("http://c1", commute.coverUrl)

        val sport = rows.first { it.kind == CollectKind.Netease && it.id == 11L }
        assertFalse(sport.contains)
        assertEquals("暂不支持写入", sport.note)

        val local = rows.first { it.kind == CollectKind.Local }
        assertEquals("本地收藏", local.name)
        assertTrue(local.contains)
        assertTrue(local.enabled)
        assertEquals("", local.note)
    }

    @Test
    fun foreignSongDisablesLikedRowWithNote() = runBlocking {
        val env = Env()
        env.playlists = { listOf(playlist(10L, "歌单")) }
        env.songsResult = { MusicLoadResult(listOf(song(100L))) }
        val rows = repoOf(env).targets(song(100L, MusicPlatform.QQMusic))

        val liked = rows.first { it.kind == CollectKind.Liked }
        assertFalse(liked.enabled)
        assertEquals("该平台不支持喜欢", liked.note)
        assertFalse(liked.contains)
        assertTrue(rows.any { it.kind == CollectKind.Netease })
    }

    @Test
    fun localSongOnlyShowsLocalPlaylistRows() = runBlocking {
        val env = Env()
        env.playlists = { error("本地歌曲不应请求个人歌单") }
        localRepo.create("本地")

        val rows = repoOf(env).targets(song(1L, MusicPlatform.Local))

        assertTrue(rows.isNotEmpty())
        assertTrue(rows.all { it.kind == CollectKind.Local })
        assertEquals(0, env.memberCalls.get())
    }

    @Test
    fun failedMemberFetchIsNotCachedAndShowsRetryNote() = runBlocking {
        val env = Env()
        env.playlists = { listOf(playlist(10L, "通勤")) }
        var fail = true
        env.songsResult = {
            if (fail) MusicLoadResult(emptyList(), MusicLoadError(MusicLoadErrorKind.Network, "超时"))
            else MusicLoadResult(listOf(song(7L)))
        }
        val repo = repoOf(env)

        val first = repo.targets(song(7L)).first { it.kind == CollectKind.Netease }
        assertEquals("成员列表加载失败，请稍后重试", first.note)
        assertFalse(first.contains)
        assertEquals(1, env.memberCalls.get())

        // 失败没有写缓存：下一次仍会重新拉取
        fail = false
        val second = repo.targets(song(7L)).first { it.kind == CollectKind.Netease }
        assertTrue(second.contains)
        assertEquals("已在歌单中", second.note)
        assertEquals(2, env.memberCalls.get())

        // 成功结果进入 5 分钟 TTL 缓存：再查不再请求
        repo.targets(song(7L))
        assertEquals(2, env.memberCalls.get())
    }

    @Test
    fun collectToLikedHandlesUnsupportedAlreadyThereAndMutation() = runBlocking {
        val env = Env()
        var likeResult = true
        env.like = { _, _ -> likeResult }
        val repo = repoOf(env)
        val neteaseSong = song(100L)
        val likedRow = CollectRow(kind = CollectKind.Liked, id = 100L, name = "我喜欢的音乐", enabled = true)

        // 本来就没喜欢，取消收藏是空操作
        assertEquals(CollectOutcome.AlreadyThere, repo.collectTo(neteaseSong, likedRow, add = false))

        assertEquals(CollectOutcome.Added, repo.collectTo(neteaseSong, likedRow, add = true))
        state.setLiked(100L, true)
        assertEquals(CollectOutcome.AlreadyThere, repo.collectTo(neteaseSong, likedRow, add = true))

        likeResult = false
        assertEquals(CollectOutcome.Failed, repo.collectTo(neteaseSong, likedRow, add = false))

        val foreign = song(200L, MusicPlatform.QQMusic)
        assertEquals(CollectOutcome.Unsupported, repo.collectTo(foreign, likedRow, add = true))
    }

    @Test
    fun collectToNeteasePlaylistIsAlwaysUnsupported() = runBlocking {
        val row = CollectRow(kind = CollectKind.Netease, id = 10L, name = "通勤")
        assertEquals(CollectOutcome.Unsupported, repoOf(Env()).collectTo(song(1L), row, add = true))
    }

    @Test
    fun collectToLocalPlaylistAddsAndRemovesThroughLocalRepository() = runBlocking {
        val id = localRepo.create("本地收藏")!!.id
        val row = CollectRow(kind = CollectKind.Local, localId = id, name = "本地收藏", enabled = true)
        val song = song(300L)
        val repo = repoOf(Env())

        assertEquals(CollectOutcome.Added, repo.collectTo(song, row, add = true))
        assertTrue(localRepo.list().first { it.id == id }.songs.any { it.id == song.id })

        assertEquals(CollectOutcome.Removed, repo.collectTo(song, row, add = false))
        assertTrue(localRepo.list().first { it.id == id }.songs.isEmpty())

        // 不存在的本地歌单：写入失败
        val missing = CollectRow(kind = CollectKind.Local, localId = "missing", name = "不存在", enabled = true)
        assertEquals(CollectOutcome.Failed, repo.collectTo(song, missing, add = true))
    }
}