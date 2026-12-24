package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.PlayMode
import com.kyant.backdrop.catalog.appstore.music.PlaybackQueueController
import com.kyant.backdrop.catalog.appstore.music.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

private fun song(id: Long) = Song(id = id, name = "song-$id", artist = "a", durationMs = 1000L)

/**
 * 队列导航：心动模式优先取窗口并在空时补窗后重试、补不到回落普通队列、单首不响应切歌、
 * 顺序末首不前进、上一首回退、队列面板点播越界忽略、切模式持久化并重算随机计划。
 */
@RunWith(AndroidJUnit4::class)
class QueueNavigatorTest {

    private class Harness {
        val controller = PlaybackQueueController { 0 }
        var list: List<Song> = listOf(song(1), song(2), song(3))
        var index = 0
        var heart = false
        var mode = PlayMode.LoopAll
        val polls = ArrayDeque<Song?>()
        val log = CopyOnWriteArrayList<String>()
        val played = CopyOnWriteArrayList<Long>()
        val remembered = CopyOnWriteArrayList<Long>()
        val persisted = CopyOnWriteArrayList<PlayMode>()
        val applied = CopyOnWriteArrayList<PlayMode>()
        val planned = CopyOnWriteArrayList<Int?>()
        var snapshots = 0
        private var nav: QueueNavigator? = null

        fun navigator(): QueueNavigator = QueueNavigator(
            controller = controller,
            queue = { list },
            queueIndex = { index },
            heartMode = { heart },
            pollHeartNext = { polls.removeFirstOrNull() },
            refillHeart = { log += "refill" },
            rememberPlayed = { id -> remembered += id },
            setQueueIndex = { index = it },
            start = { s -> played += s.id; log += "start:${s.id}" },
            playMode = { mode },
            persistMode = { m -> persisted += m },
            applyMode = { m -> applied += m; mode = m },
            setPlannedShuffleIndex = { planned += it },
            refreshPlannedShuffle = { log += "refreshPlanned"; nav?.refreshPlannedShuffleIndex() },
            writeSnapshot = { snapshots++ }
        ).also { nav = it }

        fun reset(index: Int, size: Int, mode: PlayMode) {
            this.index = index
            this.mode = mode
            list = (1..size).map { song(it.toLong()) }
            controller.reset(size, index, mode)
        }
    }

    @Test
    fun heartModeTakesPolledSongAndRefills() {
        val h = Harness().apply {
            heart = true
            polls.addLast(song(9))
        }
        h.navigator().next()

        assertEquals(listOf(9L), h.played.toList())
        assertEquals(listOf(9L), h.remembered.toList())
        assertEquals(1, h.log.count { it == "refill" })
        assertEquals("队列不应被改动", 0, h.index)
    }

    @Test
    fun heartModeRefillsThenRetriesWhenWindowEmpty() {
        val h = Harness().apply {
            heart = true
            polls.addLast(null)
            polls.addLast(song(8))
        }
        h.navigator().next()

        assertEquals(listOf(8L), h.played.toList())
        assertEquals(listOf(8L), h.remembered.toList())
        assertEquals(listOf("refill", "start:8"), h.log.filter { it == "refill" || it.startsWith("start:") })
    }

    @Test
    fun heartModeFallsBackToQueueWhenRefillFindsNothing() {
        val h = Harness().apply {
            heart = true
            reset(index = 0, size = 3, mode = PlayMode.LoopAll)
            polls.addLast(null)
            polls.addLast(null)
        }
        h.navigator().next()

        assertEquals(1, h.index)
        assertEquals(listOf(2L), h.played.toList())
        assertTrue(h.remembered.isEmpty())
    }

    @Test
    fun nextIgnoresSingleItemQueue() {
        val h = Harness().apply { reset(index = 0, size = 1, mode = PlayMode.LoopAll) }
        h.navigator().next()

        assertTrue(h.played.isEmpty())
        assertEquals(0, h.index)
    }

    @Test
    fun nextStopsAtSequentialLastTrack() {
        val h = Harness().apply { reset(index = 2, size = 3, mode = PlayMode.Sequential) }
        h.navigator().next()

        assertTrue(h.played.isEmpty())
        assertEquals(2, h.index)
    }

    @Test
    fun previousWalksBackAndIgnoresSingleQueue() {
        val h = Harness().apply { reset(index = 2, size = 3, mode = PlayMode.LoopAll) }
        val nav = h.navigator()
        nav.previous()
        assertEquals(1, h.index)
        assertEquals(listOf(2L), h.played.toList())

        h.reset(index = 0, size = 1, mode = PlayMode.LoopAll)
        h.played.clear()
        nav.previous()
        assertTrue(h.played.isEmpty())
    }

    @Test
    fun playAtSelectsValidIndexOnly() {
        val h = Harness().apply { reset(index = 0, size = 3, mode = PlayMode.LoopAll) }
        val nav = h.navigator()

        nav.playAt(2)
        assertEquals(2, h.index)
        assertEquals(listOf(3L), h.played.toList())

        nav.playAt(9)
        assertEquals(2, h.index)
        assertEquals(listOf(3L), h.played.toList())
    }

    @Test
    fun setPlayModePersistsAppliesSwitchesControllerAndWritesSnapshot() {
        val h = Harness().apply { reset(index = 0, size = 3, mode = PlayMode.LoopAll) }
        h.navigator().setPlayMode(PlayMode.Sequential)

        assertEquals(listOf(PlayMode.Sequential), h.persisted.toList())
        assertEquals(listOf(PlayMode.Sequential), h.applied.toList())
        assertEquals(PlayMode.Sequential, h.controller.mode)
        assertEquals(1, h.log.count { it == "refreshPlanned" })
        assertEquals(1, h.snapshots)
        assertEquals(listOf<Int?>(null), h.planned.toList())
    }

    @Test
    fun refreshPlannedShuffleOnlyInShuffleModeOutsideHeartMode() {
        val h = Harness().apply { reset(index = 0, size = 3, mode = PlayMode.Shuffle) }
        val nav = h.navigator()

        nav.refreshPlannedShuffleIndex()
        assertEquals(1, h.planned.size)
        assertEquals(h.controller.peekNextIndex(), h.planned.last())

        h.heart = true
        nav.refreshPlannedShuffleIndex()
        assertNull(h.planned.last())

        h.heart = false
        h.reset(index = 0, size = 3, mode = PlayMode.LoopAll)
        nav.refreshPlannedShuffleIndex()
        assertNull(h.planned.last())
    }
}