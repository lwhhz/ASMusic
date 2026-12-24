package com.asmusic.expressive.ui.design

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
class MusicPulseAndSheetTest {
    @Test
    fun beatEnvelopeStartsSilentRisesAndDecaysWithAlternatingAccent() {
        assertEquals(0f, beatEnvelope(0f), 0.0001f)
        val firstBeatPeak = beatEnvelope(0.045f)
        val firstBeatTail = beatEnvelope(0.4f)
        val secondBeatPeak = beatEnvelope(MUSIC_BEAT_PERIOD_SECONDS + 0.045f)

        assertTrue("peak should be visible", firstBeatPeak > 0.2f)
        assertTrue("later phase should decay", firstBeatTail < firstBeatPeak)
        assertTrue("odd beats should be softer accents", secondBeatPeak < firstBeatPeak)
        assertTrue("envelope stays normalised", beatEnvelope(0.02f) <= 1f)
    }

    @Test
    fun musicPulseStateTracksPlaybackAndResetsCleanly() {
        val state = MusicPulseState()
        state.activate()
        state.advance(0.03f)
        state.advance(0.03f)
        assertTrue(state.active)
        assertTrue(state.beatClock > 0f)
        assertTrue(state.beatPulse > 0f)

        state.deactivate()
        assertFalse(state.active)
        assertEquals(0f, state.beatPulse, 0.0001f)

        state.reset()
        assertEquals(0f, state.beatClock, 0.0001f)
        assertEquals(0f, state.beatPulse, 0.0001f)
    }

    @Test
    fun skipPairDrawsDistinctShapesAndAvoidsPreviousPair() {
        val pool = ExpressiveShapes.skipShapePool
        val random = Random(20261224)
        var pair = ExpressiveShapes.skipPair(random = random)
        assertTrue(pair.first in pool)
        assertTrue(pair.second in pool)
        assertNotEquals(pair.first, pair.second)

        repeat(24) {
            val previous = pair
            pair = ExpressiveShapes.skipPair(exclude = previous, random = random)
            assertNotEquals(previous.first, pair.first)
            assertNotEquals(previous.second, pair.second)
            assertNotEquals(pair.first, pair.second)
        }
    }

    @Test
    fun playerCoverShapeOptionsCoverAutoAndExplicitPolygons() {
        val options = PlayerCoverShapeOption.entries
        assertEquals(9, options.size)
        assertEquals(9, options.map { it.id }.toSet().size)
        assertEquals(PlayerCoverShapeOption.Auto, PlayerCoverShapeOption.fromId("unknown"))

        val auto = PlayerCoverShapeOption.Auto.resolve("track-7")
        assertSame(ExpressiveShapes.trackCover("track-7"), auto)

        val diamond = PlayerCoverShapeOption.fromId("puffy_diamond")
        assertNotNull(diamond.polygon)
        assertSame(diamond.polygon, diamond.resolve("track-7"))
        val explicitCount = options.count { it.polygon != null }
        assertEquals(8, explicitCount)
    }

    @Test
    fun playerSheetStateDragClampsAndReducedMotionSettlesImmediately() {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val sheet = PlayerSheetState(scope)
        assertFalse(sheet.overlayActive)
        assertEquals(0f, sheet.progress, 0.0001f)

        sheet.beginDrag()
        assertTrue(sheet.overlayActive)
        sheet.dragTo(0.4f)
        assertEquals(0.4f, sheet.progress, 0.0001f)
        sheet.dragTo(2f)
        assertEquals(1f, sheet.progress, 0.0001f)
        sheet.dragTo(-1f)
        assertEquals(0f, sheet.progress, 0.0001f)

        sheet.settle(1f, reduceMotion = true)
        assertEquals(1f, sheet.progress, 0.0001f)
        assertTrue(sheet.overlayActive)

        sheet.settle(0f, reduceMotion = true)
        assertEquals(0f, sheet.progress, 0.0001f)
        assertFalse(sheet.overlayActive)

        sheet.snap(0.7f)
        assertEquals(0.7f, sheet.progress, 0.0001f)
        assertTrue(sheet.overlayActive)
    }
}
