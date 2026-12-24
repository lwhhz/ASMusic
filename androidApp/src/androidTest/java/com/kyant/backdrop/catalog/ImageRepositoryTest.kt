package com.kyant.backdrop.catalog

import androidx.compose.ui.graphics.ImageBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 图片加载仓库：缓存命中不触发下载、远程尺寸与请求尺寸分离、
 * 同 key 并发请求合并、Inflight 结束后清理、封面取色与异常兜底。
 */
@RunWith(AndroidJUnit4::class)
class ImageRepositoryTest {

    private fun bitmap(edge: Int = 4): ImageBitmap = ImageBitmap(edge, edge)

    private class Fakes {
        val readKeys = CopyOnWriteArrayList<String>()
        val writeCalls = CopyOnWriteArrayList<String>()
        val remoteCalls = CopyOnWriteArrayList<Pair<String, Int>>()
        var readCache: suspend (String, Int) -> ImageBitmap? = { _, _ -> null }
        var writeCache: suspend (String, ImageBitmap) -> ImageBitmap = { _, b -> b }
        var fetchRemote: suspend (String, Int) -> ImageBitmap? = { _, _ -> null }
    }

    private fun repo(
        f: Fakes,
        scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        extractPalette: (android.graphics.Bitmap, Int) -> List<Int> = { _, count -> listOf(count) }
    ) = ImageRepository(
        scope = scope,
        readCache = { url, maxEdge -> f.readKeys.add("$url@$maxEdge"); f.readCache(url, maxEdge) },
        writeCache = { url, b -> f.writeCalls.add(url); f.writeCache(url, b) },
        fetchRemote = { url, maxEdge -> f.remoteCalls.add(url to maxEdge); f.fetchRemote(url, maxEdge) },
        extractPalette = extractPalette
    )

    @Test
    fun cacheHitSkipsRemoteFetchAndForwardsMaxEdge() = runBlocking {
        val cached = bitmap()
        val f = Fakes().apply {
            readCache = { _, _ -> cached }
            fetchRemote = { _, _ -> error("缓存命中不应下载") }
        }

        val result = repo(f).image("https://img/a", 128)

        assertSame(cached, result)
        assertEquals(listOf("https://img/a@128"), f.readKeys)
        assertTrue(f.remoteCalls.isEmpty())
        assertTrue(f.writeCalls.isEmpty())
    }

    @Test
    fun cacheMissFetchesAtDiskEdgeAndWritesThrough() = runBlocking {
        val remote = bitmap()
        val stored = bitmap(2)
        val f = Fakes().apply {
            fetchRemote = { _, _ -> remote }
            writeCache = { _, _ -> stored }
        }

        val result = repo(f).image("https://img/b", 256)

        assertSame(stored, result)
        assertEquals(listOf("https://img/b" to 800), f.remoteCalls)
        assertEquals(listOf("https://img/b"), f.writeCalls)
    }

    @Test
    fun remoteNullReturnsNullWithoutWritingCache() = runBlocking {
        val f = Fakes().apply { fetchRemote = { _, _ -> null } }

        assertNull(repo(f).image("https://img/c", 128))
        assertEquals(1, f.remoteCalls.size)
        assertTrue(f.writeCalls.isEmpty())
    }

    @Test
    fun concurrentRequestsForSameKeyShareSingleRemoteFetch() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val bmp = bitmap()
        val f = Fakes().apply {
            fetchRemote = { _, _ ->
                started.complete(Unit)
                gate.await()
                bmp
            }
        }
        val repo = repo(f)

        val jobs = (1..6).map {
            async(Dispatchers.Default) { repo.image("https://img/same", 128) }
        }
        started.await()
        // 给其他协程时间加入 inflight 等待同一个 Deferred
        delay(200)
        gate.complete(Unit)

        val results = jobs.awaitAll()
        assertEquals(1, f.remoteCalls.size)
        assertTrue(results.all { it === bmp || it == bmp })
        assertTrue(f.writeCalls.size <= 1)
    }

    @Test
    fun differentMaxEdgeUsesSeparateInflightKeys() = runBlocking {
        val f = Fakes().apply { fetchRemote = { _, _ -> bitmap() } }
        val repo = repo(f)

        repo.image("https://img/d", 128)
        repo.image("https://img/d", 256)

        assertEquals(
            listOf("https://img/d" to 800, "https://img/d" to 800),
            f.remoteCalls
        )
    }

    @Test
    fun inflightEntryIsRemovedAfterCompletionSoCacheIsUsedNextTime() = runBlocking {
        var stored: ImageBitmap? = null
        val f = Fakes().apply {
            readCache = { _, _ -> stored }
            fetchRemote = { _, _ -> bitmap() }
            writeCache = { _, b -> stored = b; b }
        }
        val repo = repo(f)

        assertNotNull(repo.image("https://img/e", 128))
        assertNotNull(repo.image("https://img/e", 128))

        assertEquals("第二次应命中缓存而不是再次下载", 1, f.remoteCalls.size)
    }

    @Test
    fun coverPaletteUsesDefaultEdgeAndExtractsColors() = runBlocking {
        val f = Fakes().apply { readCache = { _, _ -> bitmap() } }
        val repo = repo(f, extractPalette = { _, count -> listOf(count, 7, 8, 9) })

        val colors = repo.coverPalette("https://img/p")

        assertEquals(listOf(4, 7, 8, 9), colors)
        assertEquals(listOf("https://img/p@512"), f.readKeys)
        assertTrue(f.remoteCalls.isEmpty())
    }

    @Test
    fun coverPaletteReturnsNullWhenCoverMissing() = runBlocking {
        var extractCalls = 0
        val f = Fakes().apply { fetchRemote = { _, _ -> null } }
        val repo = repo(f, extractPalette = { _, _ -> extractCalls++; listOf(1) })

        assertNull(repo.coverPalette("https://img/missing"))
        assertEquals(0, extractCalls)
    }

    @Test
    fun coverPaletteSwallowsImageLoadFailure() = runBlocking {
        val f = Fakes().apply { fetchRemote = { _, _ -> throw IllegalStateException("network down") } }
        val repo = repo(f)

        assertNull(repo.coverPalette("https://img/fail"))
    }
}