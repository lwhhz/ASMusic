package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.PlayMode
import com.kyant.backdrop.catalog.appstore.music.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 下一首预取调度：开关与非计费网络门禁、顺序 / 随机 / 单曲循环分支、随机计划索引懒刷新、
 * 心动模式取窗口头部、与当前歌曲相同不预取。
 */
@RunWith(AndroidJUnit4::class)
class PrefetchSchedulerTest {

    private class Fakes {
        var enabled = true
        var unmetered = true
        var mode = PlayMode.Sequential
        var heart = false
        var planned: Int? = null
        var planTo: Int? = null
        var planCalls = 0
        var heartHead: Song? = null
        var queue = listOf<Song>()
        var index = 0
        val prefetched = CopyOnWriteArrayList<Song>()
    }

    private fun song(id: Long) = Song(id = id, name = "song-$id", artist = "artist-$id", durationMs = 200_000L)

    private fun scheduler(f: Fakes) = PrefetchScheduler(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        enabled = { f.enabled },
        unmetered = { f.unmetered },
        playMode = { f.mode },
        heartMode = { f.heart },
        plannedShuffleIndex = { f.planned },
        ensurePlannedShuffleIndex = { f.planCalls++; f.planned = f.planTo },
        heartStreamHead = { f.heartHead },
        queue = { f.queue },
        queueIndex = { f.index },
        prefetchSongCache = { song -> f.prefetched.add(song) },
        dispatcher = Dispatchers.Unconfined
    )

    @Test
    fun disabledSkipsScheduleAndDirectPrefetch() = runBlocking {
        val f = Fakes().apply { enabled = false; queue = listOf(song(1), song(2)) }
        val s = scheduler(f)

        s.schedule(song(1))
        s.prefetchNextTrack(song(1))

        assertTrue(f.prefetched.isEmpty())
        assertEquals(0, f.planCalls)
    }

    @Test
    fun meteredNetworkSkipsScheduleAndDirectPrefetch() = runBlocking {
        val f = Fakes().apply { unmetered = false; queue = listOf(song(1), song(2)) }
        val s = scheduler(f)

        s.schedule(song(1))
        s.prefetchNextTrack(song(1))

        assertTrue(f.prefetched.isEmpty())
    }

    @Test
    fun sequentialPrefetchesNextQueueSong() {
        val f = Fakes().apply { queue = listOf(song(1), song(2), song(3)); index = 0 }

        scheduler(f).schedule(song(1))

        assertEquals(listOf(2L), f.prefetched.map { it.id })
    }

    @Test
    fun shuffleWithoutPlanRefreshesPlanBeforeDeciding() {
        val f = Fakes().apply {
            mode = PlayMode.Shuffle
            planned = null
            planTo = 2
            queue = listOf(song(1), song(2), song(3))
            index = 0
        }

        scheduler(f).schedule(song(1))

        assertEquals(1, f.planCalls)
        assertEquals(listOf(3L), f.prefetched.map { it.id })
    }

    @Test
    fun shuffleWithPlanDoesNotRefreshPlanAgain() {
        val f = Fakes().apply {
            mode = PlayMode.Shuffle
            planned = 1
            queue = listOf(song(1), song(2), song(3))
            index = 0
        }

        scheduler(f).schedule(song(1))

        assertEquals(0, f.planCalls)
        assertEquals(listOf(2L), f.prefetched.map { it.id })
    }

    @Test
    fun heartModePrefetchesHeartStreamHeadInsteadOfQueue() {
        val f = Fakes().apply {
            heart = true
            heartHead = song(9)
            queue = listOf(song(1), song(2), song(3))
            index = 0
        }

        scheduler(f).schedule(song(1))

        assertEquals(listOf(9L), f.prefetched.map { it.id })
    }

    @Test
    fun heartModeWithEmptyStreamPrefetchesNothing() {
        val f = Fakes().apply {
            heart = true
            heartHead = null
            queue = listOf(song(1), song(2))
        }

        scheduler(f).schedule(song(1))

        assertTrue(f.prefetched.isEmpty())
    }

    @Test
    fun repeatOnePrefetchesNothing() {
        val f = Fakes().apply {
            mode = PlayMode.RepeatOne
            queue = listOf(song(1), song(2))
        }

        scheduler(f).schedule(song(1))

        assertTrue(f.prefetched.isEmpty())
    }

    @Test
    fun nextSongSameAsCurrentIsSkipped() {
        val f = Fakes().apply {
            queue = listOf(song(1), song(1))
            index = 0
        }

        scheduler(f).schedule(song(1))

        assertTrue(f.prefetched.isEmpty())
    }

    @Test
    fun cancelIsSafeWithoutScheduledJob() {
        val f = Fakes()
        val s = scheduler(f)

        s.cancel()
        s.cancel()

        assertTrue(f.prefetched.isEmpty())
    }
}