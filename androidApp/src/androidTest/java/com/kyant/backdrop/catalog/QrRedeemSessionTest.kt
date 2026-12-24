package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.QrStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 网易云扫码待兑换：记住 key、没有 key 不查询、查询失败 / 未确认 / 无 cookie 保留 key 返回 false、
 * 确认成功先 applyCookie 再清 key 返回 true、applyCookie 异常向上抛出且保留 key。
 */
@RunWith(AndroidJUnit4::class)
class QrRedeemSessionTest {

    private class Fakes {
        var key: String? = null
        var checkCalls = 0
        var status: suspend () -> QrStatus? = { null }
        val applied = CopyOnWriteArrayList<String>()
        val events = CopyOnWriteArrayList<String>()
    }

    private fun session(f: Fakes) = QrRedeemSession(
        readKey = { f.key },
        saveKey = { value -> f.key = value; f.events.add("save:$value") },
        checkQr = { f.checkCalls++; f.events.add("check"); f.status() },
        applyCookie = { cookie -> f.applied.add(cookie); f.events.add("apply:$cookie") }
    )

    @Test
    fun rememberSavesKeyToLocalConfig() {
        val f = Fakes()

        session(f).remember("qr-key-1")

        assertEquals("qr-key-1", f.key)
    }

    @Test
    fun noKeyReturnsFalseWithoutChecking() = runBlocking {
        val f = Fakes().apply { key = null }

        val ok = session(f).redeem()

        assertFalse(ok)
        assertEquals(0, f.checkCalls)
        assertTrue(f.applied.isEmpty())
    }

    @Test
    fun checkFailureReturnsFalseAndKeepsKey() = runBlocking {
        val f = Fakes().apply {
            key = "k"
            status = { throw IllegalStateException("network down") }
        }

        val ok = session(f).redeem()

        assertFalse(ok)
        assertEquals("k", f.key)
        assertTrue(f.applied.isEmpty())
    }

    @Test
    fun waitingStatusReturnsFalseAndKeepsKey() = runBlocking {
        val f = Fakes().apply {
            key = "k"
            status = { QrStatus(code = 801, message = "等待扫码", cookie = null) }
        }

        val ok = session(f).redeem()

        assertFalse(ok)
        assertEquals("k", f.key)
        assertTrue(f.applied.isEmpty())
    }

    @Test
    fun confirmedWithoutCookieIsNotSuccess() = runBlocking {
        val f = Fakes().apply {
            key = "k"
            status = { QrStatus(code = 803, message = "ok", cookie = " ") }
        }

        val ok = session(f).redeem()

        assertFalse("803 但 cookie 为空白不算成功", ok)
        assertEquals("k", f.key)
        assertTrue(f.applied.isEmpty())
    }

    @Test
    fun confirmedAppliesCookieThenClearsKey() = runBlocking {
        val f = Fakes().apply {
            key = "k"
            status = { QrStatus(code = 803, message = "ok", cookie = "MUSIC_U=abc") }
        }

        val ok = session(f).redeem()

        assertTrue(ok)
        assertEquals(listOf("MUSIC_U=abc"), f.applied)
        assertEquals("key 应在凭据生效后才清空", null, f.key)
        assertEquals(listOf("check", "apply:MUSIC_U=abc", "save:null"), f.events)
    }

    @Test
    fun applyCookieFailurePropagatesAndKeepsKey() = runBlocking {
        val f = Fakes().apply {
            key = "k"
            status = { QrStatus(code = 803, message = "ok", cookie = "MUSIC_U=abc") }
        }
        val s = QrRedeemSession(
            readKey = { f.key },
            saveKey = { value -> f.key = value },
            checkQr = { f.status() },
            applyCookie = { throw IllegalStateException("cache locked") }
        )

        val error = runCatching { s.redeem() }.exceptionOrNull()

        assertTrue(error is IllegalStateException)
        assertEquals("k", f.key)
    }
}