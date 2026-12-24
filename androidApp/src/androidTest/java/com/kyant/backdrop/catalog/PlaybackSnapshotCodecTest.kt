package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.MusicPlatform
import com.kyant.backdrop.catalog.appstore.music.PlayMode
import com.kyant.backdrop.catalog.appstore.music.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaybackSnapshotCodecTest {

    private fun song(id: Long, name: String = "song-$id", platform: MusicPlatform = MusicPlatform.Netease) =
        Song(
            id = id,
            name = name,
            artist = "artist-$id",
            durationMs = 200_000L,
            platform = platform,
            sourceId = if (platform == MusicPlatform.Netease) "" else "src-$id"
        )

    @Test
    fun roundTripPreservesCompletePlaybackContext() {
        val queue = listOf(song(1), song(2), song(3, platform = MusicPlatform.QQMusic))
        val savedQueue = listOf(song(8), song(9))
        val snapshot = PlaybackSnapshot(
            currentSong = queue[2],
            queue = queue,
            queueIndex = 2,
            playMode = PlayMode.Shuffle,
            positionMs = 42_500L,
            qualityOverride = "hires",
            currentQualityLevel = "lossless",
            source = PlaybackSourceContext(
                heartMode = true,
                heartModeFromHome = true,
                heartSavedQueue = savedQueue,
                heartSavedIndex = 1
            )
        )
        val decoded = PlaybackSnapshotCodec.decode(PlaybackSnapshotCodec.encode(snapshot))!!
        assertEquals(3L, decoded.currentSong.id)
        assertEquals(MusicPlatform.QQMusic, decoded.currentSong.platform)
        assertEquals("src-3", decoded.currentSong.sourceId)
        assertEquals(listOf(1L, 2L, 3L), decoded.queue.map { it.id })
        assertEquals(2, decoded.queueIndex)
        assertEquals(PlayMode.Shuffle, decoded.playMode)
        assertEquals(42_500L, decoded.positionMs)
        assertEquals("hires", decoded.qualityOverride)
        assertEquals("lossless", decoded.currentQualityLevel)
        assertEquals(true, decoded.source.heartMode)
        assertEquals(true, decoded.source.heartModeFromHome)
        assertEquals(listOf(8L, 9L), decoded.source.heartSavedQueue.map { it.id })
        assertEquals(1, decoded.source.heartSavedIndex)
    }

    @Test
    fun invalidSnapshotIsRejected() {
        assertNull(PlaybackSnapshotCodec.decode(""))
        assertNull(PlaybackSnapshotCodec.decode("not-json"))
        assertNull(PlaybackSnapshotCodec.decode("{\"queue\":[]}"))
    }

    @Test
    fun corruptQueueFallsBackToCurrentSong() {
        val current = song(7, "current")
        val raw = PlaybackSnapshotCodec.encode(
            PlaybackSnapshot(current, listOf(current), 0, PlayMode.LoopAll, 0L)
        )
        val broken = raw.replace("\"queue\":\"[", "\"queue\":\"[broken")
        val decoded = PlaybackSnapshotCodec.decode(broken)!!
        assertEquals(listOf(7L), decoded.queue.map { it.id })
        assertEquals(0, decoded.queueIndex)
    }

    @Test
    fun nearEndPositionIsNormalizedToStart() {
        val current = song(5)
        val raw = PlaybackSnapshotCodec.encode(
            PlaybackSnapshot(current, listOf(current), 0, PlayMode.LoopAll, 199_500L)
        )
        val decoded = PlaybackSnapshotCodec.decode(raw)!!
        assertEquals(0L, decoded.positionMs)
    }

    @Test
    fun legacyFieldsBuildCompleteSnapshot() {
        val current = song(3)
        val queue = listOf(song(1), song(2), song(3))
        val (queueJson, index) = PlaybackQueueCodec.encode(queue, 2)
        val snapshot = PlaybackSnapshotCodec.fromLegacy(
            currentSong = current,
            queueJson = queueJson,
            queueIndex = index,
            positionMs = 61_000L,
            playMode = PlayMode.Sequential.name
        )
        assertEquals(listOf(1L, 2L, 3L), snapshot.queue.map { it.id })
        assertEquals(2, snapshot.queueIndex)
        assertEquals(PlayMode.Sequential, snapshot.playMode)
        assertEquals(61_000L, snapshot.positionMs)
    }

    @Test
    fun invalidQualityLevelsAreDroppedButOverrideIsKept() {
        val current = song(4)
        val raw = PlaybackSnapshotCodec.encode(
            PlaybackSnapshot(
                current,
                listOf(current),
                0,
                PlayMode.LoopAll,
                0L,
                qualityOverride = "lossless",
                currentQualityLevel = "not-a-level"
            )
        )
        val decoded = PlaybackSnapshotCodec.decode(raw)!!
        assertEquals("lossless", decoded.qualityOverride)
        assertNull(decoded.currentQualityLevel)
    }
}