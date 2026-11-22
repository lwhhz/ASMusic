package com.kyant.backdrop.catalog.appstore

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * iOS 26 design tokens (dark appearance), transcribed from
 * `第三方/ios26-design-system-main` (MIT) — Flutter token package + metadata specs.
 *
 * 规则文档：docs/UI设计规范-iOS26.md（新增 UI 前必须先读）。
 *
 * 颜色：system colors 12 个 + labels 4 级 + backgrounds 3 级 + fills 4 级 + separator；
 * 字体：SF Pro 11 档（largeTitle 34 / title1 28 / title2 22 / title3 20 / headline 17 /
 *      body 17 / callout 16 / subheadline 15 / footnote 13 / caption1 12 / caption2 11）；
 * 间距：4pt 基准的 8pt 网格；圆角：8 / 10 / 14 / 20 / 28；
 * 材质：Liquid Glass blur sigma 20（组件）/ 25–50（背景），阴影 40–80。
 */
object AS {
    // ---- Surfaces（dark grouped）----
    val Bg = Color(0xFF000000)
    val Card = Color(0xFF1C1C1E)          // backgroundSecondary
    val CardElevated = Color(0xFF2C2C2E)  // backgroundTertiary
    val BgGrouped = Color(0xFF000000)     // backgroundGroupedPrimary

    // ---- Labels（dark，4 级）----
    val Text = Color(0xFFFFFFFF)
    val Text2 = Color(0x99EBEBF5)
    val Text3 = Color(0x4DEBEBF5)
    val Text4 = Color(0x2EEBEBF5)

    // ---- System colors（iOS 26）----
    val Blue = Color(0xFF0088FF)
    val Green = Color(0xFF34C759)
    val Red = Color(0xFFFF383C)
    val Orange = Color(0xFFFF8D28)
    val Yellow = Color(0xFFFFCC00)
    val Mint = Color(0xFF00C8B3)
    val Teal = Color(0xFF00C3D0)
    val Cyan = Color(0xFF00C0E8)
    val Indigo = Color(0xFF6155F5)
    val Purple = Color(0xFFCB30E0)
    val Pink = Color(0xFFFF2D55)

    // ---- Fills（dark，4 级）与分隔线 ----
    val Fill = Color(0x5C787880)
    val Fill2 = Color(0x52787880)
    val Fill3 = Color(0x3D767680)
    val Fill4 = Color(0x2E747480)
    val Separator = Color(0x8C545458)

    // ---- Spacing（8pt 网格）----
    val Space1 = 4.dp
    val Space2 = 8.dp
    val Space3 = 12.dp
    val Space4 = 16.dp
    val Space5 = 20.dp
    val Space6 = 24.dp
    val Space8 = 32.dp
    val PagePad = 16.dp          // 页面左右边距
    val CardPad = 16.dp          // 卡片内边距
    val CardRadius = 14.dp       // inset grouped 列表卡片
    val SheetRadius = 14.dp      // 底部 sheet 顶部圆角
    val ControlRadius = 10.dp    // 按钮 / 输入框 / segmented
    val TouchTarget = 48.dp
    val SingleLineRow = 48.dp
    val TwoLineRow = 60.dp
    val ArtworkRow = 72.dp
    val ToolbarHeight = 56.dp
    const val SheetScrimAlpha = .62f
    const val SheetDamping = .92f
    const val SheetStiffness = 380f
    val SectionGap = 24.dp
    val RowGap = 16.dp

    // ---- Liquid Glass 材质参数（供 haze/glass 组件使用）----
    val GlassBlurSigma = 20f     // 组件级模糊（≈40px CSS blur）
    val GlassBackgroundSigma = 25f
    val GlassShadowBlur = 40.dp

    // ---- 字体：SF Pro 11 档（含行高与字距）----
    fun largeTitle() = TextStyle(
        color = Text, fontSize = 34.sp, lineHeight = 41.sp,
        fontWeight = FontWeight.Bold, letterSpacing = 0.40.sp
    )

    fun title1() = TextStyle(
        color = Text, fontSize = 28.sp, lineHeight = 34.sp,
        fontWeight = FontWeight.Bold, letterSpacing = 0.38.sp
    )

    fun sectionTitle() = TextStyle(
        color = Text, fontSize = 22.sp, lineHeight = 28.sp,
        fontWeight = FontWeight.Bold, letterSpacing = (-0.26).sp
    )

    fun cardTitle() = TextStyle(
        color = Text, fontSize = 20.sp, lineHeight = 25.sp,
        fontWeight = FontWeight.SemiBold, letterSpacing = (-0.45).sp
    )

    fun rowTitle() = TextStyle(
        color = Text, fontSize = 17.sp, lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold, letterSpacing = (-0.43).sp
    )

    fun body() = TextStyle(
        color = Text, fontSize = 17.sp, lineHeight = 22.sp, letterSpacing = (-0.43).sp
    )

    /** 16pt：表单/次级正文（callout）。 */
    fun callout() = TextStyle(color = Text, fontSize = 16.sp, lineHeight = 21.sp)

    fun subtitle() = TextStyle(color = Text2, fontSize = 15.sp, lineHeight = 20.sp)

    fun caption() = TextStyle(color = Text2, fontSize = 13.sp, lineHeight = 18.sp)

    /** 12pt：最次级说明（caption1）。 */
    fun caption1() = TextStyle(color = Text2, fontSize = 12.sp, lineHeight = 16.sp)

    /** 11pt：时间戳/角标（caption2）。 */
    fun caption2() = TextStyle(color = Text3, fontSize = 11.sp, lineHeight = 13.sp)

    fun eyebrow() = TextStyle(
        color = Blue, fontSize = 13.sp, lineHeight = 18.sp,
        fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp
    )

    fun button() = TextStyle(
        color = Blue, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold
    )

    fun tabLabel(active: Boolean) = TextStyle(
        color = if (active) Blue else Text2,
        fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Medium
    )
}

/** 原项目自绘的渐变（保留下载/浏览卡片的视觉底）。 */
object ASGradients {
    val ArcadeLight = listOf(Color(0xFFEEF5FC), Color(0xFFDCEAF7))
    val TikTokMist = listOf(
        Color(0xFF3C2A63), Color(0xFF127A76), Color(0xFFB9703B), Color(0xFF1B3B6F)
    )
    val BrowseOrange = listOf(Color(0xFFFFB54F), Color(0xFFF5822A))
    val BrowseBlue = listOf(Color(0xFF7AA8FF), Color(0xFF4C72E8))
}
