package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kyant.backdrop.catalog.appstore.music.AmllLyricIndex
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class AmllLyricIndexTest {

    private val root: File = File(
        InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
        "amll_index_test_" + System.nanoTime()
    ).apply { mkdirs() }

    @After
    fun cleanup() {
        root.deleteRecursively()
    }

    @Test
    fun buildsBucketsAndFindsByIdAndNormalizedTitle() {
        val source = File(root, "index.jsonl")
        val lines = listOf(
            "not json at all",
            "x".repeat(17_000),
            entry("12345", "Hello World", "Artist A", "raw-lyrics/alpha.ttml"),
            entry("67890", "hello-world", "Artist B", "raw-lyrics/beta.ttml")
        )
        source.writeText(lines.joinToString("\n"))
        val dir = File(root, "buckets")

        assertFalse(AmllLyricIndex.isReady(source, dir))
        assertTrue(AmllLyricIndex.build(source, dir))
        assertTrue(AmllLyricIndex.isReady(source, dir))

        assertEquals("raw-lyrics/alpha.ttml", AmllLyricIndex.lookup(dir, 12345L, "unused", ""))
        assertEquals(
            "raw-lyrics/beta.ttml",
            AmllLyricIndex.lookup(dir, 0L, "Hello, World!", "Artist B")
        )
        assertEquals(
            "raw-lyrics/alpha.ttml",
            AmllLyricIndex.lookup(dir, 0L, "hello world", "Artist A")
        )
        assertNull(AmllLyricIndex.lookup(dir, 999L, "Missing Song", "Nobody"))
        assertNull(AmllLyricIndex.lookup(dir, 999L, "", ""))
    }

    @Test
    fun rebuildReplacesStaleBucketsAfterSourceChanges() {
        val source = File(root, "index.jsonl")
        source.writeText(entry("111", "First Song", "Singer", "raw-lyrics/first.ttml"))
        val dir = File(root, "buckets")
        assertTrue(AmllLyricIndex.build(source, dir))
        assertEquals("raw-lyrics/first.ttml", AmllLyricIndex.lookup(dir, 111L, "", ""))

        source.writeText(entry("222", "Second Song", "Singer", "raw-lyrics/second.ttml"))
        assertFalse(AmllLyricIndex.isReady(source, dir))
        assertTrue(AmllLyricIndex.build(source, dir))
        assertTrue(AmllLyricIndex.isReady(source, dir))
        assertNull(AmllLyricIndex.lookup(dir, 111L, "", ""))
        assertEquals("raw-lyrics/second.ttml", AmllLyricIndex.lookup(dir, 222L, "", ""))
    }

    private fun entry(id: String, name: String, artist: String, raw: String): String {
        val metadata = JSONArray()
            .put(JSONArray().put("musicName").put(JSONArray().put(name)))
            .put(JSONArray().put("artists").put(JSONArray().put(artist)))
            .put(JSONArray().put("ncmMusicId").put(JSONArray().put(id)))
        return JSONObject()
            .put("rawLyricFile", raw)
            .put("metadata", metadata)
            .toString()
    }
}