package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.MusicPlatform
import com.kyant.backdrop.catalog.appstore.music.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 取流编排：本地歌曲直接返回 null、新鲜缓存命中直接复用且不探测候选、过期 / 不可用缓存被忽略、
 * 脚本候选可用时优先并写回缓存、脚本全挂时网易云回落官方并采用实际档位、
 * 官方地址不可用或抛异常返回 null、候选解析异常不中断官方回退、非网易云不走官方。
 */
@RunWith(AndroidJUnit4::class)
class StreamResolverTest {

    private fun song(id: Long = 1, platform: MusicPlatform = MusicPlatform.Netease) =
        Song(id = id, name = "song-$id", artist = "a", durationMs = 1000L, platform = platform, sourceId = id.toString())

    private class Harness {
        var scope: CoroutineScope? = null
        val cache = mutableMapOf<String, Pair<String, Long>>()
        var now = 1_000_000L
        val log = CopyOnWriteArrayList<String>()
        var playable: suspend (String) -> Boolean = { true }
        var hasScripts = false
        var candidates: suspend (String, String) -> List<String> = { _, _ -> emptyList() }
        var firstPlayable: suspend (List<String>, Long) -> String? = { list, _ ->
            list.firstOrNull { playable(it) }
        }
        var official: suspend (Song, String) -> ResolvedStream? = { _, _ -> null }

        fun resolver() = StreamResolver(
            scope = scope!!,
            cachedUrl = { key -> log += "getCache:$key"; cache[key] },
            putCachedUrl = { key, value -> log += "putCache:$key"; cache[key] = value },
            isPlayable = { url -> log += "probe:$url"; playable(url) },
            hasEnabledScripts = { hasScripts },
            candidatesFor = { json, quality ->
                log += "candidates:$quality"
                candidates(json, quality)
            },
            firstPlayable = { list, budget ->
                log += "firstPlayable:${list.size}:$budget"
                firstPlayable(list, budget)
            },
            officialUrl = { s, quality ->
                log += "official:$quality"
                official(s, quality)
            },
            now = { now }
        )
    }

    private fun withScope(block: suspend (CoroutineScope) -> Unit) = runBlocking { block(this) }

    @Test
    fun localSongReturnsNullImmediately() = withScope { scope ->
        val h = Harness().apply { this.scope = scope }
        val result = h.resolver().resolve(song(platform = MusicPlatform.Local), "lossless")

        assertNull(result)
        assertTrue("本地歌曲不应读缓存或触发脚本", h.log.isEmpty())
    }

    @Test
    fun freshCacheHitReusesUrlWithoutResolvingAgain() = withScope { scope ->
        val h = Harness().apply { this.scope = scope }
        h.cache["1:lossless"] = "https://cached" to (h.now - 1_000L)

        val result = h.resolver().resolve(song(), "lossless")

        assertEquals(ResolvedStream("https://cached", "lossless"), result)
        assertTrue(h.log.any { it == "probe:https://cached" })
        assertTrue(h.log.none { it.startsWith("candidates:") || it.startsWith("official:") })
    }

    @Test
    fun staleCacheAndDeadCachedUrlAreIgnored() = withScope { scope ->
        val h = Harness().apply {
            this.scope = scope
            hasScripts = false
        }
        h.cache["1:lossless"] = "https://old" to (h.now - StreamResolver.CACHE_TTL_MS - 1)
        h.firstPlayable = { _, _ -> null }

        val none = h.resolver().resolve(song(), "lossless")
        assertNull(none)
        assertTrue(h.log.any { it == "candidates:lossless" })

        h.log.clear()
        h.cache["1:lossless"] = "https://dead" to (h.now - 1_000L)
        h.playable = { it != "https://dead" }
        h.firstPlayable = { list, _ -> if ("https://alive" in list) "https://alive" else null }
        h.candidates = { _, _ -> listOf("https://dead", "https://alive") }

        val result = h.resolver().resolve(song(), "lossless")
        assertEquals(ResolvedStream("https://alive", "lossless"), result)
    }

    @Test
    fun scriptCandidateWinsAndIsCached() = withScope { scope ->
        val h = Harness().apply {
            this.scope = scope
            hasScripts = true
            candidates = { _, _ -> listOf("https://a", "https://b") }
            firstPlayable = { _, _ -> "https://b" }
            official = { _, _ -> ResolvedStream("https://official", "hires") }
        }

        val result = h.resolver().resolve(song(), "lossless")

        assertEquals(ResolvedStream("https://b", "lossless"), result)
        assertEquals("https://b" to h.now, h.cache["1:lossless"])
    }

    @Test
    fun officialFallbackUsesReturnedLevelWhenScriptsFail() = withScope { scope ->
        val h = Harness().apply {
            this.scope = scope
            hasScripts = false
            candidates = { _, _ -> emptyList() }
            official = { _, _ -> ResolvedStream("https://official", "hires") }
        }

        val result = h.resolver().resolve(song(), "lossless")

        assertEquals(ResolvedStream("https://official", "hires"), result)
        assertEquals("https://official" to h.now, h.cache["1:lossless"])
    }

    @Test
    fun blankOfficialLevelFallsBackToRequestedQuality() = withScope { scope ->
        val h = Harness().apply {
            this.scope = scope
            official = { _, _ -> ResolvedStream("https://official", " ") }
        }

        assertEquals(ResolvedStream("https://official", "lossless"), h.resolver().resolve(song(), "lossless"))
    }

    @Test
    fun officialUrlUnplayableOrBlankReturnsNullWithoutCacheWrite() = withScope { scope ->
        val h = Harness().apply {
            this.scope = scope
            official = { _, _ -> ResolvedStream("https://dead", "hires") }
            playable = { false }
        }
        assertNull(h.resolver().resolve(song(), "lossless"))
        assertTrue(h.cache.isEmpty())

        h.official = { _, _ -> ResolvedStream("   ", "hires") }
        assertNull(h.resolver().resolve(song(), "lossless"))
        assertTrue(h.cache.isEmpty())
    }

    @Test
    fun officialExceptionAndCandidateExceptionAreSwallowed() = withScope { scope ->
        val h = Harness().apply {
            this.scope = scope
            candidates = { _, _ -> error("node down") }
            official = { _, _ -> error("api down") }
        }
        assertNull(h.resolver().resolve(song(), "lossless"))
        assertTrue(h.cache.isEmpty())
    }

    @Test
    fun nonNeteaseSongNeverCallsOfficial() = withScope { scope ->
        val h = Harness().apply {
            this.scope = scope
            official = { _, _ -> ResolvedStream("https://official", "hires") }
        }

        val result = h.resolver().resolve(song(platform = MusicPlatform.QQMusic), "lossless")

        assertNull(result)
        assertTrue(h.log.none { it.startsWith("official:") })
        assertTrue(h.log.any { it.startsWith("candidates:") })
    }
}