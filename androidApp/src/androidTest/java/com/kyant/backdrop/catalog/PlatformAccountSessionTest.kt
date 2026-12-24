package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.MusicPlatform
import com.kyant.backdrop.catalog.appstore.music.PlatformAccount
import com.kyant.backdrop.catalog.appstore.music.QrLoginStatus
import com.kyant.backdrop.catalog.appstore.music.QrState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 扫码登录确认与登出收尾：各平台凭据写入 / 清空分支、账号字段与昵称兜底、提示文案。
 */
@RunWith(AndroidJUnit4::class)
class PlatformAccountSessionTest {

    private class Fakes {
        val txWrites = CopyOnWriteArrayList<String?>()
        val kgWrites = CopyOnWriteArrayList<String?>()
        val accounts = CopyOnWriteArrayList<PlatformAccount>()
        val logouts = CopyOnWriteArrayList<MusicPlatform>()
        val toasts = CopyOnWriteArrayList<String>()
        var now = 1234L
    }

    private fun session(f: Fakes) = PlatformAccountSession(
        saveCookieTx = { f.txWrites.add(it) },
        saveCookieKg = { f.kgWrites.add(it) },
        upsertAccount = { f.accounts.add(it) },
        logoutPlatform = { f.logouts.add(it) },
        notify = { f.toasts.add(it) },
        now = { f.now }
    )

    private fun status(
        credential: String? = "cred",
        nickname: String? = null,
        avatarUrl: String? = null,
        userId: String = ""
    ) = QrLoginStatus(
        state = QrState.Confirmed,
        message = "ok",
        credential = credential,
        nickname = nickname,
        avatarUrl = avatarUrl,
        userId = userId
    )

    @Test
    fun qqConfirmSavesCookieTxAndUpsertsAccountWithFallbackNickname() {
        val f = Fakes()

        session(f).onConfirmed(MusicPlatform.QQMusic, status(credential = "qq-cookie"))

        assertEquals(listOf<String?>("qq-cookie"), f.txWrites)
        assertTrue(f.kgWrites.isEmpty())
        assertEquals(1, f.accounts.size)
        val account = f.accounts.first()
        assertEquals(MusicPlatform.QQMusic, account.platform)
        assertTrue(account.loggedIn)
        assertEquals("QQ 音乐 用户", account.nickname)
        assertNull(account.avatarUrl)
        assertEquals("", account.userId)
        assertEquals(1234L, account.lastLoginAt)
        assertEquals(listOf("QQ 音乐 登录成功"), f.toasts)
        assertTrue(f.logouts.isEmpty())
    }

    @Test
    fun kugouConfirmSavesCookieKgAndKeepsProfileFields() {
        val f = Fakes()

        session(f).onConfirmed(
            MusicPlatform.Kugou,
            status(credential = "kg-cookie", nickname = "酷狗用户", avatarUrl = "https://a/kg.jpg", userId = "55")
        )

        assertEquals(listOf<String?>("kg-cookie"), f.kgWrites)
        assertTrue(f.txWrites.isEmpty())
        val account = f.accounts.first()
        assertEquals(MusicPlatform.Kugou, account.platform)
        assertEquals("酷狗用户", account.nickname)
        assertEquals("https://a/kg.jpg", account.avatarUrl)
        assertEquals("55", account.userId)
        assertEquals(listOf("酷狗音乐 登录成功"), f.toasts)
    }

    @Test
    fun neteaseConfirmDoesNotTouchPlatformCookies() {
        val f = Fakes()

        session(f).onConfirmed(MusicPlatform.Netease, status(credential = "wy"))

        assertTrue(f.txWrites.isEmpty())
        assertTrue(f.kgWrites.isEmpty())
        val account = f.accounts.first()
        assertEquals(MusicPlatform.Netease, account.platform)
        assertTrue(account.loggedIn)
        assertEquals("网易云音乐 用户", account.nickname)
        assertEquals(listOf("网易云音乐 登录成功"), f.toasts)
    }

    @Test
    fun localConfirmDoesNotTouchPlatformCookies() {
        val f = Fakes()

        session(f).onConfirmed(MusicPlatform.Local, status(credential = "local"))

        assertTrue(f.txWrites.isEmpty())
        assertTrue(f.kgWrites.isEmpty())
        assertEquals(MusicPlatform.Local, f.accounts.first().platform)
        assertEquals("本地 用户", f.accounts.first().nickname)
        assertEquals(listOf("本地 登录成功"), f.toasts)
    }

    @Test
    fun qqLogoutClearsCookieTxCallsPlatformLogoutAndToasts() {
        val f = Fakes()

        session(f).onLogout(MusicPlatform.QQMusic)

        assertEquals(listOf<String?>(null), f.txWrites)
        assertTrue(f.kgWrites.isEmpty())
        assertEquals(listOf(MusicPlatform.QQMusic), f.logouts)
        assertEquals(listOf("已退出 QQ 音乐"), f.toasts)
        assertTrue(f.accounts.isEmpty())
    }

    @Test
    fun kugouLogoutClearsCookieKgCallsPlatformLogoutAndToasts() {
        val f = Fakes()

        session(f).onLogout(MusicPlatform.Kugou)

        assertEquals(listOf<String?>(null), f.kgWrites)
        assertTrue(f.txWrites.isEmpty())
        assertEquals(listOf(MusicPlatform.Kugou), f.logouts)
        assertEquals(listOf("已退出 酷狗音乐"), f.toasts)
    }

    @Test
    fun neteaseLogoutDoesNotTouchPlatformCookies() {
        val f = Fakes()

        session(f).onLogout(MusicPlatform.Netease)

        assertTrue(f.txWrites.isEmpty())
        assertTrue(f.kgWrites.isEmpty())
        assertEquals(listOf(MusicPlatform.Netease), f.logouts)
        assertEquals(listOf("已退出 网易云音乐"), f.toasts)
    }
}