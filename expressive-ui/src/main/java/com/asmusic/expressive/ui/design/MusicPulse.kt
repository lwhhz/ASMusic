package com.asmusic.expressive.ui.design

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.isActive
import kotlin.math.exp
import kotlin.math.floor

/**
 * Lightweight playback rhythm clock shared by the cover, ripples and giant skip controls.
 *
 * The real player reports position at a 500ms cadence, which is too coarse for a beat-like visual,
 * so the visual layer runs its own frame clock while playback is active. It intentionally never
 * claims to be beat detection: it provides a steady, accent-varied pulse that starts/stops with
 * actual playback and resets when the track changes.
 */
@Stable
class MusicPulseState {
    var beatClock by mutableFloatStateOf(0f)
        private set
    var beatPulse by mutableFloatStateOf(0f)
        private set
    var active by mutableStateOf(false)
        private set

    fun advance(dtSeconds: Float) {
        val dt = dtSeconds.coerceIn(0f, 0.05f)
        beatClock += dt
        beatPulse = beatEnvelope(beatClock)
    }

    fun reset() {
        beatClock = 0f
        beatPulse = 0f
        active = false
    }

    fun activate() {
        active = true
    }

    fun deactivate() {
        beatPulse = 0f
        active = false
    }
}

internal const val MUSIC_BEAT_PERIOD_SECONDS = 0.56f

internal fun beatEnvelope(clockSeconds: Float): Float {
    if (clockSeconds <= 0f) return 0f
    val beats = clockSeconds / MUSIC_BEAT_PERIOD_SECONDS
    val beatIndex = floor(beats).toInt()
    val phase = beats - floor(beats)
    val attack = (phase / 0.07f).coerceIn(0f, 1f)
    val decay = exp(-phase * 4.6f)
    val accent = if (beatIndex % 2 == 0) 1f else 0.72f
    return (attack * decay * accent).coerceIn(0f, 1f)
}

@Composable
fun rememberMusicPulse(
    isPlaying: Boolean,
    reduceMotion: Boolean,
    trackKey: String,
): MusicPulseState? {
    val state = remember(trackKey) { MusicPulseState() }
    LaunchedEffect(isPlaying, reduceMotion, trackKey) {
        if (!isPlaying || reduceMotion) {
            state.deactivate()
            return@LaunchedEffect
        }
        state.activate()
        var last = withFrameNanos { it }
        while (isActive) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
            last = now
            state.advance(dt)
        }
    }
    return if (isPlaying && !reduceMotion) state else null
}
