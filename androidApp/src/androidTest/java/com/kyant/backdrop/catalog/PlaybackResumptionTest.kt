package com.kyant.backdrop.catalog

import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class PlaybackResumptionTest {

    @Test
    fun systemPlayRequestResumesPersistedSong() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val config = AppConfig(context)
        val snapshot = PlaybackSnapshotCodec.decode(config.playbackSnapshotJson)
        val legacySong = JSONObject(config.lastSongJson.ifBlank { "{}" })
        val savedTitle = snapshot?.currentSong?.name ?: legacySong.optString("name")
        assumeTrue("requires a persisted last song", savedTitle.isNotBlank())
        val savedPos = snapshot?.positionMs ?: config.lastSongPosMs

        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val futureRef = AtomicReference<com.google.common.util.concurrent.ListenableFuture<MediaController>>()
        instrumentation.runOnMainSync {
            futureRef.set(MediaController.Builder(context, token).buildAsync())
        }
        val controller = futureRef.get().get(15, TimeUnit.SECONDS)
        try {
            instrumentation.runOnMainSync { controller.play() }
            val deadline = SystemClock.uptimeMillis() + 30_000L
            var item: MediaItem? = null
            while (SystemClock.uptimeMillis() < deadline) {
                instrumentation.runOnMainSync { item = controller.currentMediaItem }
                if (item != null) break
                Thread.sleep(100)
            }
            val resumed = item
            assertNotNull("onPlaybackResumption should provide a playable MediaItem", resumed)
            assertEquals(
                "resumed item should keep the persisted song metadata",
                savedTitle,
                resumed!!.mediaMetadata.title?.toString()
            )
            // The media item must carry a real playable URI (not just metadata).
            val uri = resumed.localConfiguration?.uri?.toString().orEmpty()
            assertTrue("resumed item should have a URI, was: $uri", uri.isNotBlank())

            if (savedPos > 0L) {
                var position = 0L
                val posDeadline = SystemClock.uptimeMillis() + 5_000L
                while (SystemClock.uptimeMillis() < posDeadline) {
                    instrumentation.runOnMainSync { position = controller.currentPosition }
                    if (position >= savedPos - 2_000L) break
                    Thread.sleep(100)
                }
                assertTrue(
                    "resumed position $position should be near saved $savedPos",
                    position >= savedPos - 2_000L
                )
            }
        } finally {
            instrumentation.runOnMainSync { controller.release() }
        }
    }
}