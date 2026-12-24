package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.PlayMode
import com.kyant.backdrop.catalog.appstore.music.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 播放快照落盘：无歌曲不写、写入内容完整且记录时间、相同 JSON 不重复写（时间仍更新）、
 * 进度变化后再次写入、markRestored 相同 JSON 不重写但仍更新时间。
 */
@RunWith(AndroidJUnit4::class)
class PlaybackSnapshotPersisterTest {

    private class Fakes {
        var song: Song? = null
        var queue: List<Song> = emptyList()
        var index = 0
        var mode = PlayMode.LoopAll
        var positionMs = 0L
        var qualityOverride: String? = null
        var qualityLevel: String? = null
        var source = PlaybackSourceContext()
        val written = CopyOnWriteArrayList<String>()
    }

    private fun song(id: Long) = Song(id = id, name = "song-$id", artist = "artist-$id", durationMs = 200_000L)

    private fun persister(f: Fakes) = PlaybackSnapshotPersister(
        currentSong = { f.song },
        queue = { f.queue },
        queueIndex = { f.index },
        playMode = { f.mode },
        positionMs = { f.positionMs },
        qualityOverride = { f.qualityOverride },
        currentQualityLevel = { f.qualityLevel },
        source = { f.source },
        writeJson = { json -> f.written.add(json) },
        now = { 999L }
    )

    @Test
    fun noCurrentSongSkipsWriteAndKeepsLastPersistAt() {
        val f = Fakes()
        val p = persister(f)

        p.write(at = 1_000L)

        assertTrue(f.written.isEmpty())
        assertEquals(0L, p.lastPersistAt)
    }

    @Test
    fun writeEncodesCompleteSnapshotAndRecordsTime() {
        val f = Fakes().apply {
            song = song(2)
            queue = listOf(song(1), song(2), song(3))
            index = 1
            mode = PlayMode.Shuffle
            positionMs = 42_500L
            qualityOverride = "hires"
            qualityLevel = "lossless"
            source = PlaybackSourceContext(
                heartMode = true,
                heartModeFromHome = true,
                heartSavedQueue = listOf(song(8), song(9)),
                heartSavedIndex = 1
            )
        }
        val p = persister(f)

        p.write(at = 1_000L)

        assertEquals(1, f.written.size)
        assertEquals(1_000L, p.lastPersistAt)
        val decoded = PlaybackSnapshotCodec.decode(f.written.first())!!
        assertEquals(2L, decoded.currentSong.id)
        assertEquals(listOf(1L, 2L, 3L), decoded.queue.map { it.id })
        assertEquals(1, decoded.queueIndex)
        assertEquals(PlayMode.Shuffle, decoded.playMode)
        assertEquals(42_500L, decoded.positionMs)
        assertEquals("hires", decoded.qualityOverride)
        assertEquals("lossless", decoded.currentQualityLevel)
        assertEquals(true, decoded.source.heartMode)
        assertEquals(listOf(8L, 9L), decoded.source.heartSavedQueue.map { it.id })
        assertEquals(1, decoded.source.heartSavedIndex)
    }

    @Test
    fun identicalSnapshotIsNotWrittenTwiceButTimeStillUpdates() {
        val f = Fakes().apply {
            song = song(1)
            queue = listOf(song(1))
            positionMs = 5_000L
        }
        val p = persister(f)

        p.write(at = 1_000L)
        p.write(at = 2_000L)

        assertEquals("内容没变不应重复落盘", 1, f.written.size)
        assertEquals("节流时间仍应更新", 2_000L, p.lastPersistAt)
    }

    @Test
    fun changedPositionWritesAgain() {
        val f = Fakes().apply {
            song = song(1)
            queue = listOf(song(1))
            positionMs = 5_000L
        }
        val p = persister(f)

        p.write(at = 1_000L)
        f.positionMs = 6_000L
        p.write(at = 2_000L)

        assertEquals(2, f.written.size)
        assertEquals(2_000L, p.lastPersistAt)
    }

    @Test
    fun markRestoredWithSameJsonSkipsRewriteButStillUpdatesTime() {
        val f = Fakes().apply {
            song = song(1)
            queue = listOf(song(1))
            positionMs = 5_000L
        }
        val probe = persister(f)
        probe.write(at = 0L)
        val restoredJson = f.written.single()
        f.written.clear()

        val p = persister(f)
        p.markRestored(restoredJson)
        p.write(at = 500L)

        assertTrue("恢复出的快照与当前状态一致时不必重写", f.written.isEmpty())
        assertEquals(500L, p.lastPersistAt)
    }

    @Test
    fun markRestoredNullForcesNextWrite() {
        val f = Fakes().apply { song = song(1); queue = listOf(song(1)) }
        val p = persister(f)

        p.markRestored(null)
        p.write(at = 100L)

        assertEquals(1, f.written.size)
    }
}