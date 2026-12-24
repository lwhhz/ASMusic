package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.MusicPlatform
import com.kyant.backdrop.catalog.appstore.music.Song
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 批量下载编排：本地过滤与去重、空批 / 重复排队提示、旧系统存储权限三种结果、
 * 已存在跳过 / 取流失败计入失败 / 单首异常不中断、成功与跳过写回已下载标记、结束移出队列。
 */
@RunWith(AndroidJUnit4::class)
class SongDownloaderTest {

    private class Fakes {
        var legacyDenied = false
        var requestResult: Boolean? = true
        var requestCalls = 0
        val queued = CopyOnWriteArrayList<String>()
        val storedIds = CopyOnWriteArrayList<Long>()
        val resolved = CopyOnWriteArrayList<Long>()
        val urlFor: (Long) -> String? = { id -> "https://cdn/$id.mp3" }
        val downloaded = CopyOnWriteArrayList<Long>()
        val failingDownloadIds = CopyOnWriteArrayList<Long>()
        val marked = CopyOnWriteArrayList<Long>()
        val notices = CopyOnWriteArrayList<String>()
        val failures = CopyOnWriteArrayList<String>()
        val events = CopyOnWriteArrayList<String>()
    }

    private fun song(id: Long, platform: MusicPlatform = MusicPlatform.Netease) =
        Song(id = id, name = "song-$id", artist = "artist-$id", durationMs = 200_000L, platform = platform)

    private fun downloader(f: Fakes) = SongDownloader(
        legacyStorageDenied = { f.legacyDenied },
        requestLegacyStoragePermission = { onResult ->
            f.requestCalls++
            val granted = f.requestResult
            if (granted == true) f.legacyDenied = false
            onResult(granted)
        },
        tryEnqueue = { key -> f.queued.add(key); true },
        dequeue = { key -> f.queued.remove(key); f.events.add("dequeue:$key") },
        isAlreadyStored = { s -> s.id in f.storedIds },
        resolveUrl = { s, _ ->
            f.resolved.add(s.id)
            f.urlFor(s.id)
        },
        download = { s, url ->
            if (s.id in f.failingDownloadIds) throw IllegalStateException("disk full")
            f.downloaded.add(s.id)
            f.events.add("download:${s.id}:$url")
        },
        markDownloaded = { s -> f.marked.add(s.id) },
        notify = { message -> f.notices.add(message) },
        runAsync = { block -> runBlocking { block() } },
        reportFailure = { error -> f.failures.add(error.javaClass.simpleName) }
    )

    @Test
    fun localOnlyBatchNotifiesAlreadyOnDevice() {
        val f = Fakes()

        downloader(f).enqueue(listOf(song(1, MusicPlatform.Local)))

        assertEquals(listOf("所选歌曲已在本机"), f.notices)
        assertTrue(f.queued.isEmpty())
        assertTrue(f.resolved.isEmpty())
    }

    @Test
    fun duplicatePlatformKeysInBatchAreDownloadedOnce() {
        val f = Fakes()

        downloader(f).enqueue(listOf(song(1), song(1), song(2)))

        assertEquals(listOf("已排队下载 2 首", "已下载 2 首，已存在 0 首，失败 0 首"), f.notices)
        assertEquals(listOf(1L, 2L), f.downloaded)
        assertEquals(listOf(1L, 2L), f.marked)
        assertTrue("结束后应全部移出下载队列", f.queued.isEmpty())
    }

    @Test
    fun alreadyQueuedBatchNotifiesAndDoesNotRun() {
        val f = Fakes()
        val d = SongDownloader(
            legacyStorageDenied = { false },
            requestLegacyStoragePermission = {},
            tryEnqueue = { false },
            dequeue = {},
            isAlreadyStored = { false },
            resolveUrl = { _, _ -> "url" },
            download = { _, _ -> },
            markDownloaded = {},
            notify = { f.notices.add(it) },
            runAsync = { f.events.add("runAsync") },
            reportFailure = {}
        )

        d.enqueue(listOf(song(1)))

        assertEquals(listOf("所选歌曲已在下载队列中"), f.notices)
        assertTrue(f.events.isEmpty())
    }

    @Test
    fun legacyPermissionDeniedRequestsThenProceedsWhenGranted() {
        val f = Fakes().apply { legacyDenied = true; requestResult = true }

        downloader(f).enqueue(listOf(song(1)))

        assertEquals(1, f.requestCalls)
        assertEquals(listOf(1L), f.downloaded)
        assertEquals(listOf("已排队下载 1 首", "已下载 1 首，已存在 0 首，失败 0 首"), f.notices)
    }

    @Test
    fun legacyPermissionDeniedAndRejectedToasts() {
        val f = Fakes().apply { legacyDenied = true; requestResult = false }

        downloader(f).enqueue(listOf(song(1)))

        assertEquals(1, f.requestCalls)
        assertEquals(listOf("请允许存储权限后再下载"), f.notices)
        assertTrue(f.queued.isEmpty())
        assertTrue(f.downloaded.isEmpty())
    }

    @Test
    fun legacyPermissionUnavailableToasts() {
        val f = Fakes().apply { legacyDenied = true; requestResult = null }

        downloader(f).enqueue(listOf(song(1)))

        assertEquals(listOf("请在应用内开启存储权限后再下载"), f.notices)
        assertTrue(f.downloaded.isEmpty())
    }

    @Test
    fun storedSongsSkippedAndMissingUrlCountsAsFailure() {
        val f = Fakes().apply { storedIds.add(1L) }
        val d = SongDownloader(
            legacyStorageDenied = { false },
            requestLegacyStoragePermission = {},
            tryEnqueue = { key -> f.queued.add(key); true },
            dequeue = { key -> f.queued.remove(key) },
            isAlreadyStored = { s -> s.id in f.storedIds },
            resolveUrl = { s, _ -> if (s.id == 2L) null else "https://cdn/${s.id}.mp3" },
            download = { s, url -> f.downloaded.add(s.id) },
            markDownloaded = { s -> f.marked.add(s.id) },
            notify = { f.notices.add(it) },
            runAsync = { block -> runBlocking { block() } },
            reportFailure = { f.failures.add(it.javaClass.simpleName) }
        )

        d.enqueue(listOf(song(1), song(2), song(3)))

        assertEquals(listOf(3L), f.downloaded)
        assertEquals("已存在与成功都应写回已下载标记，取流失败的不写", listOf(1L, 3L), f.marked)
        assertEquals(
            listOf("已排队下载 3 首", "已下载 1 首，已存在 1 首，失败 1 首。请检查音源、网络和存储空间"),
            f.notices
        )
        assertTrue(f.queued.isEmpty())
    }

    @Test
    fun downloadExceptionIsReportedWithoutStoppingBatch() {
        val f = Fakes().apply { failingDownloadIds.add(1L) }

        downloader(f).enqueue(listOf(song(1), song(2)))

        assertEquals(listOf("IllegalStateException"), f.failures)
        assertEquals(listOf(2L), f.downloaded)
        assertEquals("失败的歌曲不应写回已下载标记", listOf(2L), f.marked)
        assertEquals(
            listOf("已排队下载 2 首", "已下载 1 首，已存在 0 首，失败 1 首。请检查音源、网络和存储空间"),
            f.notices
        )
        assertTrue("即使有失败也应移出下载队列", f.queued.isEmpty())
    }

    @Test
    fun pickedQualityIsForwardedToResolveAndPermissionRetryKeepsIt() {
        val f =
            Fakes().apply {
                legacyDenied = true
                requestResult = true
            }
        val resolvedQualities = CopyOnWriteArrayList<String?>()
        val d =
            SongDownloader(
                legacyStorageDenied = { f.legacyDenied },
                requestLegacyStoragePermission = { onResult ->
                    f.requestCalls++
                    f.legacyDenied = false
                    onResult(true)
                },
                tryEnqueue = { key ->
                    f.queued.add(key)
                    true
                },
                dequeue = { key -> f.queued.remove(key) },
                isAlreadyStored = { false },
                resolveUrl = { s, quality ->
                    resolvedQualities.add(quality)
                    f.resolved.add(s.id)
                    "https://cdn/${s.id}.mp3"
                },
                download = { s, _ -> f.downloaded.add(s.id) },
                markDownloaded = { s -> f.marked.add(s.id) },
                notify = { f.notices.add(it) },
                runAsync = { block -> runBlocking { block() } },
                reportFailure = { f.failures.add(it.javaClass.simpleName) },
            )

        d.enqueue(listOf(song(1)), qualityLevel = "lossless")

        assertEquals(listOf("lossless"), resolvedQualities)
        assertEquals(listOf(1L), f.downloaded)
    }
}
