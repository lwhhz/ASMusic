package com.asmusic.expressive.ui.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverMeteorStateTest {
    @Test
    fun chargingEmitsMoreParticlesAsChargeGrows() =
        runBlocking {
            val state = CoverMeteorState()
            state.updateCoverBounds(centerInRoot = Offset(500f, 500f), radiusPx = 300f)
            state.updateOverlayOrigin(Offset.Zero)

            state.beginCharge()
            state.setCharge(0f)
            state.step(0.05f)
            val earlyCount = state.particles.size

            state.setCharge(1f)
            repeat(20) { state.step(0.05f) }

            assertTrue("expected charge to emit particles", state.particles.isNotEmpty())
            assertTrue("expected more particles at full charge, early=$earlyCount", state.particles.size > earlyCount)
            assertTrue("particles should stay capped", state.particles.size <= 220)
            assertTrue(state.simulationRunning)
        }

    @Test
    fun burstCreatesShockwavesAndStopsAfterParticlesFade() =
        runBlocking {
            val state = CoverMeteorState()
            state.updateCoverBounds(centerInRoot = Offset(600f, 400f), radiusPx = 240f)
            state.updateOverlayOrigin(Offset.Zero)
            state.beginCharge()
            state.setCharge(1f)

            state.triggerBurst()

            assertFalse(state.active)
            assertEquals(2, state.shockwaves.size)
            assertEquals(88, state.particles.count { it.isBurst })
            assertTrue(state.simulationRunning)

            repeat(80) { state.step(0.05f) }
            assertTrue("particles should expire", state.particles.isEmpty())
            assertTrue("shockwaves should expire", state.shockwaves.isEmpty())
            assertFalse("simulation should stop once all effects fade", state.simulationRunning)
        }

    @Test
    fun resetClearsChargeAndParticles() =
        runBlocking {
            val state = CoverMeteorState()
            state.updateCoverBounds(centerInRoot = Offset(100f, 100f), radiusPx = 80f)
            state.beginCharge()
            state.setCharge(0.8f)
            state.step(0.05f)
            state.triggerBurst()

            state.reset()

            assertFalse(state.active)
            assertFalse(state.simulationRunning)
            assertEquals(0f, state.charge.value, 0.0001f)
            assertEquals(0f, state.punch.value, 0.0001f)
            assertTrue(state.particles.isEmpty())
            assertTrue(state.shockwaves.isEmpty())
        }

    @Test
    fun burstWithoutCoverBoundsDoesNotSpawnEffects() =
        runBlocking {
            val state = CoverMeteorState()
            state.triggerBurst()

            assertTrue(state.particles.isEmpty())
            assertTrue(state.shockwaves.isEmpty())
        }

    @Test
    fun meteorColorsStayVividAndDistinct() {
        val colors =
            meteorColors(
                primary = Color(0xFF3B5A9A),
                tertiary = Color(0xFF6B5B7B),
                palette = listOf(Color.Black, Color.White, Color(0xFF00AA44)),
            )

        assertTrue("expected a varied meteor palette, got $colors", colors.size >= 6)
        assertEquals(colors.size, colors.toSet().size)
        assertTrue(colors.all { it.alpha == 1f })
        val vividCount = colors.count { maxOf(it.red, it.green, it.blue) - minOf(it.red, it.green, it.blue) > 0.25f }
        assertTrue("expected most meteor colors to be saturated, got $colors", vividCount >= colors.size - 1)
    }
}
