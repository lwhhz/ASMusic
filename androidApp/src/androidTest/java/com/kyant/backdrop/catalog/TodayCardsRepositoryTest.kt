package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.Fixtures
import com.kyant.backdrop.catalog.appstore.music.MusicState
import com.kyant.backdrop.catalog.appstore.music.Playlist
import com.kyant.backdrop.catalog.appstore.music.PlaylistKind
import com.kyant.backdrop.catalog.appstore.music.Song
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

/**
 * 「今天」页卡片拼装：未登录短路、每日推荐与私人 FM 轮换、
 * 红心/精选歌单挑选、随机个人歌单会话内稳定、新歌速递去重。
 */
@RunWith(AndroidJUnit4::class)
class TodayCardsRepositoryTest {

    private fun song(id: Long, name: String = "s$id", cover: String? = "cover$id") =
        Song(id = id, name = name, artist = "artist$id", coverUrl = cover)

    private fun playlist(
        id: Long,
        kind: PlaylistKind = PlaylistKind.Custom,
        name: String = "p$id",
        songCount: Int = 1,
        songs: List<Song> = emptyList()
    ) = Playlist(
        id = id,
        name = name,
        subtitle = "sub",
        songCount = songCount,
        kind = kind,
        songs = songs
    )

    private class Fakes {
        val dailyCalls = AtomicInteger(0)
        val mineCalls = AtomicInteger(0)
        val releaseCalls = AtomicInteger(0)
        var daily: List<Song> = emptyList()
        var mine: List<Playlist> = emptyList()
        var releases: List<Playlist> = emptyList()
    }

    private fun repo(state: MusicState, f: Fakes) = TodayCardsRepository(
        state = state,
        fetchDaily = { f.dailyCalls.incrementAndGet(); f.daily },
        fetchPersonalPlaylists = { f.mineCalls.incrementAndGet(); f.mine },
        fetchNewReleases = { f.releaseCalls.incrementAndGet(); f.releases }
    )

    private fun loggedInState() = MusicState().apply {
        loggedIn = true
        todayKinds = listOf(
            PlaylistKind.Daily,
            PlaylistKind.PrivateFm,
            PlaylistKind.Liked,
            PlaylistKind.Exclusive,
            PlaylistKind.Custom,
            PlaylistKind.NewRelease
        )
    }

    @Test
    fun notLoggedInReturnsEmptyWithoutFetching() = runBlocking {
        val f = Fakes()
        val state = MusicState().apply { loggedIn = false }
        val result = repo(state, f).todayCards()

        assertTrue(result.isEmpty())
        assertEquals(0, f.dailyCalls.get())
        assertEquals(0, f.mineCalls.get())
        assertEquals(0, f.releaseCalls.get())
    }

    @Test
    fun dailyAndPrivateFmCardsRotateDailyList() = runBlocking {
        val f = Fakes().apply {
            daily = listOf(song(1), song(2), song(3))
        }
        val state = MusicState().apply {
            loggedIn = true
            todayKinds = listOf(PlaylistKind.Daily, PlaylistKind.PrivateFm)
        }

        val cards = repo(state, f).todayCards()

        assertEquals(2, cards.size)
        val daily = cards[0]
        assertEquals(PlaylistKind.Daily, daily.kind)
        assertEquals(Fixtures.DAILY_CARD_ID, daily.id)
        assertEquals("每日推荐", daily.name)
        assertEquals(listOf(1L, 2L, 3L), daily.songs.map { it.id })
        assertEquals("cover1", daily.coverUrl)
        assertEquals(3, daily.songCount)
        assertEquals("根据你的口味生成 · 3 首", daily.subtitle)

        val fm = cards[1]
        assertEquals(PlaylistKind.PrivateFm, fm.kind)
        assertEquals(Fixtures.FM_CARD_ID, fm.id)
        assertEquals("私人 FM", fm.name)
        // 轮换：队首移到末尾
        assertEquals(listOf(2L, 3L, 1L), fm.songs.map { it.id })
        assertEquals("cover2", fm.coverUrl)
        assertEquals("私人漫游 · 3 首", fm.subtitle)
    }

    @Test
    fun singleSongDailyKeepsFmOrderAndEmptyDailyOmitsBothCards() = runBlocking {
        val single = Fakes().apply { daily = listOf(song(1)) }
        val state = MusicState().apply {
            loggedIn = true
            todayKinds = listOf(PlaylistKind.Daily, PlaylistKind.PrivateFm)
        }
        val cards = repo(state, single).todayCards()
        assertEquals(2, cards.size)
        assertEquals(listOf(1L), cards[1].songs.map { it.id })

        val empty = Fakes()
        assertTrue(repo(state, empty).todayCards().isEmpty())
    }

    @Test
    fun likedAndExclusivePickExpectedPersonalPlaylists() = runBlocking {
        val custom1 = playlist(11, PlaylistKind.Custom, songCount = 5)
        val liked = playlist(12, PlaylistKind.Liked, songCount = 8)
        val custom2 = playlist(13, PlaylistKind.Custom, songCount = 2)
        val f = Fakes().apply { mine = listOf(custom1, liked, custom2) }
        val state = MusicState().apply {
            loggedIn = true
            todayKinds = listOf(PlaylistKind.Liked, PlaylistKind.Exclusive)
        }

        val cards = repo(state, f).todayCards()

        assertEquals(2, cards.size)
        val likedCard = cards[0]
        assertEquals(PlaylistKind.Liked, likedCard.kind)
        assertEquals(12L, likedCard.id)
        assertEquals("红心歌曲 · 8 首", likedCard.subtitle)

        val exclusiveCard = cards[1]
        assertEquals(PlaylistKind.Exclusive, exclusiveCard.kind)
        assertEquals("精选取第 2 个个人歌单", 13L, exclusiveCard.id)
        assertEquals("共 2 首", exclusiveCard.subtitle)
    }

    @Test
    fun exclusiveFallsBackToFirstCustomThenLiked() = runBlocking {
        val custom1 = playlist(21, PlaylistKind.Custom, songCount = 4)
        val liked = playlist(22, PlaylistKind.Liked, songCount = 6)
        val state = MusicState().apply {
            loggedIn = true
            todayKinds = listOf(PlaylistKind.Exclusive)
        }

        val onlyCustom = repo(state, Fakes().apply { mine = listOf(custom1, liked) }).todayCards()
        assertEquals(21L, onlyCustom.single().id)
        assertEquals("共 4 首", onlyCustom.single().subtitle)

        val onlyLiked = repo(state, Fakes().apply { mine = listOf(liked) }).todayCards()
        assertEquals(22L, onlyLiked.single().id)
        assertEquals("共 6 首", onlyLiked.single().subtitle)

        assertTrue(repo(state, Fakes()).todayCards().isEmpty())
    }

    @Test
    fun randomCustomCardStaysStableWithinSession() = runBlocking {
        val f = Fakes().apply {
            mine = listOf(
                playlist(31, PlaylistKind.Custom, name = "A", songCount = 5),
                playlist(32, PlaylistKind.Custom, name = "B", songCount = 7),
                playlist(33, PlaylistKind.Liked, songCount = 9)
            )
        }
        val state = MusicState().apply {
            loggedIn = true
            todayKinds = listOf(PlaylistKind.Custom)
        }
        val repo = repo(state, f)

        val first = repo.todayCards().single()
        val second = repo.todayCards().single()

        assertEquals("随机个人歌单", first.name)
        assertEquals(PlaylistKind.Custom, first.kind)
        assertEquals(first.id, second.id)
        assertTrue(first.id == 31L || first.id == 32L)
        assertTrue(first.subtitle.startsWith("随机自「"))
        assertTrue(first.subtitle.endsWith(" 首"))
    }

    @Test
    fun randomCustomCardFallsBackToLikedWhenNoCustomPlaylists() = runBlocking {
        val liked = playlist(41, PlaylistKind.Liked, name = "我喜欢", songCount = 3)
        val f = Fakes().apply { mine = listOf(liked) }
        val state = MusicState().apply {
            loggedIn = true
            todayKinds = listOf(PlaylistKind.Custom)
        }

        val card = repo(state, f).todayCards().single()
        assertEquals(41L, card.id)
        assertEquals("随机个人歌单", card.name)
        assertEquals("随机自「我喜欢」 · 3 首", card.subtitle)
    }

    @Test
    fun newReleaseCardDeduplicatesSongsAcrossAlbums() = runBlocking {
        val f = Fakes().apply {
            releases = listOf(
                playlist(51, PlaylistKind.NewRelease, songs = listOf(song(10, cover = "c10"), song(11))),
                playlist(52, PlaylistKind.NewRelease, songs = listOf(song(10), song(12)))
            )
        }
        val state = MusicState().apply {
            loggedIn = true
            todayKinds = listOf(PlaylistKind.NewRelease)
        }

        val card = repo(state, f).todayCards().single()

        assertEquals(Fixtures.NEW_CARD_ID, card.id)
        assertEquals("新歌速递", card.name)
        assertEquals(listOf(10L, 11L, 12L), card.songs.map { it.id })
        assertEquals("c10", card.coverUrl)
        assertEquals("本周新上架 · 3 首", card.subtitle)

        // 没有新歌时该卡片不出现
        val none = repo(state, Fakes()).todayCards()
        assertTrue(none.isEmpty())
        assertNull(none.firstOrNull())
    }

    @Test
    fun cardsFollowConfiguredOrder() = runBlocking {
        val f = Fakes().apply {
            daily = listOf(song(1))
            mine = listOf(playlist(61, PlaylistKind.Liked, songCount = 2))
            releases = listOf(playlist(62, PlaylistKind.NewRelease, songs = listOf(song(2))))
        }
        val state = MusicState().apply {
            loggedIn = true
            todayKinds = listOf(PlaylistKind.NewRelease, PlaylistKind.Daily, PlaylistKind.Liked)
        }

        val cards = repo(state, f).todayCards()
        assertEquals(
            listOf(PlaylistKind.NewRelease, PlaylistKind.Daily, PlaylistKind.Liked),
            cards.map { it.kind }
        )
    }
}