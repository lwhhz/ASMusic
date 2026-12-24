package com.kyant.backdrop.catalog

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.PosterConfig
import com.kyant.backdrop.catalog.appstore.music.Song
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 歌词海报分享：加载封面与头像后渲染并分享、无封面 / 无头像不触发加载、取图失败按缺图处理、
 * 分享失败 toast 提示。
 */
@RunWith(AndroidJUnit4::class)
class PosterShareLauncherTest {

    private fun bitmap() = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)

    private fun song(cover: String? = "https://x/cover.jpg") =
        Song(id = 1, name = "晴天", artist = "周杰伦", album = "叶惠美", durationMs = 200_000L, coverUrl = cover)

    private class Harness {
        val log = CopyOnWriteArrayList<String>()
        val loaded = CopyOnWriteArrayList<String>()
        var failLoads = false
        var avatar: String? = "https://x/avatar.jpg"
        var nickname = "云村用户"
        var config = PosterConfig()
        var shareThrows = false
        val toasts = CopyOnWriteArrayList<String>()
        var renderSong: Song? = null
        var renderLine: String? = null
        var renderTranslation: String? = null
        var renderCover: Bitmap? = null
        var renderAvatar: Bitmap? = null
        var renderNickname: String? = null
        var renderConfig: PosterConfig? = null
        val shared = CopyOnWriteArrayList<Bitmap>()
        val done = CompletableDeferred<Unit>()

        fun launcher(scope: CoroutineScope) = PosterShareLauncher(
            scope = scope,
            loadImage = { url ->
                loaded += url
                if (failLoads) error("load failed") else Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            },
            avatarUrl = { avatar },
            nickname = { nickname },
            posterConfig = { config },
            render = { s, line, trans, cover, avatarBmp, nick, cfg ->
                renderSong = s
                renderLine = line
                renderTranslation = trans
                renderCover = cover
                renderAvatar = avatarBmp
                renderNickname = nick
                renderConfig = cfg
                Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            },
            share = { poster ->
                if (shareThrows) error("share failed")
                shared += poster
                done.complete(Unit)
            },
            toast = {
                toasts += it
                if (shareThrows) done.complete(Unit)
            }
        )
    }

    @Test
    fun loadsCoverAndAvatarThenRendersAndShares() = runBlocking {
        val h = Harness()
        val poster = song()
        h.launcher(this).shareLyricPoster(poster, "故事的小黄花", "translation")
        withTimeout(3_000) { h.done.await() }

        assertEquals(listOf("https://x/cover.jpg", "https://x/avatar.jpg"), h.loaded.toList())
        assertSame(poster, h.renderSong)
        assertEquals("故事的小黄花", h.renderLine)
        assertEquals("translation", h.renderTranslation)
        assertEquals("云村用户", h.renderNickname)
        assertEquals(h.config, h.renderConfig)
        assertTrue(h.renderCover != null && h.renderAvatar != null)
        assertEquals(1, h.shared.size)
        assertTrue(h.toasts.isEmpty())
    }

    @Test
    fun missingCoverAndAvatarSkipLoading() = runBlocking {
        val h = Harness().apply { avatar = null }
        h.launcher(this).shareLyricPoster(song(cover = null), null, null)
        withTimeout(3_000) { h.done.await() }

        assertTrue(h.loaded.isEmpty())
        assertNull(h.renderCover)
        assertNull(h.renderAvatar)
        assertEquals(1, h.shared.size)
    }

    @Test
    fun imageLoadFailureFallsBackToNullPictures() = runBlocking {
        val h = Harness().apply { failLoads = true }
        h.launcher(this).shareLyricPoster(song(), "line", null)
        withTimeout(3_000) { h.done.await() }

        assertEquals(2, h.loaded.size)
        assertNull(h.renderCover)
        assertNull(h.renderAvatar)
        assertEquals(1, h.shared.size)
    }

    @Test
    fun shareFailureShowsToast() = runBlocking {
        val h = Harness().apply { shareThrows = true }
        h.launcher(this).shareLyricPoster(song(), "line", null)
        withTimeout(3_000) { h.done.await() }

        assertEquals(listOf("海报分享失败"), h.toasts.toList())
        assertTrue(h.shared.isEmpty())
    }
}