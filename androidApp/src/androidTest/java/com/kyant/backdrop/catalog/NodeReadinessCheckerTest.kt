package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.MusicPlatform
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

/**
 * Node 就绪探测：Node 拉起失败直接返回、健康字段轮询直到 ready、
 * down/missing 立即失败、超时次数上限、QQ 就绪后同步资料且同步失败不影响就绪结论。
 */
@RunWith(AndroidJUnit4::class)
class NodeReadinessCheckerTest {

    private class Fakes {
        var ensure: () -> Boolean = { true }
        var lastError: () -> String? = { null }
        var healthCalls = AtomicInteger(0)
        var health: suspend () -> JSONObject? = { null }
        var syncCalls = AtomicInteger(0)
        var sync: suspend () -> Unit = {}
        var delays = mutableListOf<Long>()
    }

    private fun checker(f: Fakes, maxAttempts: Int = 4, pollIntervalMs: Long = 500L) =
        NodeReadinessChecker(
            ensureNode = f.ensure,
            nodeLastError = f.lastError,
            fetchHealth = { f.healthCalls.incrementAndGet(); f.health() },
            syncQqProfile = { f.syncCalls.incrementAndGet(); f.sync() },
            delay = { ms -> f.delays.add(ms) },
            maxAttempts = maxAttempts,
            pollIntervalMs = pollIntervalMs
        )

    private fun health(tx: String? = null, kg: String? = null): JSONObject = JSONObject().apply {
        tx?.let { put("tx", it) }
        kg?.let { put("kg", it) }
    }

    @Test
    fun nodeUnavailableFailsImmediatelyWithoutHealthCalls() = runBlocking {
        val f = Fakes().apply { ensure = { false }; lastError = { "extract failed" } }

        assertFalse(checker(f).awaitReady(MusicPlatform.QQMusic))
        assertEquals(0, f.healthCalls.get())
        assertTrue(f.delays.isEmpty())
        assertEquals(0, f.syncCalls.get())
    }

    @Test
    fun neteaseAndLocalReadyOnFirstHealthyResponse() = runBlocking {
        val f = Fakes().apply { health = { health(tx = "starting", kg = "starting") } }

        assertTrue(checker(f).awaitReady(MusicPlatform.Netease))
        assertTrue(checker(f).awaitReady(MusicPlatform.Local))
        assertEquals(2, f.healthCalls.get())
        assertTrue(f.delays.isEmpty())
        assertEquals("非 QQ 不应同步资料", 0, f.syncCalls.get())
    }

    @Test
    fun qqPollsUntilReadyThenSyncsProfile() = runBlocking {
        val sequence = ArrayDeque(listOf<JSONObject?>(null, health(tx = "starting"), health(tx = "ready")))
        val f = Fakes().apply {
            health = { sequence.removeFirstOrNull() }
        }

        val ok = checker(f).awaitReady(MusicPlatform.QQMusic)

        assertTrue(ok)
        assertEquals(3, f.healthCalls.get())
        assertEquals(listOf(500L, 500L), f.delays)
        assertEquals(1, f.syncCalls.get())
    }

    @Test
    fun kugouReadyImmediatelyWithoutProfileSync() = runBlocking {
        val f = Fakes().apply { health = { health(tx = "starting", kg = "ready") } }

        assertTrue(checker(f).awaitReady(MusicPlatform.Kugou))
        assertEquals(1, f.healthCalls.get())
        assertTrue(f.delays.isEmpty())
        assertEquals(0, f.syncCalls.get())
    }

    @Test
    fun downAndMissingFailFastWithoutWaiting() = runBlocking {
        val down = Fakes().apply { health = { health(tx = "down") } }
        assertFalse(checker(down).awaitReady(MusicPlatform.QQMusic))
        assertEquals(1, down.healthCalls.get())
        assertTrue(down.delays.isEmpty())

        val missing = Fakes().apply { health = { health(kg = "missing") } }
        assertFalse(checker(missing).awaitReady(MusicPlatform.Kugou))
        assertEquals(1, missing.healthCalls.get())
        assertTrue(missing.delays.isEmpty())
    }

    @Test
    fun unknownFieldKeepsPollingThenTimesOut() = runBlocking {
        val f = Fakes().apply { health = { health(tx = "starting") } }

        assertFalse(checker(f, maxAttempts = 4, pollIntervalMs = 200L).awaitReady(MusicPlatform.QQMusic))
        assertEquals(4, f.healthCalls.get())
        assertEquals(listOf(200L, 200L, 200L, 200L), f.delays)
        assertEquals(0, f.syncCalls.get())
    }

    @Test
    fun qqProfileSyncFailureDoesNotFailReadiness() = runBlocking {
        val f = Fakes().apply {
            health = { health(tx = "ready") }
            sync = { throw IllegalStateException("sync boom") }
        }

        assertTrue(checker(f).awaitReady(MusicPlatform.QQMusic))
        assertEquals(1, f.syncCalls.get())
    }
}