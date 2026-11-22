package com.kyant.backdrop.catalog.appstore.music

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * 账号页使用的三个音乐平台标识（M9）。
 *
 * 来源与许可：
 *  - 网易云音乐、QQ 音乐：Arcticons（CC BY-SA 4.0），只取路径数据，统一改成 24dp、单色描边；
 *    完整署名见 THIRD-PARTY-NOTICES.md。
 *  - 酷狗音乐：开源图标库均未收录其 logo，这里自绘简化标识，仅用于指示登录平台。
 */
object PlatformLogos {

    /** 网易云音乐（Arcticons neteasecloudmusic）。 */
    val Netease: ImageVector by lazy {
        strokeIcon(
            name = "platform.netease",
            path = "M36.623 8.522c-3.557-7.517-12.102-3.779-9.383 5.284c1.347 4.49 6.057 8.04 5.986 12.727" +
                "c-.062 4.104-4.063 6.993-8.035 6.74c-4.025-.254-6.542-1.96-7.28-6.093c-.596-3.337 2.592-6.871 5.554-8.52" +
                "c6.268-3.488 16.126-.2 16.933 11.756c.652 9.674-11.21 16.153-22.487 11.594" +
                "c-15.54-6.282-11.123-24.716-2.588-27.287",
            strokeWidth = 2.6f
        )
    }

    /** QQ 音乐（Arcticons qq-music：外圈 + 音符）。 */
    val QQMusic: ImageVector by lazy {
        ImageVector.Builder(
            name = "platform.qqmusic",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 48f,
            viewportHeight = 48f
        )
            .addPath(
                pathData = addPathNodes("M2.5,24a21.5,21.5 0,1 0,43,0a21.5,21.5 0,1 0,-43,0Z"),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.6f
            )
            .addPath(
                pathData = addPathNodes(
                    "M33.235 8.5c-3.736 3.173-8.608 4.076-15.715.507l9.44 10.012c4.308 4.307 4.257 8.173 4.5 12.103" +
                        "c.266 4.296-1.537 6.736-4.067 7.805c-3.655 1.544-9.574-.164-11.681-3.526" +
                        "c-1.748-2.787-1.001-7.727 1.621-10.045c4.699-4.153 10.14-3.406 13.84 2.063"
                ),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.6f
            )
            .build()
    }

    /**
     * 酷狗音乐：自绘的简化 K 字形标识，描边风格 + 轻微手绘弯曲，
     * 描边粗细与 Arcticons 的另外两枚保持一致（2.6px @48 视口）。
     */
    val Kugou: ImageVector by lazy {
        strokeIcon(
            name = "platform.kugou",
            path = "M16.4 11.6c-1.2 8-.9 16.6.2 24.8" +
                "M16.9 24.1c4.7-4.3 9.1-8.3 13.9-12.2" +
                "M16.9 23.7c5.2 3.9 10 8 14.7 12.6" +
                "M33.6 9.1c1.7.6 3.1 1.7 4.2 3.2",
            strokeWidth = 2.6f
        )
    }

    private fun strokeIcon(name: String, path: String, strokeWidth: Float): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 48f,
            viewportHeight = 48f
        )
            .addPath(
                pathData = addPathNodes(path),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = strokeWidth,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            .build()
}
