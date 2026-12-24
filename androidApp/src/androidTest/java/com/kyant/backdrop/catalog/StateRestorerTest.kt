package com.kyant.backdrop.catalog

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.AvatarSource
import com.kyant.backdrop.catalog.appstore.music.DetailTopStyle
import com.kyant.backdrop.catalog.appstore.music.MusicState
import com.kyant.backdrop.catalog.appstore.music.PlayMode
import com.kyant.backdrop.catalog.appstore.music.PosterBg
import com.kyant.backdrop.catalog.appstore.music.PosterRatio
import com.kyant.backdrop.catalog.appstore.music.TodayCardsPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 启动配置恢复：枚举解析失败回落默认、海报配置越界归一化、以及 AppConfig → MusicState 的整段映射。
 * 只读 AppConfig，不写任何偏好，避免污染真机上的实际设置。
 */
@RunWith(AndroidJUnit4::class)
class StateRestorerTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun playModeParsesValidAndFallsBackOnUnknown() {
        assertEquals(PlayMode.Sequential, StateRestorer.playMode("Sequential"))
        assertEquals(PlayMode.LoopAll, StateRestorer.playMode("LoopAll"))
        assertEquals(PlayMode.RepeatOne, StateRestorer.playMode("RepeatOne"))
        assertEquals(PlayMode.Shuffle, StateRestorer.playMode("Shuffle"))
        assertEquals(PlayMode.LoopAll, StateRestorer.playMode("shuffle"))
        assertEquals(PlayMode.LoopAll, StateRestorer.playMode(""))
        assertEquals(PlayMode.LoopAll, StateRestorer.playMode("Nope"))
    }

    @Test
    fun detailTopStyleParsesValidAndFallsBackToSolid() {
        DetailTopStyle.entries.forEach { style ->
            assertEquals(style, StateRestorer.detailTopStyle(style.name))
        }
        assertEquals(DetailTopStyle.Solid, StateRestorer.detailTopStyle(""))
        assertEquals(DetailTopStyle.Solid, StateRestorer.detailTopStyle("glass"))
    }

    @Test
    fun posterConfigMapsValidValues() {
        val p = StateRestorer.posterConfig(
            bg = PosterBg.Gradient.ordinal,
            blur = 1,
            ratio = PosterRatio.Portrait3x4.ordinal,
            lines = 2,
            fontScale = 1.15f,
            trans = false,
            info = true,
            avatar = false,
            album = true,
            watermark = "wm"
        )
        assertEquals(PosterBg.Gradient, p.bg)
        assertEquals(1, p.blurLevel)
        assertEquals(PosterRatio.Portrait3x4, p.ratio)
        assertEquals(2, p.lyricLines)
        assertEquals(1.15f, p.fontScale, 0f)
        assertFalse(p.showTranslation)
        assertTrue(p.showInfoCard)
        assertFalse(p.showAvatar)
        assertTrue(p.showAlbum)
        assertEquals("wm", p.watermark)
    }

    @Test
    fun posterConfigNormalizesOutOfRangeValues() {
        val low = StateRestorer.posterConfig(
            bg = -1, blur = 0, ratio = -3, lines = 0,
            fontScale = 1f, trans = true, info = true, avatar = true, album = true, watermark = ""
        )
        assertEquals(PosterBg.Blur, low.bg)
        assertEquals(1, low.blurLevel)
        assertEquals(PosterRatio.Story9x16, low.ratio)
        assertEquals(1, low.lyricLines)

        val high = StateRestorer.posterConfig(
            bg = 99, blur = 42, ratio = 99, lines = 8,
            fontScale = 1f, trans = true, info = true, avatar = true, album = true, watermark = ""
        )
        assertEquals(PosterBg.Blur, high.bg)
        assertEquals(3, high.blurLevel)
        assertEquals(PosterRatio.Story9x16, high.ratio)
        assertEquals(4, high.lyricLines)
    }

    @Test
    fun restorePreferencesMirrorsAppConfigIntoState() {
        val config = AppConfig(context)
        val state = MusicState()
        var batteryCalls = 0
        val restorer = StateRestorer(config, state) {
            batteryCalls++
            true
        }

        restorer.restorePreferences()

        assertEquals(1, batteryCalls)
        assertTrue(state.backgroundAllowed)
        assertEquals(config.qqLyricEnabled, state.qqLyricEnabled)
        assertEquals(AvatarSource.decode(config.avatarSource), state.avatarSource)
        assertEquals(TodayCardsPolicy.normalize(config.todayKinds), state.todayKinds)
        assertEquals(config.capsuleOnLeft, state.capsuleOnLeft)
        assertEquals(config.capsuleCorner, state.capsuleCorner, 0f)
        assertEquals(StateRestorer.detailTopStyle(config.detailTopStyle), state.detailTopStyle)
        assertEquals(config.audioCacheLimitMb, state.audioCacheLimitMb)
        assertEquals(config.weekGoalMinutes, state.weekGoalMinutes)
        assertEquals(config.wifiQuality, state.wifiQuality)
        assertEquals(config.mobileQuality, state.mobileQuality)
        assertEquals(config.wordByWord, state.wordByWord)
        assertEquals(config.showTranslation, state.showTranslation)
        assertEquals(config.lyricGlow, state.lyricGlow, 0f)
        assertEquals(config.amllFontSize, state.amllFontSize, 0f)
        assertEquals(config.amllFontWeight, state.amllFontWeight, 0f)
        assertEquals(config.amllFontFamily, state.amllFontFamily)
        assertEquals(config.amllMaskProfanity, state.amllMaskProfanity)
        assertEquals(config.amllTtmlEnabled, state.amllTtmlEnabled)
        assertEquals(config.amllTtmlSource, state.amllTtmlSource)
        assertEquals(config.amllFontFile, state.amllFontFile)
        assertEquals(config.amllResumeDelay, state.amllResumeDelay, 0f)
        assertEquals(config.amllStaticBg, state.amllStaticBg)
        assertEquals(config.reduceMotion, state.reduceMotion)
        assertEquals(
            StateRestorer.posterConfig(
                bg = config.posterBg,
                blur = config.posterBlur,
                ratio = config.posterRatio,
                lines = config.posterLines,
                fontScale = config.posterFont,
                trans = config.posterTrans,
                info = config.posterInfo,
                avatar = config.posterAvatar,
                album = config.posterAlbum,
                watermark = config.posterWatermark
            ),
            state.posterConfig
        )
        assertEquals(config.kugouKrcEnabled, state.kugouKrcEnabled)
        assertEquals(config.lyricSynthWords, state.lyricSynthWords)
        assertEquals(config.lyricKeepSung, state.lyricKeepSung)
        assertEquals(config.keepAmllWarm, state.keepAmllWarm)
        assertEquals(config.prefetchNext, state.prefetchNext)
        assertEquals(config.waitForCache, state.waitForCache)
        assertEquals(config.lyricSpring, state.lyricSpring, 0f)
        assertEquals(config.lyricFlow, state.lyricFlow)
        assertEquals(config.lyricFont, state.lyricFont, 0f)
        assertEquals(config.translationFont, state.translationFont, 0f)
        assertEquals(config.hazeHeightDp, state.hazeHeightDp, 0f)
        assertEquals(config.hazeOpaqueDp, state.hazeOpaqueDp, 0f)
        assertEquals(config.hazeBlurDp, state.hazeBlurDp, 0f)
        assertEquals(config.hazeScrim, state.hazeScrim, 0f)
        assertEquals(config.uiScale, state.uiScale, 0f)
        assertEquals(config.detailHideTabs, state.detailHideTabs)
        assertEquals(config.fluidBlurDp, state.fluidBlurDp, 0f)
        assertEquals(config.fluidWarp, state.fluidWarp, 0f)
        assertEquals(config.fluidSpeed, state.fluidSpeed, 0f)
        assertEquals(config.fluidDark, state.fluidDark, 0f)
    }

    @Test
    fun restorePreferencesUsesInjectedBatteryDecision() {
        val config = AppConfig(context)
        val state = MusicState().apply { backgroundAllowed = true }

        StateRestorer(config, state) { false }.restorePreferences()

        assertFalse(state.backgroundAllowed)
    }
}