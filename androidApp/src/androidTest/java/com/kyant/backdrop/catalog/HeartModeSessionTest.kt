package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 心动模式状态容器：进入时保存快照并清窗口；窗口先进先出 / 预览头部 / 是否需要补充；
 * 退出时清窗口和预取池并还原快照、索引越界夹紧；没有快照返回 null；新队列只清窗口和快照。
 */
@RunWith(AndroidJUnit4::class)
class HeartModeSessionTest {

    private fun song(id: Long) = Song(id = id, name = "song-$id", artist = "artist-$id", durationMs = 200_000L)

    @Test
    fun beginSavesSnapshotAndClearsStream() {
        val s = HeartModeSession()
        s.offer(song(1))
        val queue = listOf(song(1), song(2), song(3))

        s.begin(queue, 1)

        assertEquals(queue, s.savedQueue)
        assertEquals(1, s.savedIndex)
        assertNull("进入时应清空前瞻窗口", s.poll())
    }

    @Test
    fun offerPollIsFifoAndPeekDoesNotConsume() {
        val s = HeartModeSession()
        s.offer(song(1))
        s.offer(song(2))

        assertEquals(1L, s.peekHead()?.id)
        assertEquals(1L, s.peekHead()?.id)
        assertEquals(1L, s.poll()?.id)
        assertEquals(2L, s.poll()?.id)
        assertNull(s.poll())
    }

    @Test
    fun needsFillComparesStreamSizeWithTarget() {
        val s = HeartModeSession()
        s.offer(song(1))
        s.offer(song(2))

        assertTrue(s.needsFill(5))
        assertFalse(s.needsFill(2))
        assertFalse(s.needsFill(1))
    }

    @Test
    fun streamContainsAndTailIdTrackWindow() {
        val s = HeartModeSession()
        s.offer(song(1))
        s.offer(song(2))

        assertTrue(s.streamContains(1))
        assertTrue(s.streamContains(2))
        assertFalse(s.streamContains(3))
        assertEquals(2L, s.streamTailId())
    }

    @Test
    fun restoreClearsStreamAndPoolAndClampsIndex() {
        val s = HeartModeSession()
        val queue = listOf(song(1), song(2), song(3))
        s.begin(queue, 9)
        s.offer(song(10))
        s.pool.addLast(song(20))

        val restored = s.restore()

        assertEquals(queue, restored?.queue)
        assertEquals("越界索引应夹到最后一首", 2, restored?.index)
        assertNull(s.savedQueue)
        assertNull("退出时窗口应清空", s.poll())
        assertTrue("退出时预取池应清空", s.pool.isEmpty())
        assertNull("第二次还原没有快照可返回", s.restore())
    }

    @Test
    fun restoreWithNegativeIndexClampsToZero() {
        val s = HeartModeSession()
        s.begin(listOf(song(1), song(2)), -3)

        val restored = s.restore()

        assertEquals(0, restored?.index)
    }

    @Test
    fun restoreWithoutSnapshotReturnsNullButStillClearsPool() {
        val s = HeartModeSession()
        s.pool.addLast(song(20))

        val restored = s.restore()

        assertNull(restored)
        assertTrue(s.pool.isEmpty())
    }

    @Test
    fun restoreSnapshotIgnoresEmptyQueue() {
        val s = HeartModeSession()

        s.restoreSnapshot(emptyList(), 3)
        assertNull(s.savedQueue)

        s.restoreSnapshot(listOf(song(1), song(2)), 1)
        assertEquals(2, s.savedQueue?.size)
        assertEquals(1, s.savedIndex)
    }

    @Test
    fun leaveForNewQueueClearsStreamAndSnapshotButKeepsPool() {
        val s = HeartModeSession()
        s.begin(listOf(song(1), song(2)), 1)
        s.offer(song(5))
        s.pool.addLast(song(6))

        s.leaveForNewQueue()

        assertNull(s.poll())
        assertNull(s.savedQueue)
        assertEquals(listOf(6L), s.pool.map { it.id })
    }
}