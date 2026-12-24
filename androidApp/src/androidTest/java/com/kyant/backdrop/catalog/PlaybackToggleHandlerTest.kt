package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 播放 / 暂停切换：无当前歌曲不动作；无媒体项时按上次位置重新起播并按序同步待处理寻址与状态位置；
 * 已有媒体项时只让播放器切换。
 */
@RunWith(AndroidJUnit4::class)
class PlaybackToggleHandlerTest {

    private fun song(id: Long = 3) =
        Song(id = id, name = "song-$id", artist = "a", durationMs = 1000L, sourceId = id.toString())

    private class Harness {
        var current: Song? = Song(id = 3, name = "song-3", artist = "a", durationMs = 1000L, sourceId = "3")
        var hasMedia = true
        var position = 12_345L
        val log = CopyOnWriteArrayList<String>()
        var pendingSeek = -1L
        var updatedPosition = -1L
        var toggled = 0

        fun handler() = PlaybackToggleHandler(
            currentSong = { current },
            hasMediaItem = {
                log += "hasMedia"
                hasMedia
            },
            positionMs = {
                log += "position"
                position
            },
            onRestart = { s -> log += "restart:${s.id}" },
            onPendingSeek = {
                log += "pending:$it"
                pendingSeek = it
            },
            onPositionUpdate = {
                log += "updatePosition:$it"
                updatedPosition = it
            },
            onToggle = {
                log += "toggle"
                toggled++
            }
        )
    }

    @Test
    fun noCurrentSongDoesNothing() {
        val h = Harness().apply { current = null }
        h.handler().toggle()

        assertTrue(h.log.isEmpty())
        assertEquals(0, h.toggled)
    }

    @Test
    fun withoutMediaItemRestartsFromSavedPositionInOrder() {
        val h = Harness().apply {
            hasMedia = false
            position = 42_000L
        }
        h.handler().toggle()

        assertEquals(
            listOf("hasMedia", "position", "restart:3", "pending:42000", "updatePosition:42000"),
            h.log.toList()
        )
        assertEquals(42_000L, h.pendingSeek)
        assertEquals(42_000L, h.updatedPosition)
        assertEquals(0, h.toggled)
    }

    @Test
    fun withMediaItemOnlyTogglesPlayer() {
        val h = Harness()
        h.handler().toggle()

        assertEquals(listOf("hasMedia", "toggle"), h.log.toList())
        assertEquals(1, h.toggled)
        assertEquals(-1L, h.pendingSeek)
        assertEquals(-1L, h.updatedPosition)
    }

    @Test
    fun savedPositionIsReadAtToggleTime() {
        val h = Harness().apply {
            hasMedia = false
            position = 100L
        }
        val handler = h.handler()
        handler.toggle()
        h.position = 900L
        handler.toggle()

        assertEquals(900L, h.pendingSeek)
        assertEquals(900L, h.updatedPosition)
    }
}