package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.MusicState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * `MusicState` 里被 IO 协程和主线程共同读改写的集合。
 *
 * Compose 的 `mutableStateOf` 没有原子读改写，`x = x + y` 在两个线程并发时必然丢更新；
 * 这些增量操作因此改为加锁实现。测试用多线程压同一份状态来验证不丢条目。
 */
@RunWith(AndroidJUnit4::class)
class MusicStateSetUpdateTest {

    private fun runConcurrent(
        threads: Int,
        perThread: Int,
        block: (index: Int) -> Unit
    ) {
        val errors = ConcurrentHashMap<String, String>()
        val ready = CountDownLatch(1)
        val done = CountDownLatch(threads)
        val pool = Executors.newFixedThreadPool(threads)
        repeat(threads) { index ->
            pool.execute {
                try {
                    ready.await()
                    repeat(perThread) { block(index * perThread + it) }
                } catch (t: Throwable) {
                    errors[t.toString()] = t.message.orEmpty()
                } finally {
                    done.countDown()
                }
            }
        }
        ready.countDown()
        assertTrue("并发更新超时", done.await(60, TimeUnit.SECONDS))
        pool.shutdownNow()
        assertTrue("并发更新抛出异常: $errors", errors.isEmpty())
    }

    @Test
    fun likedIdsKeepsEveryConcurrentAddition() {
        val state = MusicState()
        val threads = 8
        val perThread = 200

        runConcurrent(threads, perThread) { i -> state.addLikedIds(listOf(i.toLong())) }

        assertEquals(threads * perThread, state.likedIds.size)
        assertTrue(state.likedIds.contains(0L))
        assertTrue(state.likedIds.contains((threads * perThread - 1).toLong()))
    }

    @Test
    fun downloadedKeysKeepsEveryConcurrentAddition() {
        val state = MusicState()
        val threads = 8
        val perThread = 200

        runConcurrent(threads, perThread) { i -> state.addDownloadedKey("k$i") }

        assertEquals(threads * perThread, state.downloadedSongKeys.size)
        assertTrue(state.downloadedSongKeys.contains("k0"))
    }

    @Test
    fun downloadedKeyRemovalOnlyTouchesTarget() {
        val state = MusicState()
        state.addDownloadedKeys(listOf("a", "b", "c"))
        assertEquals(3, state.downloadedSongKeys.size)

        state.removeDownloadedKey("b")

        assertEquals(setOf("a", "c"), state.downloadedSongKeys)
    }

    @Test
    fun heartRecommendedIdsAccumulatesAndClears() {
        val state = MusicState()
        val threads = 4
        val perThread = 100

        runConcurrent(threads, perThread) { i -> state.addHeartRecommended(i.toLong()) }
        assertEquals(threads * perThread, state.heartRecommendedIds.size)

        state.clearHeartRecommended()
        assertEquals(emptySet<Long>(), state.heartRecommendedIds)
    }

    @Test
    fun setLikedIsLastWriterWinsPerSong() {
        val state = MusicState()
        state.setLiked(7L, true)
        assertTrue(state.likedIds.contains(7L))

        state.setLiked(7L, false)
        assertTrue(!state.likedIds.contains(7L))

        // 其它歌曲不受影响
        state.setLiked(8L, true)
        state.setLiked(7L, false)
        assertTrue(state.likedIds.contains(8L))
    }
}