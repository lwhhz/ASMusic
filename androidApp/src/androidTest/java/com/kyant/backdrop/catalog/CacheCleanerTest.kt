package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.CacheScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 清除缓存分范围：All 清全部 + 音频；Data / Images / Audio 各自只调对应清理；
 * 每种范围清理完都会刷新缓存信息与最近播放列表。
 */
@RunWith(AndroidJUnit4::class)
class CacheCleanerTest {

    private class Fakes {
        val events = CopyOnWriteArrayList<String>()
    }

    private fun cleaner(f: Fakes) = CacheCleaner(
        clearData = { f.events.add("clearData") },
        clearImages = { f.events.add("clearImages") },
        clearAll = { f.events.add("clearAll") },
        clearAudio = { f.events.add("clearAudio") },
        refreshCacheInfo = { f.events.add("cacheInfo") },
        refreshRecentSongs = { f.events.add("recentSongs") },
        dispatcher = Dispatchers.Unconfined
    )

    @Test
    fun allScopeClearsEverythingIncludingAudioThenRefreshes() = runBlocking {
        val f = Fakes()

        cleaner(f).clear(CacheScope.All)

        assertEquals(
            listOf("clearAll", "clearAudio", "cacheInfo", "recentSongs"),
            f.events
        )
    }

    @Test
    fun dataScopeOnlyClearsDataThenRefreshes() = runBlocking {
        val f = Fakes()

        cleaner(f).clear(CacheScope.Data)

        assertEquals(listOf("clearData", "cacheInfo", "recentSongs"), f.events)
    }

    @Test
    fun imagesScopeOnlyClearsImagesThenRefreshes() = runBlocking {
        val f = Fakes()

        cleaner(f).clear(CacheScope.Images)

        assertEquals(listOf("clearImages", "cacheInfo", "recentSongs"), f.events)
    }

    @Test
    fun audioScopeOnlyClearsAudioThenRefreshes() = runBlocking {
        val f = Fakes()

        cleaner(f).clear(CacheScope.Audio)

        assertEquals(listOf("clearAudio", "cacheInfo", "recentSongs"), f.events)
    }

    @Test
    fun cleanupFailurePropagatesAndSkipsRefresh() = runBlocking {
        val events = CopyOnWriteArrayList<String>()
        val c = CacheCleaner(
            clearData = { events.add("clearData"); throw IllegalStateException("disk busy") },
            clearImages = { events.add("clearImages") },
            clearAll = { events.add("clearAll") },
            clearAudio = { events.add("clearAudio") },
            refreshCacheInfo = { events.add("cacheInfo") },
            refreshRecentSongs = { events.add("recentSongs") },
            dispatcher = Dispatchers.Unconfined
        )

        val error = runCatching { c.clear(CacheScope.Data) }.exceptionOrNull()

        assertTrue(error is IllegalStateException)
        assertEquals(listOf("clearData"), events)
    }
}