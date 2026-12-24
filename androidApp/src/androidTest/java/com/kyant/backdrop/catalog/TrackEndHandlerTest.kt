package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 播完一首后的流转：空队列停止、顺序播放到最后一首停在末尾、同曲 / 单曲队列重播、
 * 正常切到下一首并钳制越界索引、任何分支前都先结束会话并落盘。
 */
@RunWith(AndroidJUnit4::class)
class TrackEndHandlerTest {

    private class Harness {
        var size = 3
        var index = 0
        var next: Int? = 1
        var nextQueried = false
        var advanced = -1
        val log = CopyOnWriteArrayList<String>()

        fun handler() = TrackEndHandler(
            queueSize = { size },
            queueIndex = { index },
            nextIndex = {
                nextQueried = true
                next
            },
            onTrackFinished = { log += "finished" },
            onQueueEmpty = { log += "empty" },
            onSequentialEnd = { log += "end" },
            onReplaySameTrack = { log += "replay" },
            onAdvance = {
                log += "advance:$it"
                advanced = it
            }
        )
    }

    @Test
    fun emptyQueueStopsWithoutAskingNext() {
        val h = Harness().apply { size = 0 }
        h.handler().onTrackEnded()

        assertEquals(listOf("finished", "empty"), h.log.toList())
        assertFalse(h.nextQueried)
        assertEquals(-1, h.advanced)
    }

    @Test
    fun lastTrackInSequentialModeStopsAtEnd() {
        val h = Harness().apply {
            size = 3
            index = 2
            next = null
        }
        h.handler().onTrackEnded()

        assertEquals(listOf("finished", "end"), h.log.toList())
        assertTrue(h.nextQueried)
        assertEquals(-1, h.advanced)
    }

    @Test
    fun repeatOneReplaysSameTrack() {
        val h = Harness().apply {
            size = 3
            index = 1
            next = 1
        }
        h.handler().onTrackEnded()

        assertEquals(listOf("finished", "replay"), h.log.toList())
        assertEquals(-1, h.advanced)
    }

    @Test
    fun singleSongQueueAlwaysReplays() {
        val h = Harness().apply {
            size = 1
            index = 0
            next = 0
        }
        h.handler().onTrackEnded()
        assertEquals(listOf("finished", "replay"), h.log.toList())

        h.log.clear()
        h.next = 5
        h.handler().onTrackEnded()
        assertEquals(listOf("finished", "replay"), h.log.toList())
        assertEquals(-1, h.advanced)
    }

    @Test
    fun advancesToNextIndexAfterFinishing() {
        val h = Harness().apply {
            size = 3
            index = 0
            next = 2
        }
        h.handler().onTrackEnded()

        assertEquals(listOf("finished", "advance:2"), h.log.toList())
        assertEquals(2, h.advanced)
    }

    @Test
    fun outOfRangeNextIndexIsCoercedIntoQueue() {
        val h = Harness().apply {
            size = 3
            index = 1
            next = 99
        }
        h.handler().onTrackEnded()

        assertEquals(listOf("finished", "advance:2"), h.log.toList())
        assertEquals(2, h.advanced)
    }
}