package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.MusicPlatform
import com.kyant.backdrop.catalog.appstore.music.PlatformAccount
import com.kyant.backdrop.catalog.appstore.music.UserProfile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 网易云凭据生效与登出：cookie 清洗保存、清缓存与登录态、资料成功/为空/抛异常三种回落、
 * 账号字段与昵称兜底、登出清空字段与刷新缓存信息。
 */
@RunWith(AndroidJUnit4::class)
class NeteaseAccountSessionTest {

    private class Fakes {
        val events = CopyOnWriteArrayList<String>()
        val cookies = CopyOnWriteArrayList<String?>()
        var clearCalls = 0
        var fetchCalls = 0
        var profile: suspend () -> UserProfile? = { null }
        val loggedIn = CopyOnWriteArrayList<Boolean>()
        val nicknames = CopyOnWriteArrayList<String?>()
        val avatars = CopyOnWriteArrayList<String?>()
        val accounts = CopyOnWriteArrayList<PlatformAccount>()
        val logouts = CopyOnWriteArrayList<MusicPlatform>()
        val toasts = CopyOnWriteArrayList<String>()
        var cacheInfoCalls = 0
    }

    private fun session(f: Fakes) = NeteaseAccountSession(
        saveCookie = { f.cookies.add(it); f.events.add("cookie") },
        clearCache = { f.clearCalls++; f.events.add("clearCache") },
        fetchProfile = { f.fetchCalls++; f.events.add("fetchProfile"); f.profile() },
        setLoggedIn = { f.loggedIn.add(it); f.events.add("loggedIn:$it") },
        setNickname = { f.nicknames.add(it); f.events.add("nickname") },
        setAvatarUrl = { f.avatars.add(it); f.events.add("avatar") },
        upsertAccount = { f.accounts.add(it); f.events.add("upsert") },
        logoutPlatform = { f.logouts.add(it); f.events.add("logoutPlatform") },
        notify = { f.toasts.add(it); f.events.add("toast") },
        refreshCacheInfo = { f.cacheInfoCalls++; f.events.add("cacheInfo") },
        now = { 2000L }
    )

    @Test
    fun applyCookieSavesCleanedCookieClearsCacheAndUsesProfile() = runBlocking {
        val f = Fakes().apply {
            profile = { UserProfile(userId = 123L, nickname = "阿云", avatarUrl = "https://a/wy.png") }
        }

        session(f).applyCookie(" MUSIC_U=abc; Path=/; MUSIC_U=abc; __csrf=def; Max-Age=3600 ")

        assertEquals(listOf("MUSIC_U=abc; __csrf=def"), f.cookies)
        assertEquals(1, f.clearCalls)
        assertEquals(1, f.fetchCalls)
        assertEquals(listOf(true), f.loggedIn)
        assertEquals(listOf("阿云"), f.nicknames)
        assertEquals(listOf("https://a/wy.png"), f.avatars)
        assertEquals(1, f.accounts.size)
        val account = f.accounts.first()
        assertEquals(MusicPlatform.Netease, account.platform)
        assertTrue(account.loggedIn)
        assertEquals("123", account.userId)
        assertEquals("阿云", account.nickname)
        assertEquals("https://a/wy.png", account.avatarUrl)
        assertEquals(2000L, account.lastLoginAt)
        assertTrue("凭据生效不应走平台登出", f.logouts.isEmpty())
        assertTrue("资料正常时不应提示失败", f.toasts.isEmpty())
        assertEquals(1, f.cacheInfoCalls)
        // 关键顺序：先存 cookie、清缓存、置登录态，再拉资料，最后写账号并刷新缓存信息
        assertEquals(
            listOf("cookie", "clearCache", "loggedIn:true", "fetchProfile", "nickname", "avatar", "upsert", "cacheInfo"),
            f.events
        )
    }

    @Test
    fun applyCookieFallsBackWhenProfileUnavailable() = runBlocking {
        val f = Fakes().apply { profile = { null } }

        session(f).applyCookie("MUSIC_U=abc")

        assertEquals(listOf(true), f.loggedIn)
        assertEquals(listOf("网易云用户"), f.nicknames)
        assertEquals(1, f.avatars.size)
        assertNull(f.avatars.first())
        assertEquals(listOf("登录凭证未生效，请重新扫码"), f.toasts)
        val account = f.accounts.first()
        assertTrue(account.loggedIn)
        assertEquals("", account.userId)
        assertEquals("网易云用户", account.nickname)
        assertNull(account.avatarUrl)
        assertEquals(1, f.cacheInfoCalls)
    }

    @Test
    fun applyCookieSwallowsProfileFetchException() = runBlocking {
        val f = Fakes().apply { profile = { throw IllegalStateException("network down") } }

        session(f).applyCookie("MUSIC_U=abc")

        assertEquals(listOf(true), f.loggedIn)
        assertEquals(listOf("网易云用户"), f.nicknames)
        assertEquals(listOf("登录凭证未生效，请重新扫码"), f.toasts)
        assertEquals(1, f.accounts.size)
        assertEquals(1, f.cacheInfoCalls)
    }

    @Test
    fun logoutClearsSessionFieldsAndRefreshesCacheInfo() = runBlocking {
        val f = Fakes()

        session(f).logout()

        assertEquals(listOf(MusicPlatform.Netease), f.logouts)
        assertEquals(listOf<String?>(null), f.cookies)
        assertEquals(1, f.clearCalls)
        assertEquals(listOf(false), f.loggedIn)
        assertEquals(listOf<String?>(null), f.nicknames)
        assertEquals(listOf<String?>(null), f.avatars)
        assertTrue(f.accounts.isEmpty())
        assertTrue(f.toasts.isEmpty())
        assertEquals(0, f.fetchCalls)
        assertEquals(1, f.cacheInfoCalls)
        assertEquals(
            listOf("logoutPlatform", "cookie", "clearCache", "loggedIn:false", "nickname", "avatar", "cacheInfo"),
            f.events
        )
    }
}