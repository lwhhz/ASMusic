package com.kyant.backdrop.catalog

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AudioCacheManifestTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefsName = "audio_cache_manifest_test"
    private val manifest = AudioCacheManifest(context, prefsName)

    @Before
    fun setUp() {
        manifest.clear()
    }

    @After
    fun tearDown() {
        manifest.clear()
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun markCompleteStoresFullMetadata() {
        manifest.markComplete("js_1_hires", "https://example.test/a.flac", 12_345L)
        val entry = manifest.get("js_1_hires")
        assertNotNull(entry)
        assertEquals("https://example.test/a.flac", entry!!.url)
        assertEquals(12_345L, entry.totalBytes)
        assertTrue(entry.complete)
        assertTrue(entry.updatedAt > 0L)
    }

    @Test
    fun incompleteOrMissingEntriesAreNotTrusted() {
        assertNull(manifest.get("missing"))
        manifest.markComplete("js_2_hires", "https://example.test/b.flac", 0L)
        assertNull("zero-byte completion must not be recorded", manifest.get("js_2_hires"))

        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit()
            .putString("js_2_hires", "{not-json")
            .commit()
        assertNull("corrupt entry must be ignored", manifest.get("js_2_hires"))
    }

    @Test
    fun removeAndClearDropOldEntries() {
        manifest.markComplete("js_3_hires", "https://example.test/c.flac", 100L)
        manifest.markComplete("js_4_hires", "https://example.test/d.flac", 200L)
        manifest.remove("js_3_hires")
        assertNull(manifest.get("js_3_hires"))
        assertNotNull(manifest.get("js_4_hires"))
        manifest.clear()
        assertNull(manifest.get("js_4_hires"))
        assertFalse(context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).all.isNotEmpty())
    }
}