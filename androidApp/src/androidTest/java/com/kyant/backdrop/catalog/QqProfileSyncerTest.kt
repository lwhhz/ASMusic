package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.MusicPlatform
import com.kyant.backdrop.catalog.appstore.music.PlatformAccount
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * QQ 凭据恢复与资料同步：无凭据短路、推送后才拉取、拉取为空 / 无账号 / 未登录不写回、
 * 占位资料被真实资料覆盖、缺字段保留原值、无变化不写回、推送失败不继续拉取。
 */
@RunWith(AndroidJUnit4::class)
class QqProfileSyncerTest {

    private class Fakes {
        var cookie: String? = "uin=o123; qqmusic_key=abc"
        val pushed = CopyOnWriteArrayList<String>()
        var push: suspend (String) -> Unit = {}
        var fetchCalls = 0
        var user: suspend () -> JSONObject? = { null }
        var account: PlatformAccount? = null
        val saved = CopyOnWriteArrayList<PlatformAccount>()
    }

    private fun syncer(f: Fakes) = QqProfileSyncer(
        readCookie = { f.cookie },
        pushCookie = { cookie -> f.pushed.add(cookie); f.push(cookie) },
        fetchUser = { f.fetchCalls++; f.user() },
        currentAccount = { f.account },
        saveAccount = { account -> f.saved.add(account) }
    )

    private fun account(
        nickname: String? = "QQ 音乐用户",
        avatarUrl: String? = null,
        userId: String = "",
        loggedIn: Boolean = true
    ) = PlatformAccount(
        platform = MusicPlatform.QQMusic,
        loggedIn = loggedIn,
        userId = userId,
        nickname = nickname,
        avatarUrl = avatarUrl,
        lastLoginAt = 100L
    )

    @Test
    fun noCookieSkipsPushFetchAndSave() = runBlocking {
        val f = Fakes().apply { cookie = null }

        syncer(f).sync()

        assertTrue(f.pushed.isEmpty())
        assertEquals(0, f.fetchCalls)
        assertTrue(f.saved.isEmpty())
    }

    @Test
    fun pushesCookieThenFetchesUser() = runBlocking {
        val events = CopyOnWriteArrayList<String>()
        val f = Fakes().apply { account = account() }
        val s = QqProfileSyncer(
            readCookie = { f.cookie },
            pushCookie = { c -> f.pushed.add(c); events.add("push") },
            fetchUser = { f.fetchCalls++; events.add("fetch"); JSONObject() },
            currentAccount = { f.account },
            saveAccount = { f.saved.add(it) }
        )

        s.sync()

        assertEquals(listOf("uin=o123; qqmusic_key=abc"), f.pushed)
        assertEquals(listOf("push", "fetch"), events)
        assertEquals(1, f.fetchCalls)
    }

    @Test
    fun nullUserResponseDoesNotTouchAccount() = runBlocking {
        val f = Fakes().apply { account = account(); user = { null } }

        syncer(f).sync()

        assertEquals(1, f.pushed.size)
        assertEquals(1, f.fetchCalls)
        assertTrue(f.saved.isEmpty())
    }

    @Test
    fun missingQqAccountDoesNothing() = runBlocking {
        val f = Fakes().apply {
            account = null
            user = { JSONObject().put("nickname", "小明").put("avatar", "https://a/x.jpg").put("uin", "42") }
        }

        syncer(f).sync()

        assertTrue(f.saved.isEmpty())
    }

    @Test
    fun loggedOutAccountIsNotUpdated() = runBlocking {
        val f = Fakes().apply {
            account = account(loggedIn = false)
            user = { JSONObject().put("nickname", "小明").put("avatar", "https://a/x.jpg").put("uin", "42") }
        }

        syncer(f).sync()

        assertTrue(f.saved.isEmpty())
    }

    @Test
    fun fetchedProfileOverridesPlaceholderAndPreservesOtherFields() = runBlocking {
        val current = account(nickname = "QQ 音乐用户", avatarUrl = null, userId = "")
        val f = Fakes().apply {
            account = current
            user = {
                JSONObject()
                    .put("nickname", "小明")
                    .put("avatar", "https://a/x.jpg")
                    .put("uin", "42")
            }
        }

        syncer(f).sync()

        assertEquals(1, f.saved.size)
        val next = f.saved.first()
        assertEquals("小明", next.nickname)
        assertEquals("https://a/x.jpg", next.avatarUrl)
        assertEquals("42", next.userId)
        assertEquals(MusicPlatform.QQMusic, next.platform)
        assertTrue(next.loggedIn)
        assertEquals(100L, next.lastLoginAt)
    }

    @Test
    fun blankFieldsKeepExistingValuesAndDoNotSave() = runBlocking {
        val current = account(nickname = "已有昵称", avatarUrl = "https://a/old.jpg", userId = "88")
        val f = Fakes().apply {
            account = current
            user = { JSONObject().put("nickname", " ").put("avatar", "").put("uin", "99") }
        }

        syncer(f).sync()

        // userId 已是 88，不会用 uin 覆盖；昵称 / 头像空白也保留原值 → 无变化不写回
        assertTrue(f.saved.isEmpty())
    }

    @Test
    fun fillsOnlyBlankUserIdWhenNoOtherFieldChanges() = runBlocking {
        val current = account(nickname = "已有昵称", avatarUrl = "https://a/old.jpg", userId = "")
        val f = Fakes().apply {
            account = current
            user = { JSONObject().put("uin", "777") }
        }

        syncer(f).sync()

        assertEquals(1, f.saved.size)
        val next = f.saved.first()
        assertEquals("777", next.userId)
        assertEquals("已有昵称", next.nickname)
        assertEquals("https://a/old.jpg", next.avatarUrl)
    }

    @Test
    fun unchangedProfileDoesNotSave() = runBlocking {
        val current = account(nickname = "小明", avatarUrl = "https://a/x.jpg", userId = "42")
        val f = Fakes().apply {
            account = current
            user = {
                JSONObject()
                    .put("nickname", "小明")
                    .put("avatar", "https://a/x.jpg")
                    .put("uin", "42")
            }
        }

        syncer(f).sync()

        assertTrue(f.saved.isEmpty())
    }

    @Test
    fun pushFailureStopsBeforeFetchingUser() = runBlocking {
        val f = Fakes().apply {
            account = account()
            push = { throw IllegalStateException("node down") }
            user = { JSONObject() }
        }

        try {
            syncer(f).sync()
            fail("pushCookie 的异常应向上抛出，由调用方决定是否忽略")
        } catch (expected: IllegalStateException) {
            assertEquals("node down", expected.message)
        }

        assertEquals(1, f.pushed.size)
        assertEquals("推送失败后不应再拉取用户资料", 0, f.fetchCalls)
        assertTrue(f.saved.isEmpty())
    }
}