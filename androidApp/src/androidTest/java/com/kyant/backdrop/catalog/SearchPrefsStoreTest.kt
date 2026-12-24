package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.MusicState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 搜索历史 / 参与平台 / 头像来源的偏好读写。 */
@RunWith(AndroidJUnit4::class)
class SearchPrefsStoreTest {

    private class Backing(
        var history: List<String> = emptyList(),
        var platforms: String? = null,
        var avatar: String = "default"
    )

    private fun storeOf(backing: Backing) = SearchPrefsStore(
        readHistory = { backing.history },
        writeHistory = { backing.history = it },
        readPlatforms = { backing.platforms },
        writePlatforms = { backing.platforms = it },
        writeAvatarSource = { backing.avatar = it }
    )

    @Test
    fun restoreLoadsHistoryAndPlatforms() {
        val backing = Backing(history = listOf("周杰伦", "陈奕迅"), platforms = "tx,kg")
        val state = MusicState()

        storeOf(backing).restore(state)

        assertEquals(listOf("周杰伦", "陈奕迅"), state.searchHistory)
        assertEquals(setOf("tx", "kg"), state.searchPlatformIds)
        assertTrue(state.searchPlatformsConfigured)
    }

    @Test
    fun restoreLeavesDefaultsWhenNeverConfigured() {
        val state = MusicState()

        storeOf(Backing(history = emptyList(), platforms = null)).restore(state)

        assertTrue(state.searchHistory.isEmpty())
        assertTrue(state.searchPlatformIds.isEmpty())
        assertFalse(state.searchPlatformsConfigured)
    }

    @Test
    fun restoreIgnoresBlankPlatformEntries() {
        val state = MusicState()

        storeOf(Backing(platforms = "tx,, kg ,")).restore(state)

        assertEquals(setOf("tx", "kg"), state.searchPlatformIds)
        assertTrue(state.searchPlatformsConfigured)
    }

    @Test
    fun persistHistoryWritesCurrentList() {
        val backing = Backing()
        val state = MusicState()
        state.searchHistory = listOf("a", "b")

        storeOf(backing).persistHistory(state)

        assertEquals(listOf("a", "b"), backing.history)

        state.searchHistory = emptyList()
        storeOf(backing).persistHistory(state)
        assertTrue(backing.history.isEmpty())
    }

    @Test
    fun persistPlatformsJoinsIds() {
        val backing = Backing()
        val state = MusicState()
        state.searchPlatformIds = setOf("tx", "kg")

        storeOf(backing).persistPlatforms(state)

        assertEquals("tx,kg", backing.platforms)
    }

    @Test
    fun persistAvatarSourceStoresEncodedValue() {
        val backing = Backing()

        storeOf(backing).persistAvatarSource("platform:tx")

        assertEquals("platform:tx", backing.avatar)
    }

    @Test
    fun storageFailuresAreSwallowed() {
        val store = SearchPrefsStore(
            readHistory = { throw IllegalStateException("disk") },
            writeHistory = { throw IllegalStateException("disk") },
            readPlatforms = { throw IllegalStateException("disk") },
            writePlatforms = { throw IllegalStateException("disk") },
            writeAvatarSource = { throw IllegalStateException("disk") }
        )
        val state = MusicState()
        state.searchHistory = listOf("a")

        store.restore(state)
        store.persistHistory(state)
        store.persistPlatforms(state)
        store.persistAvatarSource("default")

        assertTrue(state.searchHistory.isEmpty())
    }
}