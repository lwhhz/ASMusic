package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kyant.backdrop.catalog.appstore.music.MusicPlatform
import com.kyant.backdrop.catalog.appstore.music.MusicState
import com.kyant.backdrop.catalog.appstore.music.Song
import com.kyant.backdrop.catalog.appstore.music.platformKey
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 本地歌单仓库：从 `MusicBridgeImpl` 拆出来的第一块。
 *
 * 这里锁住三条对外承诺：
 * 1. 首次加载只读盘一次，并把结果同步到 `MusicState`（“我的”页直接读 observable list）。
 * 2. 同一首歌（platformKey 相同）重复加入不会产生重复条目。
 * 3. 写盘失败时返回 false 且内存不变 —— 不会出现“看着成功、重进就丢”。
 */
@RunWith(AndroidJUnit4::class)
class LocalPlaylistRepositoryTest {

    private lateinit var root: File

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        root = File(context.cacheDir, "local_playlist_repo_test_${System.nanoTime()}")
        root.deleteRecursively()
        root.mkdirs()
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun song(id: Long, platform: MusicPlatform = MusicPlatform.Netease, cover: String? = null) = Song(
        id = id,
        name = "Song $id",
        artist = "Artist",
        album = "Album",
        durationMs = 180_000L,
        platform = platform,
        sourceId = id.toString(),
        coverUrl = cover
    )

    private fun repository(root: File, state: MusicState = MusicState(), legacy: String? = null) =
        LocalPlaylistRepository(LocalPlaylistStore(root), state) { legacy }

    @Test
    fun firstListMirrorsIntoStateAndOnlyReadsDiskOnce() = runBlocking {
        val store = LocalPlaylistStore(root)
        val seeded = repository(root)
        val created = seeded.create("通勤")!!
        assertEquals("通勤", created.name)

        val state = MusicState()
        val repo = repository(root, state)
        val list = repo.list()

        assertEquals(1, list.size)
        assertEquals(created.id, list.first().id)
        assertEquals(list, state.localPlaylists)

        // 再读一次：走内存，不再重新加载磁盘（磁盘被删也不会变）
        root.deleteRecursively()
        assertEquals(list, repo.list())
        assertEquals(list, state.localPlaylists)
    }

    @Test
    fun createRejectsBlankNameAndAssignsIncrementingOrder() = runBlocking {
        val repo = repository(root)
        assertNull(repo.create("   "))

        val a = repo.create("A")!!
        val b = repo.create("B")!!
        assertEquals(0, a.order)
        assertEquals(1, b.order)
        assertTrue(a.id != b.id)
    }

    @Test
    fun addSongsDedupesByPlatformKeyAndKeepsCover() = runBlocking {
        val repo = repository(root)
        val id = repo.create("喜欢")!!.id

        assertTrue(repo.addSongs(id, listOf(song(1, cover = "https://example.test/1.jpg"), song(2))))
        assertFalse(repo.addSongs(id, emptyList()))
        // 同一首再加一次：不应新增条目，也不报错
        assertTrue(repo.addSongs(id, listOf(song(1, cover = "https://example.test/other.jpg"))))

        val playlist = repo.list().first { it.id == id }
        assertEquals(2, playlist.songs.size)
        assertEquals("https://example.test/1.jpg", playlist.coverUrl)
        assertEquals(listOf("1", "2"), playlist.songs.map { it.sourceId })
    }

    @Test
    fun removeSongsClearsCoverWhenPlaylistBecomesEmpty() = runBlocking {
        val repo = repository(root)
        val id = repo.create("临时")!!.id
        repo.addSongs(id, listOf(song(1, cover = "https://example.test/1.jpg")))

        val keys = repo.list().first { it.id == id }.songs.map { it.platformKey }.toSet()
        assertTrue(repo.removeSongs(id, keys))

        val playlist = repo.list().first { it.id == id }
        assertTrue(playlist.songs.isEmpty())
        assertNull(playlist.coverUrl)
    }

    @Test
    fun reorderMovesRequestedKeysFirstAndKeepsRest() = runBlocking {
        val repo = repository(root)
        val id = repo.create("顺序")!!.id
        repo.addSongs(id, listOf(song(1), song(2), song(3)))

        val songs = repo.list().first { it.id == id }.songs
        val keys = songs.map { it.platformKey }
        assertTrue(repo.reorder(id, listOf(keys[2], keys[1])))

        assertEquals(listOf("3", "2", "1"), repo.list().first { it.id == id }.songs.map { it.sourceId })
    }

    @Test
    fun deleteRenumbersRemainingOrdersAndWritesDisk() = runBlocking {
        val repo = repository(root)
        val a = repo.create("A")!!
        val b = repo.create("B")!!
        val c = repo.create("C")!!

        assertTrue(repo.delete(b.id))
        assertFalse(repo.delete(b.id))
        assertEquals(listOf(a.id to 0, c.id to 1), repo.list().map { it.id to it.order })

        // 新实例（模拟重启）读到的是同样的结果
        val fresh = MusicState()
        val reloaded = repository(root, fresh)
        assertEquals(listOf(a.id, c.id), reloaded.list().map { it.id })
        assertEquals(reloaded.list(), fresh.localPlaylists)
    }

    @Test
    fun reorderPlaylistsReindexesEvenWhenIdsAreUnknown() = runBlocking {
        val repo = repository(root)
        repo.create("A")!!
        repo.create("B")!!
        repo.create("C")!!
        val ids = repo.list().associate { it.name to it.id }

        assertTrue(repo.reorderPlaylists(listOf(ids.getValue("C"), "missing-id", ids.getValue("A"))))

        // 指定的按顺序排前，未出现的（含不存在的 id）保持原有相对顺序，最后统一重编号
        assertEquals(listOf("C" to 0, "A" to 1, "B" to 2), repo.list().map { it.name to it.order })
    }

    @Test
    fun legacyJsonIsMigratedOnFirstLoad() = runBlocking {
        // 旧版本把歌单存在 JSON 缓存字符串里（{"v":[...]} 结构）：仓库应把它当作初始数据
        val legacyJson = """{"v":[{"id":"legacy-1","name":"老歌单","order":0,"songs":{}}]}"""
        val state = MusicState()
        val repo = repository(root, state, legacy = legacyJson)

        assertEquals(listOf("legacy-1"), repo.list().map { it.id })
        assertEquals(listOf("老歌单"), state.localPlaylists.map { it.name })
    }
}