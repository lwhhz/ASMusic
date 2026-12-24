package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.PlayMode
import com.kyant.backdrop.catalog.appstore.music.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 启动播放快照恢复：已有歌曲跳过、新快照恢复并标记非旧版、旧版散落字段回落并标记旧版、
 * 无内容 / 解码失败 / 应用失败都返回不可用且不写状态。
 */
@RunWith(AndroidJUnit4::class)
class PlaybackSnapshotRestorerTest {

    private fun song(id: Long) = Song(id = id, name = "song-$id", artist = "artist-$id", durationMs = 200_000L)

    private class Harness {
        var input = PlaybackSnapshotRestorer.Inputs(
            hasCurrentSong = false,
            rawSnapshotJson = "",
            legacySongJson = "",
            legacyQueueJson = "",
            legacyQueueIndex = 0,
            legacyPositionMs = 0L,
            legacyPlayMode = "LoopAll"
        )
        var decode: (String) -> Song? = { raw -> runCatching { songFromJson(org.json.JSONObject(raw)) }.getOrNull() }
        var applyThrows = false
        val applied = CopyOnWriteArrayList<PlaybackSnapshot>()
        val log = CopyOnWriteArrayList<String>()

        fun restorer() = PlaybackSnapshotRestorer(
            inputs = { log += "inputs"; input },
            decodeSong = { raw -> log += "decode:$raw"; decode(raw) },
            applySnapshot = { snapshot ->
                if (applyThrows) error("boom")
                applied += snapshot
            }
        )
    }

    @Test
    fun skippedWhenSongAlreadyLoaded() {
        val h = Harness().apply { input = input.copy(hasCurrentSong = true) }

        val outcome = h.restorer().restore()

        assertEquals(PlaybackSnapshotRestorer.Outcome.Skipped, outcome)
        assertTrue(h.applied.isEmpty())
        assertTrue("不应读取快照字段", h.log.none { it.startsWith("decode:") })
    }

    @Test
    fun restoresNewSnapshotWithoutLegacyFlag() {
        val snapshot = PlaybackSnapshot(
            currentSong = song(2),
            queue = listOf(song(1), song(2), song(3)),
            queueIndex = 1,
            playMode = PlayMode.Shuffle,
            positionMs = 42_000L,
            qualityOverride = "hires",
            currentQualityLevel = "lossless",
            source = PlaybackSourceContext(
                heartMode = true,
                heartModeFromHome = true,
                heartSavedQueue = listOf(song(8)),
                heartSavedIndex = 0
            )
        )
        val raw = PlaybackSnapshotCodec.encode(snapshot)
        val h = Harness().apply { input = input.copy(rawSnapshotJson = raw) }

        val outcome = h.restorer().restore()

        val restored = outcome as PlaybackSnapshotRestorer.Outcome.Restored
        assertFalse(restored.fromLegacy)
        assertEquals(raw, restored.rawSnapshotJson)
        assertEquals(1, h.applied.size)
        assertEquals(snapshot, h.applied.single())
    }

    @Test
    fun fallsBackToLegacyFieldsAndMarksFromLegacy() {
        val h = Harness().apply {
            input = input.copy(
                rawSnapshotJson = "",
                legacySongJson = songToJson(song(5)).toString(),
                legacyPositionMs = 4_000L,
                legacyPlayMode = "RepeatOne"
            )
        }

        val outcome = h.restorer().restore()

        val restored = outcome as PlaybackSnapshotRestorer.Outcome.Restored
        assertTrue(restored.fromLegacy)
        assertEquals("", restored.rawSnapshotJson)
        val snapshot = h.applied.single()
        assertEquals(5L, snapshot.currentSong.id)
        assertEquals(PlayMode.RepeatOne, snapshot.playMode)
        assertEquals(4_000L, snapshot.positionMs)
        assertEquals(listOf(5L), snapshot.queue.map { it.id })
    }

    @Test
    fun unavailableWhenNothingToRestore() {
        val h = Harness()

        val outcome = h.restorer().restore()

        assertEquals(PlaybackSnapshotRestorer.Outcome.Unavailable, outcome)
        assertTrue(h.applied.isEmpty())
    }

    @Test
    fun decodeFailureIsUnavailable() {
        val h = Harness().apply {
            input = input.copy(rawSnapshotJson = "not-json", legacySongJson = "broken")
            decode = { null }
        }

        assertEquals(PlaybackSnapshotRestorer.Outcome.Unavailable, h.restorer().restore())
        assertTrue(h.applied.isEmpty())
        assertTrue(h.log.any { it == "decode:broken" })
    }

    @Test
    fun applyFailureIsUnavailableAndSwallowed() {
        val raw = PlaybackSnapshotCodec.encode(
            PlaybackSnapshot(currentSong = song(1), queue = listOf(song(1)), queueIndex = 0, playMode = PlayMode.LoopAll, positionMs = 0L)
        )
        val h = Harness().apply {
            input = input.copy(rawSnapshotJson = raw)
            applyThrows = true
        }

        assertEquals(PlaybackSnapshotRestorer.Outcome.Unavailable, h.restorer().restore())
    }
}