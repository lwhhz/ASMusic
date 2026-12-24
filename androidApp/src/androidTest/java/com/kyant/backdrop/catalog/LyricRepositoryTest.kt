package com.kyant.backdrop.catalog

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.LyricLine
import com.kyant.backdrop.catalog.appstore.music.LyricWord
import com.kyant.backdrop.catalog.appstore.music.MusicLoadError
import com.kyant.backdrop.catalog.appstore.music.MusicLoadErrorKind
import com.kyant.backdrop.catalog.appstore.music.MusicLoadResult
import com.kyant.backdrop.catalog.appstore.music.MusicState
import com.kyant.backdrop.catalog.appstore.music.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

/**
 * 歌词仓库：非网易云短路、缓存命中/按逐字需求失效、抓取失败回落旧缓存、
 * 以及开启酷狗 KRC 时的逐字歌词回退。
 *
 * 用真实 MusicCache（每个用例独立歌曲 id）验证 JSON 往返，网络抓取用假实现。
 * MusicCache 落盘在应用 filesDir 下，跨次运行会残留，所以每个用例前先清理这些 key。
 */
@RunWith(AndroidJUnit4::class)
class LyricRepositoryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val cache = MusicCache(context)

    @Before
    fun clearTestEntries() {
        (910001L..910010L).forEach { deleteCacheEntry("lyric2:$it") }
    }

    private fun deleteCacheEntry(key: String) {
        val name = MessageDigest.getInstance("SHA-1").digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        File(File(context.filesDir, "music_cache/data"), "$name.json").delete()
    }

    private fun wordLine(text: String) = LyricLine(
        timeMs = 0,
        text = text,
        words = listOf(LyricWord(timeMs = 0, durationMs = 500, text = text))
    )

    private fun plainLine(text: String) = LyricLine(timeMs = 0, text = text)

    private class Fakes {
        val resultCalls = AtomicInteger(0)
        val lyricCalls = AtomicInteger(0)
        val krcCalls = AtomicInteger(0)
        var result: suspend (Long) -> MusicLoadResult<List<LyricLine>> = { MusicLoadResult(emptyList()) }
        var lyric: suspend (Long) -> List<LyricLine>? = { null }
        var krc: suspend (Song, List<LyricLine>) -> List<LyricLine> = { _, _ -> emptyList() }
        var foreign = false
        var local = false
        var song: Song? = null
    }

    private fun repo(state: MusicState, f: Fakes) = LyricRepository(
        cache = cache,
        state = state,
        fetchLyricResult = { id -> f.resultCalls.incrementAndGet(); f.result(id) },
        fetchLyric = { id -> f.lyricCalls.incrementAndGet(); f.lyric(id) },
        appContext = context,
        isForeignSong = { f.foreign },
        isLocalSong = { f.local },
        songForKrc = { f.song },
        backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        fetchKugouKrc = { song, fallback -> f.krcCalls.incrementAndGet(); f.krc(song, fallback) }
    )

    @Test
    fun foreignAndLocalSongsShortCircuitWithoutNetwork() = runBlocking {
        val f = Fakes()
        val state = MusicState()
        val repo = repo(state, f)

        f.foreign = true
        assertTrue(repo.lyricResult(910001L).value.isEmpty())
        f.foreign = false
        f.local = true
        assertTrue(repo.lyricResult(910002L).value.isEmpty())

        assertEquals(0, f.resultCalls.get())
    }

    @Test
    fun cacheHitReturnsWithoutFetchingWhenWordsNotRequired() = runBlocking {
        val id = 910003L
        cache.write("lyric2:$id", lyricToJson(listOf(plainLine("cached"))))
        val f = Fakes()
        val state = MusicState().apply { wordByWord = false }
        val repo = repo(state, f)

        val result = repo.lyricResult(id)

        assertEquals("cached", result.value.single().text)
        assertEquals(0, f.resultCalls.get())
    }

    @Test
    fun wordByWordRejectsPlainCacheThenRecordsProbedMiss() = runBlocking {
        val id = 910004L
        cache.write("lyric2:$id", lyricToJson(listOf(plainLine("plain"))))
        val f = Fakes().apply {
            result = { MusicLoadResult(listOf(plainLine("fresh plain"))) }
        }
        val state = MusicState().apply { wordByWord = true }
        val repo = repo(state, f)

        val first = repo.lyricResult(id)
        assertEquals("fresh plain", first.value.single().text)
        assertEquals(1, f.resultCalls.get())

        // 第二次：缓存已记录 nw（确认无逐字），即使仍要逐字也不应再打网络
        val second = repo.lyricResult(id)
        assertEquals("fresh plain", second.value.single().text)
        assertEquals(1, f.resultCalls.get())
    }

    @Test
    fun kugouKrcFallbackProvidesWordTimingsWhenEnabled() = runBlocking {
        val id = 910005L
        val f = Fakes().apply {
            result = { MusicLoadResult(listOf(plainLine("netease plain"))) }
            song = Song(id = id, name = "Song", artist = "Artist")
            krc = { _, _ -> listOf(wordLine("krc word")) }
        }
        val state = MusicState().apply {
            wordByWord = true
            kugouKrcEnabled = true
        }
        val repo = repo(state, f)

        val result = repo.lyricResult(id)

        assertEquals("krc word", result.value.single().text)
        assertTrue(result.value.single().words.isNotEmpty())
        assertEquals(1, f.krcCalls.get())
    }

    @Test
    fun kugouKrcEmptyKeepsNeteaseLyrics() = runBlocking {
        val id = 910006L
        val f = Fakes().apply {
            result = { MusicLoadResult(listOf(plainLine("netease plain"))) }
            song = Song(id = id, name = "Song", artist = "Artist")
            krc = { _, _ -> emptyList() }
        }
        val state = MusicState().apply { kugouKrcEnabled = true }
        val repo = repo(state, f)

        val result = repo.lyricResult(id)

        assertEquals("netease plain", result.value.single().text)
        assertEquals(1, f.krcCalls.get())
    }

    @Test
    fun krcNotAttemptedWhenDisabledOrNoMatchingSong() = runBlocking {
        val id = 910007L
        val f = Fakes().apply {
            result = { MusicLoadResult(listOf(plainLine("plain"))) }
            song = null
            krc = { _, _ -> listOf(wordLine("should not be used")) }
        }
        val enabledState = MusicState().apply { kugouKrcEnabled = true }
        assertEquals("plain", repo(enabledState, f).lyricResult(id).value.single().text)
        assertEquals(0, f.krcCalls.get())

        val f2 = Fakes().apply {
            result = { MusicLoadResult(listOf(plainLine("plain"))) }
            song = Song(id = id, name = "Song", artist = "Artist")
        }
        val disabledState = MusicState().apply { kugouKrcEnabled = false }
        assertEquals("plain", repo(disabledState, f2).lyricResult(id).value.single().text)
        assertEquals(0, f2.krcCalls.get())
    }

    @Test
    fun fetchFailureFallsBackToRejectedStaleCache() = runBlocking {
        val id = 910008L
        // 纯文本旧缓存：逐字模式下会被拒绝，抓取失败时应回落到这条旧数据
        cache.write("lyric2:$id", lyricToJson(listOf(plainLine("stale"))))
        val error = MusicLoadError(MusicLoadErrorKind.Network, "断网")
        val f = Fakes().apply {
            result = { MusicLoadResult(emptyList(), error) }
        }
        val state = MusicState().apply { wordByWord = true }
        val repo = repo(state, f)

        val result = repo.lyricResult(id)

        assertEquals("stale", result.value.single().text)
        assertEquals(1, f.resultCalls.get())
    }

    @Test
    fun emptyFetchWithoutCacheKeepsErrorResult() = runBlocking {
        val id = 910009L
        val error = MusicLoadError(MusicLoadErrorKind.Network, "断网")
        val f = Fakes().apply {
            result = { MusicLoadResult(emptyList(), error) }
        }
        val repo = repo(MusicState(), f)

        val result = repo.lyricResult(id)

        assertTrue(result.value.isEmpty())
        assertEquals("断网", result.error?.message)
    }

    @Test
    fun emptyFreshResultWithStaleCacheReturnsStale() = runBlocking {
        val id = 910010L
        cache.write("lyric2:$id", lyricToJson(listOf(plainLine("old"))))
        val f = Fakes().apply {
            result = { MusicLoadResult(emptyList()) }
        }
        val repo = repo(MusicState(), f)

        val result = repo.lyricResult(id)

        assertEquals("old", result.value.single().text)
        assertEquals(1, f.resultCalls.get())
    }
}