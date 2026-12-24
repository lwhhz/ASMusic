package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.PdoneCatalogCommit
import com.kyant.backdrop.catalog.appstore.music.PdoneScriptSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RemoteScriptCatalogTest {

    @Test
    fun catalogIsPinnedToCommitWithUniqueHashes() {
        assertEquals(20, PdoneScriptSources.size)
        assertTrue(Regex("^[0-9a-f]{40}$").matches(PdoneCatalogCommit))
        val base = "https://raw.githubusercontent.com/pdone/lx-music-source/$PdoneCatalogCommit/"
        val ids = mutableSetOf<String>()
        val urls = mutableSetOf<String>()
        val hashes = mutableSetOf<String>()
        PdoneScriptSources.forEach { source ->
            assertTrue("duplicate id: ${source.id}", ids.add(source.id))
            assertTrue("duplicate url: ${source.url}", urls.add(source.url))
            assertTrue("duplicate hash: ${source.sha256}", hashes.add(source.sha256))
            assertTrue("url not pinned: ${source.url}", source.url.startsWith(base))
            assertFalse("url still tracks main: ${source.url}", source.url.contains("/main/"))
            assertTrue("url must point to latest.js: ${source.url}", source.url.endsWith("/latest.js"))
            assertTrue("invalid sha256 for ${source.id}", ScriptIntegrity.isValidSha256(source.sha256))
            assertEquals("sha256 must be lower-case", source.sha256, source.sha256.lowercase())
        }
        assertEquals(
            "6a942987c1e111a113376fbf8ff9fb677c487058f16ce792779c72f69c4ed6de",
            PdoneScriptSources.first { it.id == "changqing" }.sha256
        )
    }

    @Test
    fun sha256MatchesKnownVectorAndRejectsMismatch() {
        val abc = "abc".toByteArray(Charsets.UTF_8)
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            ScriptIntegrity.sha256Hex(abc)
        )
        assertTrue(ScriptIntegrity.matchesSha256(abc, "BA7816BF8F01CFEA414140DE5DAE2223B00361A396177A9CB410FF61F20015AD"))
        assertFalse(ScriptIntegrity.matchesSha256(abc, "00".repeat(32)))
        assertFalse(ScriptIntegrity.matchesSha256(abc, "not-a-sha256"))
        assertFalse(ScriptIntegrity.isValidSha256(""))
        assertTrue(ScriptIntegrity.isValidSha256("00".repeat(32)))
    }
}