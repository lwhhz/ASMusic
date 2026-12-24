package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.MusicPlatform
import com.kyant.backdrop.catalog.appstore.music.MusicState
import com.kyant.backdrop.catalog.appstore.music.PlatformAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 账号集合（多平台登录态 / 昵称 / 头像）的持久化与恢复。 */
@RunWith(AndroidJUnit4::class)
class AccountStoreTest {

    @Test
    fun saveThenRestoreKeepsEveryField() {
        var backing = ""
        val store = AccountStore(read = { backing }, write = { backing = it })
        val state = MusicState()
        state.accounts = listOf(
            PlatformAccount(
                platform = MusicPlatform.QQMusic,
                loggedIn = true,
                userId = "qq-10086",
                nickname = "听歌的人",
                avatarUrl = "https://example.com/a.png",
                lastLoginAt = 1_700_000_000_000L,
                participateInSearch = true
            ),
            PlatformAccount(
                platform = MusicPlatform.Kugou,
                loggedIn = false,
                userId = "",
                nickname = null,
                avatarUrl = null,
                lastLoginAt = 0L,
                participateInSearch = false
            )
        )

        store.save(state)

        val restored = MusicState()
        AccountStore(read = { backing }, write = {}).restore(restored)

        assertEquals(2, restored.accounts.size)
        val qq = restored.accounts.first { it.platform == MusicPlatform.QQMusic }
        assertTrue(qq.loggedIn)
        assertEquals("qq-10086", qq.userId)
        assertEquals("听歌的人", qq.nickname)
        assertEquals("https://example.com/a.png", qq.avatarUrl)
        assertEquals(1_700_000_000_000L, qq.lastLoginAt)
        assertTrue(qq.participateInSearch)

        val kg = restored.accounts.first { it.platform == MusicPlatform.Kugou }
        assertFalse(kg.loggedIn)
        assertEquals("", kg.userId)
        assertNull(kg.nickname)
        assertNull(kg.avatarUrl)
        assertFalse(kg.participateInSearch)
    }

    @Test
    fun restoreSyncsPrimaryAccountIntoLegacyFields() {
        val json = """
            [
              {"p": "tx", "in": true, "u": "1", "n": "QQ 用户", "a": "http://a", "t": 5, "s": true},
              {"p": "wy", "in": true, "u": "2", "n": "网易用户", "a": "http://b", "t": 9, "s": true}
            ]
        """.trimIndent()
        val state = MusicState()

        AccountStore(read = { json }, write = {}).restore(state)

        assertEquals(2, state.accounts.size)
        // 网易云账号优先作为主账号同步到旧字段
        assertTrue(state.loggedIn)
        assertEquals("网易用户", state.nickname)
        assertEquals("http://b", state.avatarUrl)
    }

    @Test
    fun restoreSkipsBrokenEntriesAndUnknownPlatforms() {
        val json = """
            [
              {"p": "unknown", "in": true},
              {"p": "kg", "in": true, "u": "3", "n": "酷狗用户"},
              "not-an-object"
            ]
        """.trimIndent()
        val state = MusicState()

        AccountStore(read = { json }, write = {}).restore(state)

        assertEquals(1, state.accounts.size)
        assertEquals(MusicPlatform.Kugou, state.accounts[0].platform)
        assertEquals("酷狗用户", state.accounts[0].nickname)
        // 缺省 s 字段默认参与搜索
        assertTrue(state.accounts[0].participateInSearch)
    }

    @Test
    fun brokenJsonDoesNotThrowOrOverwriteAccounts() {
        val state = MusicState()
        state.accounts = listOf(PlatformAccount(platform = MusicPlatform.Netease, loggedIn = true))

        AccountStore(read = { "{broken" }, write = {}).restore(state)
        assertEquals(1, state.accounts.size)

        AccountStore(read = { "[]" }, write = {}).restore(state)
        assertEquals(1, state.accounts.size)
    }

    @Test
    fun saveSwallowsStorageFailure() {
        val state = MusicState()
        state.accounts = listOf(PlatformAccount(platform = MusicPlatform.Netease, loggedIn = true))

        AccountStore(read = { "" }, write = { throw IllegalStateException("disk") }).save(state)

        assertEquals(1, state.accounts.size)
    }
}