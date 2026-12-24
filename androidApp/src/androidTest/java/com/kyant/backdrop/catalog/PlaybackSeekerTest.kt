package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 进度条寻址：负数归零、临近结尾时限制在结束前 500ms、过短音频不设上限、
 * 先记待处理寻址再交给播放器最后落盘。
 */
@RunWith(AndroidJUnit4::class)
class PlaybackSeekerTest {

    private class Harness {
        var duration = 200_000L
        var pending = -1L
        var applied = -1L
        var persisted = false
        val log = CopyOnWriteArrayList<String>()

        fun seeker() = PlaybackSeeker(
            durationMs = { duration },
            onPendingSeek = {
                log += "pending:$it"
                pending = it
            },
            applySeek = {
                log += "apply:$it"
                applied = it
            },
            persist = {
                log += "persist"
                persisted = true
            }
        )
    }

    @Test
    fun clampsPureFunctionBoundaries() {
        assertEquals(0L, PlaybackSeeker.clamp(-10L, 200_000L))
        assertEquals(199_500L, PlaybackSeeker.clamp(200_000L, 200_000L))
        assertEquals(199_500L, PlaybackSeeker.clamp(Long.MAX_VALUE, 200_000L))
        assertEquals(50_000L, PlaybackSeeker.clamp(50_000L, 200_000L))
        assertEquals(500L, PlaybackSeeker.clamp(500L, 600L))
        assertEquals(599L, PlaybackSeeker.clamp(599L, 600L))
        assertEquals(101L, PlaybackSeeker.clamp(500L, 601L))
    }

    @Test
    fun seekRecordsPendingAppliesAndPersistsInOrder() {
        val h = Harness()
        h.seeker().seek(30_000L)

        assertEquals(listOf("pending:30000", "apply:30000", "persist"), h.log.toList())
        assertEquals(30_000L, h.pending)
        assertEquals(30_000L, h.applied)
        assertEquals(true, h.persisted)
    }

    @Test
    fun seekNearEndStopsShortOfTrackEnd() {
        val h = Harness().apply { duration = 180_000L }
        h.seeker().seek(180_000L)

        assertEquals(179_500L, h.pending)
        assertEquals(179_500L, h.applied)
    }

    @Test
    fun seekOnNegativeClampsToZero() {
        val h = Harness()
        h.seeker().seek(-5_000L)

        assertEquals(0L, h.pending)
        assertEquals(0L, h.applied)
    }

    @Test
    fun shortTrackKeepsRequestedPosition() {
        val h = Harness().apply { duration = 400L }
        h.seeker().seek(350L)

        assertEquals(350L, h.pending)
        assertEquals(350L, h.applied)
    }

    @Test
    fun durationQueriedOnEverySeek() {
        val h = Harness()
        h.seeker().seek(1_000L)
        h.duration = 90_000L
        h.seeker().seek(90_000L)

        assertEquals(89_500L, h.applied)
        assertEquals(2, h.log.count { it == "persist" })
    }
}