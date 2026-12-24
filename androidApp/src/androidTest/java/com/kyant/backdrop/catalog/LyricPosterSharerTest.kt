package com.kyant.backdrop.catalog

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 歌词海报分享：位图落盘为 PNG，并构造带读取授权与 ClipData 缩略图 URI 的系统分享 Intent。
 */
@RunWith(AndroidJUnit4::class)
class LyricPosterSharerTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun sharePosterWritesPngAndLaunchesChooserWithPermission() {
        val dir = File(context.cacheDir, "share")
        val before = dir.listFiles()?.map { it.name }?.toSet() ?: emptySet()
        val launched = mutableListOf<Intent>()
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)

        try {
            LyricPosterSharer(context) { launched.add(it) }.sharePosterBitmap(bitmap)

            val created = (dir.listFiles()?.map { it.name }?.toSet() ?: emptySet()) - before
            assertEquals(1, created.size)
            val file = File(dir, created.first())
            assertTrue(created.first().startsWith("lyric-poster-"))
            assertTrue(created.first().endsWith(".png"))
            assertTrue(file.length() > 0L)

            assertEquals(1, launched.size)
            val chooser = launched.single()
            assertEquals(Intent.ACTION_CHOOSER, chooser.action)
            assertTrue(chooser.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
            assertTrue(chooser.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)

            @Suppress("DEPRECATION")
            val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            assertNotNull(send)
            send!!
            assertEquals(Intent.ACTION_SEND, send.action)
            assertEquals("image/png", send.type)
            @Suppress("DEPRECATION")
            assertNotNull(send.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM))
            assertNotNull(send.clipData)
            assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        } finally {
            dir.listFiles()?.forEach { f ->
                if (f.name !in before) f.delete()
            }
            bitmap.recycle()
        }
    }
}