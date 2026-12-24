package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.MusicBridge
import com.kyant.backdrop.catalog.appstore.music.MusicPlatform
import com.kyant.backdrop.catalog.appstore.music.MusicState
import com.kyant.backdrop.catalog.appstore.music.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith

/**
 * `songCache` / `platformIndex` 的写入语义。
 *
 * 重点是 `rememberSong` 必须自己把歌曲写进缓存：Android 侧曾经覆盖它却没调用 super，
 * 结果详情页按 id 反查全部落空。这里从桥接层入口验证，防止同类“覆盖丢了 super”回归。
 */
@RunWith(AndroidJUnit4::class)
class SongCacheTest {
    private fun song(
        id: Long,
        name: String = "曲目 $id",
        platform: MusicPlatform = MusicPlatform.Netease,
        variants: List<Song> = emptyList()
    ) = Song(
        id = id,
        name = name,
        artist = "测试歌手",
        platform = platform,
        sourceId = if (platform == MusicPlatform.Netease) "" else "src-$id",
        variants = variants
    )

    @Test
    fun rememberSongCachesSongAndVariants() {
        val bridge = object : MusicBridge {}
        val neteaseVariant = song(990_002L, "同一首（网易云）")
        val qq = song(990_001L, "同一首（QQ）", MusicPlatform.QQMusic, listOf(neteaseVariant))

        bridge.rememberSong(qq)

        assertSame(qq, bridge.state.songOf(990_001L))
        assertSame(neteaseVariant, bridge.state.songOf(990_002L))
        assertEquals(MusicPlatform.QQMusic, bridge.platformOf(990_001L))
        assertEquals("src-990001", bridge.state.platformIndex[990_001L]?.sourceId)
    }

    @Test
    fun rememberSongKeepsExistingEntryStable() {
        val bridge = object : MusicBridge {}
        val first = song(990_011L)
        val renamed = first.copy(name = "改过名")
        bridge.rememberSong(first)
        bridge.rememberSong(renamed)
        assertEquals("改过名", bridge.state.songOf(990_011L)?.name)
    }

    @Test
    fun songCacheEvictsOldestAtCapacity() {
        val state = MusicState()
        for (id in 1L..300L) state.cacheSong(song(id))
        assertEquals(300, state.songCache.size)
        assertEquals(300L, state.songOf(300L)?.id)

        state.cacheSong(song(301L))
        assertEquals(300, state.songCache.size)
        assertNull(state.songOf(1L))
        assertEquals(301L, state.songOf(301L)?.id)
    }

    @Test
    fun reCachingExistingSongDoesNotEvictOthers() {
        val state = MusicState()
        for (id in 1L..300L) state.cacheSong(song(id))

        state.cacheSong(song(150L, name = "更新后的名字"))

        assertEquals(300, state.songCache.size)
        assertEquals(1L, state.songOf(1L)?.id)
        assertEquals("更新后的名字", state.songOf(150L)?.name)
    }

    @Test
    fun platformIndexEvictsOldestAtLimit() {
        val state = MusicState()
        for (id in 1L..2_000L) state.rememberPlatform(id, MusicPlatform.Kugou, "s$id")
        assertEquals(2_000, state.platformIndex.size)
        state.rememberPlatform(2_001L, MusicPlatform.Kugou, "s2001")

        assertEquals(2_000, state.platformIndex.size)
        assertNull(state.platformIndex[1L])
        assertEquals("s2001", state.platformIndex[2_001L]?.sourceId)
    }
}
