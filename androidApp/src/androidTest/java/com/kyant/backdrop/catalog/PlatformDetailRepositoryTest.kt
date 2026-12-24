package com.kyant.backdrop.catalog

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.CommentItem
import com.kyant.backdrop.catalog.appstore.music.LyricLine
import com.kyant.backdrop.catalog.appstore.music.MusicPlatform
import com.kyant.backdrop.catalog.appstore.music.MusicState
import com.kyant.backdrop.catalog.appstore.music.PlatformAlbum
import com.kyant.backdrop.catalog.appstore.music.PlatformArtist
import com.kyant.backdrop.catalog.appstore.music.Song
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 平台详情仓库：专辑/歌手/歌词/评论的平台分流与 Node 门控。
 *
 * 全部平台调用用假实现替换，验证「何时不请求」：QQ 歌词开关关闭、Node 未就绪时
 * 不应触发下载；网易云合成 id 用 sourceId 优先，解析失败回退 song.id。
 */
@RunWith(AndroidJUnit4::class)
class PlatformDetailRepositoryTest {

    private fun song(
        platform: MusicPlatform,
        sourceId: String = "42",
        id: Long = 999L
    ) = Song(id = id, name = "Song", artist = "Artist", platform = platform, sourceId = sourceId)

    private class Fakes {
        val nodeCalls = CopyOnWriteArrayList<MusicPlatform>()
        var nodeReady = true
        val lyricCalls = CopyOnWriteArrayList<Long>()
        val commentCalls = CopyOnWriteArrayList<Long>()
        val qqLyricCalls = CopyOnWriteArrayList<String>()
        val kugouLyricCalls = CopyOnWriteArrayList<Long>()
        val kugouCommentCalls = CopyOnWriteArrayList<Long>()
        val albumCalls = CopyOnWriteArrayList<Pair<MusicPlatform, String>>()
        val artistCalls = CopyOnWriteArrayList<Pair<MusicPlatform, String>>()
    }

    private fun repoOf(fakes: Fakes, state: MusicState = MusicState()) = PlatformDetailRepository(
        appContext = ApplicationProvider.getApplicationContext(),
        state = state,
        ensureNodeReady = { p -> fakes.nodeCalls.add(p); fakes.nodeReady },
        neteaseLyric = { id -> fakes.lyricCalls.add(id); listOf(LyricLine(timeMs = 0, text = "lyric")) },
        neteaseComments = { id -> fakes.commentCalls.add(id); listOf(CommentItem(id = 1L, user = "u", content = "hi")) },
        fetchAlbum = { p, id ->
            fakes.albumCalls.add(p to id)
            PlatformAlbum(platform = p, sourceId = id, name = "Album")
        },
        fetchArtist = { p, id ->
            fakes.artistCalls.add(p to id)
            PlatformArtist(platform = p, sourceId = id, name = "Artist")
        },
        fetchQqLyrics = { mid -> fakes.qqLyricCalls.add(mid); listOf(LyricLine(timeMs = 1, text = "qq")) },
        fetchKugouLyrics = { s -> fakes.kugouLyricCalls.add(s.id); listOf(LyricLine(timeMs = 2, text = "kg")) },
        fetchKugouComments = { s -> fakes.kugouCommentCalls.add(s.id); listOf(CommentItem(id = 2L, user = "u", content = "kg")) }
    )

    @Test
    fun isNodeBackedOnlyForQqAndKugou() {
        assertTrue(MusicPlatform.QQMusic.isNodeBacked())
        assertTrue(MusicPlatform.Kugou.isNodeBacked())
        assertFalse(MusicPlatform.Netease.isNodeBacked())
        assertFalse(MusicPlatform.Local.isNodeBacked())
    }

    @Test
    fun albumAndArtistSkipFetchWhenNodeNotReady() = runBlocking {
        val fakes = Fakes().apply { nodeReady = false }
        val repo = repoOf(fakes)

        assertNull(repo.albumDetail(MusicPlatform.QQMusic, "album-1"))
        assertNull(repo.artistDetail(MusicPlatform.Kugou, "artist-1"))
        assertTrue(fakes.albumCalls.isEmpty())
        assertTrue(fakes.artistCalls.isEmpty())

        // 网易云不经 Node 门控，直接查询
        val album = repo.albumDetail(MusicPlatform.Netease, "album-2")
        assertEquals("Album", album?.name)
        assertEquals(listOf(MusicPlatform.Netease to "album-2"), fakes.albumCalls)
    }

    @Test
    fun albumAndArtistFetchWhenNodeReady() = runBlocking {
        val fakes = Fakes()
        val repo = repoOf(fakes)

        val artist = repo.artistDetail(MusicPlatform.QQMusic, "artist-9")
        assertEquals("Artist", artist?.name)
        assertEquals(listOf(MusicPlatform.QQMusic), fakes.nodeCalls)
        assertEquals(listOf(MusicPlatform.QQMusic to "artist-9"), fakes.artistCalls)
    }

    @Test
    fun neteaseLyricAndCommentsPreferNumericSourceIdAndFallbackToSongId() = runBlocking {
        val fakes = Fakes()
        val repo = repoOf(fakes)

        repo.lyricFor(song(MusicPlatform.Netease, sourceId = "12345", id = 999L))
        repo.commentsFor(song(MusicPlatform.Netease, sourceId = "not-a-number", id = 777L))

        assertEquals(listOf(12345L), fakes.lyricCalls)
        assertEquals(listOf(777L), fakes.commentCalls)
    }

    @Test
    fun qqLyricRespectsSettingAndNodeGate() = runBlocking {
        val state = MusicState()
        val fakes = Fakes()
        val repo = repoOf(fakes, state)
        val qqSong = song(MusicPlatform.QQMusic, sourceId = "mid-1")

        // 关闭 QQ 歌词：不拉 Node、不下载
        state.qqLyricEnabled = false
        assertEquals(emptyList<LyricLine>(), repo.lyricFor(qqSong))
        assertTrue(fakes.nodeCalls.isEmpty())
        assertTrue(fakes.qqLyricCalls.isEmpty())

        // 开启但 Node 未就绪：返回空而不是报错
        state.qqLyricEnabled = true
        fakes.nodeReady = false
        assertEquals(emptyList<LyricLine>(), repo.lyricFor(qqSong))
        assertEquals(listOf(MusicPlatform.QQMusic), fakes.nodeCalls)
        assertTrue(fakes.qqLyricCalls.isEmpty())

        // 开启且就绪：按 songmid 取歌词
        fakes.nodeReady = true
        val lines = repo.lyricFor(qqSong)
        assertEquals("qq", lines?.firstOrNull()?.text)
        assertEquals(listOf("mid-1"), fakes.qqLyricCalls)
    }

    @Test
    fun kugouLyricAndLocalLyricBranch() = runBlocking {
        val fakes = Fakes()
        val repo = repoOf(fakes)

        val lines = repo.lyricFor(song(MusicPlatform.Kugou, id = 55L))
        assertEquals("kg", lines?.firstOrNull()?.text)
        assertEquals(listOf(55L), fakes.kugouLyricCalls)
        assertTrue("酷狗歌词不需要先过 Node 门控", fakes.nodeCalls.isEmpty())

        assertEquals(emptyList<LyricLine>(), repo.lyricFor(song(MusicPlatform.Local)))
    }

    @Test
    fun kugouCommentsGatedByNodeReadyAndQqOrLocalUnsupported() = runBlocking {
        val fakes = Fakes().apply { nodeReady = false }
        val repo = repoOf(fakes)
        val kgSong = song(MusicPlatform.Kugou, id = 66L)

        assertEquals(emptyList<CommentItem>(), repo.commentsFor(kgSong))
        assertEquals(listOf(MusicPlatform.Kugou), fakes.nodeCalls)
        assertTrue(fakes.kugouCommentCalls.isEmpty())

        fakes.nodeReady = true
        val comments = repo.commentsFor(kgSong)
        assertEquals("kg", comments.firstOrNull()?.content)
        assertEquals(listOf(66L), fakes.kugouCommentCalls)

        assertEquals(emptyList<CommentItem>(), repo.commentsFor(song(MusicPlatform.QQMusic)))
        assertEquals(emptyList<CommentItem>(), repo.commentsFor(song(MusicPlatform.Local)))
    }
}