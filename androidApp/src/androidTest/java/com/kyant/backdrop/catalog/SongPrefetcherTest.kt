package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.LyricLine
import com.kyant.backdrop.catalog.appstore.music.MusicPlatform
import com.kyant.backdrop.catalog.appstore.music.Song
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 切歌预热：非网易云直接跳过；歌词 / 封面缓存命中不重复拉取；
 * 冷缓存时拉取并写入（空歌词不写）；无封面地址不碰图片；图片拉取失败不落盘。
 */
@RunWith(AndroidJUnit4::class)
class SongPrefetcherTest {

    private fun song(
        id: Long = 5,
        platform: MusicPlatform = MusicPlatform.Netease,
        cover: String? = "https://x/cover.jpg"
    ) = Song(id = id, name = "song-$id", artist = "a", durationMs = 1000L, platform = platform, sourceId = id.toString(), coverUrl = cover)

    private class Harness {
        val log = CopyOnWriteArrayList<String>()
        val lyricCache = mutableMapOf<String, JSONObject>()
        val lyricFetchReturn = mutableMapOf<Long, List<LyricLine>?>()
        var imageCached = false
        var imageReturn: String? = "img-bytes"
        val writtenLyrics = CopyOnWriteArrayList<String>()
        val putImages = CopyOnWriteArrayList<String>()
        val fetchedImages = CopyOnWriteArrayList<String>()
        val fetchedLyrics = CopyOnWriteArrayList<Long>()

        fun prefetcher() = SongPrefetcher<String>(
            lyricCacheKey = { "lyric2:$it" },
            readLyricCache = { key ->
                log += "readLyric:$key"
                lyricCache[key]
            },
            writeLyricCache = { key, data ->
                log += "writeLyric:$key"
                lyricCache[key] = data
                writtenLyrics += data.toString()
            },
            fetchLyric = { id ->
                log += "fetchLyric:$id"
                fetchedLyrics += id
                lyricFetchReturn[id]
            },
            encodeLyric = { lines -> JSONObject().put("n", lines.size).put("first", lines.first().text) },
            isImageCached = { url ->
                log += "imageCached:$url"
                imageCached
            },
            fetchImage = { url ->
                log += "fetchImage:$url"
                fetchedImages += url
                imageReturn
            },
            putImage = { url, data ->
                log += "putImage:$url"
                putImages += "$url|$data"
            }
        )
    }

    @Test
    fun nonNeteaseSongSkipsEverything() = runBlocking {
        val h = Harness()
        h.prefetcher().prefetch(song(platform = MusicPlatform.QQMusic))

        assertTrue(h.log.isEmpty())
    }

    @Test
    fun coldCachesFetchAndStoreLyricAndCover() = runBlocking {
        val h = Harness()
        h.lyricFetchReturn[5] = listOf(LyricLine(0, "第一行"), LyricLine(1000, "第二行"))
        h.prefetcher().prefetch(song())

        assertEquals(listOf(5L), h.fetchedLyrics.toList())
        assertTrue(h.writtenLyrics.single().contains("\"n\":2"))
        assertEquals(listOf("https://x/cover.jpg"), h.fetchedImages.toList())
        assertEquals(listOf("https://x/cover.jpg|img-bytes"), h.putImages.toList())
        assertEquals(
            listOf("readLyric:lyric2:5", "fetchLyric:5", "writeLyric:lyric2:5", "imageCached:https://x/cover.jpg", "fetchImage:https://x/cover.jpg", "putImage:https://x/cover.jpg"),
            h.log.toList()
        )
    }

    @Test
    fun warmCachesAreNotFetchedAgain() = runBlocking {
        val h = Harness()
        h.lyricCache["lyric2:5"] = JSONObject().put("cached", true)
        h.imageCached = true
        h.prefetcher().prefetch(song())

        assertTrue(h.fetchedLyrics.isEmpty())
        assertTrue(h.fetchedImages.isEmpty())
        assertTrue(h.writtenLyrics.isEmpty())
        assertTrue(h.putImages.isEmpty())
    }

    @Test
    fun emptyOrMissingLyricIsNotWritten() = runBlocking {
        val h = Harness()
        h.lyricFetchReturn[5] = emptyList()
        h.prefetcher().prefetch(song(cover = null))

        assertEquals(listOf(5L), h.fetchedLyrics.toList())
        assertTrue(h.writtenLyrics.isEmpty())
        assertTrue(h.lyricCache.isEmpty())

        h.lyricFetchReturn.remove(5)
        h.prefetcher().prefetch(song(cover = null))
        assertEquals(2, h.fetchedLyrics.size)
        assertTrue(h.writtenLyrics.isEmpty())
    }

    @Test
    fun missingCoverUrlSkipsImageAndStillWarmsLyric() = runBlocking {
        val h = Harness()
        h.lyricFetchReturn[5] = listOf(LyricLine(0, "only"))
        h.prefetcher().prefetch(song(cover = null))

        assertEquals(1, h.writtenLyrics.size)
        assertTrue(h.log.none { it.startsWith("imageCached") || it.startsWith("fetchImage") || it.startsWith("putImage") })
    }

    @Test
    fun failedImageFetchIsNotStored() = runBlocking {
        val h = Harness()
        h.lyricCache["lyric2:5"] = JSONObject().put("cached", true)
        h.imageReturn = null
        h.prefetcher().prefetch(song())

        assertEquals(listOf("https://x/cover.jpg"), h.fetchedImages.toList())
        assertTrue(h.putImages.isEmpty())
    }
}