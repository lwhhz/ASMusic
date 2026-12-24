package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * 取流候选探测：2xx/3xx 可用、404 不可用且不二次请求、416 回退 HEAD 再判、非法 URL 直接判死、
 * 并发探测先成功者胜出、全死返回 null、超预算返回 null。
 */
@RunWith(AndroidJUnit4::class)
class StreamProberTest {

    private class LocalProbeServer(
        private val respond: (method: String, path: String, hasRange: Boolean) -> Int
    ) : Closeable {
        private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val port: Int get() = server.localPort
        val hits = CopyOnWriteArrayList<String>()

        private val thread = Thread {
            while (!server.isClosed) {
                try {
                    server.accept().use { socket ->
                        val reader = socket.getInputStream().bufferedReader()
                        val requestLine = reader.readLine() ?: return@use
                        val parts = requestLine.split(" ")
                        var hasRange = false
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            if (line.startsWith("Range:", ignoreCase = true)) hasRange = true
                        }
                        val method = parts.getOrElse(0) { "" }
                        val path = parts.getOrElse(1) { "/" }
                        hits += "$method $path range=$hasRange"
                        val code = respond(method, path, hasRange)
                        val out = socket.getOutputStream()
                        out.write(
                            "HTTP/1.1 $code X\r\nContent-Length: 1\r\nConnection: close\r\n\r\nx"
                                .toByteArray()
                        )
                        out.flush()
                    }
                } catch (_: Exception) {
                    // server closed or client cancelled
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

        fun url(path: String) = "http://127.0.0.1:$port$path"

        override fun close() {
            runCatching { server.close() }
        }
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(2, TimeUnit.SECONDS)
        .build()

    private var server: LocalProbeServer? = null

    @After
    fun tearDown() {
        server?.close()
    }

    private fun serve(respond: (String, String, Boolean) -> Int): LocalProbeServer =
        LocalProbeServer(respond).also { server = it }

    @Test
    fun okRangeResponseCountsAsPlayable() = runBlocking {
        val s = serve { _, _, _ -> 206 }
        val prober = StreamProber(client)

        assertTrue(prober.isPlayable(s.url("/ok")))

        assertEquals(listOf("GET /ok range=true"), s.hits.toList())
    }

    @Test
    fun notFoundIsDeadWithoutRetry() = runBlocking {
        val s = serve { _, _, _ -> 404 }
        val prober = StreamProber(client)

        assertFalse(prober.isPlayable(s.url("/gone")))

        assertEquals(listOf("GET /gone range=true"), s.hits.toList())
    }

    @Test
    fun range416RetriesWithHeadAndAccepts2xx() = runBlocking {
        val s = serve { method, _, hasRange ->
            if (hasRange) 416 else if (method == "HEAD") 200 else 500
        }
        val prober = StreamProber(client)

        assertTrue(prober.isPlayable(s.url("/headonly")))

        assertEquals(
            listOf("GET /headonly range=true", "HEAD /headonly range=false"),
            s.hits.toList()
        )
    }

    @Test
    fun range416WithFailingHeadIsDead() = runBlocking {
        val s = serve { _, _, _ -> 416 }
        val prober = StreamProber(client)

        assertFalse(prober.isPlayable(s.url("/dead")))

        assertEquals(2, s.hits.size)
        assertTrue(s.hits[1].startsWith("HEAD "))
    }

    @Test
    fun malformedUrlIsDeadWithoutThrowing() = runBlocking {
        val prober = StreamProber(client)

        assertNull(prober.probeCode("not a url", range = true, head = false))
        assertFalse(prober.isPlayable("not a url"))
    }

    @Test
    fun firstPlayableWithEmptyListReturnsNull() = runBlocking {
        val prober = StreamProber(client)

        assertNull(prober.firstPlayable(emptyList()))
    }

    @Test
    fun firstPlayablePicksWinnerAmongDeadCandidates() = runBlocking {
        val s = serve { _, path, _ -> if (path == "/good") 200 else 404 }
        val prober = StreamProber(client)

        val winner = prober.firstPlayable(
            listOf(s.url("/bad1"), s.url("/good"), s.url("/bad2")),
            budgetMs = 3_000L
        )

        assertEquals(s.url("/good"), winner)
    }

    @Test
    fun firstPlayableReturnsNullWhenAllDead() = runBlocking {
        val s = serve { _, _, _ -> 404 }
        val prober = StreamProber(client)

        assertNull(prober.firstPlayable(listOf(s.url("/a"), s.url("/b")), budgetMs = 3_000L))
    }

    @Test
    fun firstPlayableTimesOutWithinBudget() = runBlocking {
        val s = serve { _, _, _ ->
            Thread.sleep(1_500)
            200
        }
        val prober = StreamProber(client)
        val start = System.currentTimeMillis()

        val result = prober.firstPlayable(listOf(s.url("/slow")), budgetMs = 200L)

        val elapsed = System.currentTimeMillis() - start
        assertNull(result)
        assertTrue("应在预算附近返回，实际 ${elapsed}ms", elapsed < 1_200)
    }
}