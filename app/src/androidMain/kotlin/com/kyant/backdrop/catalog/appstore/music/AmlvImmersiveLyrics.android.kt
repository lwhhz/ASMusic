package com.kyant.backdrop.catalog.appstore.music

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File

/**
 * Immersive lyric view powered by AMLL (Apple Music-like Lyrics), running inside a
 * local WebView: `assets/amll/` holds an esbuild bundle of @applemusic-like-lyrics/core
 * (AGPL-3.0) plus its Pixi renderer, and the TTML lyric comes from the CC0 amll-ttml-db.
 *
 * The page is served from `https://appassets.androidplatform.net/assets/amll/` via
 * [WebViewAssetLoader] so file/content access stays disabled. Only the local asset
 * directory, the imported font and cached cover have handlers; everything else is
 * rejected in `shouldInterceptRequest` and CSP keeps scripts same-origin.
 *
 * The app's player stays the source of truth: every position tick is pushed into the
 * page, and the page never advances time on its own.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
actual fun AmlvImmersiveLyrics(
    songId: Long,
    coverUrl: String?,
    lines: List<LyricLine>,
    positionMs: Long,
    playing: Boolean,
    style: LyricTextStyle,
    onSeek: (Long) -> Unit,
    visible: Boolean,
    modifier: Modifier
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val seekCallback = rememberUpdatedState(onSeek)
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    var pageReady by remember { mutableStateOf(false) }
    var ttml by remember(songId) { mutableStateOf<String?>(null) }
    var cover by remember(songId, coverUrl) { mutableStateOf<String?>(null) }
    var lrclib by remember(songId) { mutableStateOf<String?>(null) }
    val webView = remember { mutableStateOf<WebView?>(null) }

    // TTML (CC0) + cover image are fetched off the main thread; both are disk-cached.
    val music = MusicServices.state
    // 「减少动态效果」开启时，即使用户没单独开「静态背景」，也强制走静态封面背景。
    val staticBg = MotionPolicy.useStaticAmllBackground(music.amllStaticBg, music.motionReduced)
    LaunchedEffect(songId, coverUrl, music.amllTtmlEnabled, music.amllTtmlSource) {
        val covered = withContext(Dispatchers.IO) {
            val song = music.currentSong
            val mine = song?.takeIf { it.id == songId }
            val text = AmllSongData.ttml(
                context,
                songId,
                mine?.name.orEmpty(),
                mine?.artist.orEmpty(),
                music.amllTtmlEnabled,
                music.amllTtmlSource
            )
            // Only when Netease gave us nothing at all: ask LRCLIB for line-level lyrics.
            val fallback = if (lines.isEmpty() && text == null && mine != null) {
                AmllSongData.lrclibLines(
                    context,
                    mine.name,
                    mine.artist,
                    mine.album,
                    mine.durationMs
                )
            } else null
            Triple(text, AmllSongData.coverLocalUrl(context, coverUrl), fallback)
        }
        ttml = covered.first
        cover = covered.second
        lrclib = covered.third
    }

    DisposableEffect(activity, visible) {
        val window = activity?.window
        val controller = window?.let {
            WindowCompat.getInsetsController(it, it.decorView)
        }
        if (visible) {
            controller?.hide(WindowInsetsCompat.Type.systemBars())
            controller?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    fun handleNavigation(ctx: Context, uri: Uri?): Boolean {
        val url = uri?.toString()
        val seekMs = AmllWebPolicy.parseSeekUrl(url)
        if (seekMs != null) {
            mainHandler.post { seekCallback.value(seekMs) }
            return true
        }
        if (AmllWebPolicy.isAllowedPageUrl(url)) return false
        if (AmllWebPolicy.isExternalBrowserUrl(url)) {
            runCatching {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, uri))
            }
        }
        return true
    }

    Box(modifier) {
        AndroidView(
            factory = { ctx ->
                val appContext = ctx.applicationContext
                val assetLoader = WebViewAssetLoader.Builder()
                    .setDomain(AmllWebPolicy.HOST)
                    .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(appContext))
                    .addPathHandler(
                        "/user/font/",
                        ImportedFontPathHandler(appContext) { MusicServices.state.amllFontFile }
                    )
                    .addPathHandler("/user/cover/", CoverPathHandler(appContext))
                    .build()
                WebView(ctx).apply {
                    setBackgroundColor(AndroidColor.BLACK)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    @Suppress("DEPRECATION")
                    settings.allowFileAccessFromFileURLs = false
                    @Suppress("DEPRECATION")
                    settings.allowUniversalAccessFromFileURLs = false
                    settings.javaScriptCanOpenWindowsAutomatically = false
                    settings.setSupportMultipleWindows(false)
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.setSupportZoom(false)
                    isVerticalScrollBarEnabled = false
                    isHorizontalScrollBarEnabled = false
                    if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                        WebViewCompat.addWebMessageListener(
                            this,
                            "AmllHost",
                            setOf(AmllWebPolicy.ORIGIN),
                            object : WebViewCompat.WebMessageListener {
                                override fun onPostMessage(
                                    view: WebView,
                                    message: WebMessageCompat,
                                    sourceOrigin: Uri,
                                    isMainFrame: Boolean,
                                    replyProxy: JavaScriptReplyProxy
                                ) {
                                    if (!isMainFrame) return
                                    if (!AmllWebPolicy.isAllowedMessageOrigin(sourceOrigin.toString())) return
                                    val target = AmllWebPolicy.parseSeekMessage(message.data) ?: return
                                    mainHandler.post { seekCallback.value(target) }
                                }
                            }
                        )
                    }
                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                            if (AmllWebPolicy.isAllowedPageUrl(url)) pageReady = false
                        }

                        override fun onPageFinished(view: WebView, url: String?) {
                            if (!AmllWebPolicy.isAllowedPageUrl(url)) return
                            // Toggle so state effects re-push lyrics/style/cover after a reload.
                            pageReady = false
                            view.post { pageReady = true }
                        }

                        override fun shouldInterceptRequest(
                            view: WebView,
                            request: WebResourceRequest
                        ): WebResourceResponse? {
                            val uri = request.url
                            if (uri.scheme != "https" || uri.host != AmllWebPolicy.HOST) {
                                return blockedResponse()
                            }
                            return assetLoader.shouldInterceptRequest(uri) ?: blockedResponse()
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest
                        ): Boolean = handleNavigation(ctx, request.url)

                        @Deprecated("Deprecated in Java")
                        override fun shouldOverrideUrlLoading(view: WebView, url: String?): Boolean =
                            handleNavigation(ctx, url?.let { Uri.parse(it) })
                    }
                    loadUrl(AmllWebPolicy.INDEX_URL)
                }.also { webView.value = it }
            },
            modifier = Modifier.fillMaxSize()
        )
    }

    // Lyric: TTML when the database has an entry, otherwise the Netease lines (which may
    // still carry yrc word timings).
    LaunchedEffect(pageReady, ttml, lines, lrclib) {
        if (!pageReady) return@LaunchedEffect
        val view = webView.value ?: return@LaunchedEffect
        val linesJson = lrclib ?: AmllSongData.linesJson(lines, music.lyricSynthWords)
        view.evaluateJavascript(
            "amllSetLyric(${jsString(ttml ?: "")}, ${jsString(linesJson)})",
            null
        )
    }

    LaunchedEffect(pageReady, style) {
        if (!pageReady) return@LaunchedEffect
        val view = webView.value ?: return@LaunchedEffect
        val fontUrl = if (music.amllFontFile.isNotBlank()) AmllWebPolicy.FONT_URL else ""
        val json = """{"size":${style.fontSize},"weight":${style.fontWeight},"family":${style.fontFamily},"resume":${style.resumeDelaySec},"fontUrl":${jsString(fontUrl)}}"""
        view.evaluateJavascript("amllSetStyle(${jsString(json)})", null)
        view.evaluateJavascript(
            "amllSetMask(${if (style.maskProfanity) "true" else "false"})",
            null
        )
        // Re-layout once the imported face has finished loading.
        view.evaluateJavascript("amllFontsReady()", null)
    }

    LaunchedEffect(pageReady, cover) {
        if (!pageReady) return@LaunchedEffect
        val view = webView.value ?: return@LaunchedEffect
        view.evaluateJavascript("amllSetCover(${jsString(cover ?: "")})", null)
        view.evaluateJavascript(
            "amllSetStaticBg(${if (staticBg) "true" else "false"})",
            null
        )
    }

    LaunchedEffect(pageReady, staticBg) {
        if (!pageReady) return@LaunchedEffect
        val view = webView.value ?: return@LaunchedEffect
        view.evaluateJavascript(
            "amllSetStaticBg(${if (staticBg) "true" else "false"})",
            null
        )
    }

    LaunchedEffect(pageReady, positionMs) {
        if (!pageReady) return@LaunchedEffect
        webView.value?.evaluateJavascript("amllSetTime(${positionMs.coerceAtLeast(0L)})", null)
    }

    LaunchedEffect(pageReady, playing) {
        if (!pageReady) return@LaunchedEffect
        webView.value?.evaluateJavascript("amllSetPlaying(${if (playing) "true" else "false"})", null)
    }

    DisposableEffect(Unit) {
        onDispose {
            webView.value?.let { view ->
                view.stopLoading()
                view.loadUrl("about:blank")
                view.destroy()
            }
            webView.value = null
        }
    }
}

/** JS string literal for `evaluateJavascript`, escaping HTML-significant code units too. */
private fun jsString(value: String): String {
    val sb = StringBuilder(value.length + 2)
    sb.append('"')
    for (ch in value) {
        when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            '<' -> sb.append("\\u003c")
            '>' -> sb.append("\\u003e")
            '&' -> sb.append("\\u0026")
            '\u2028' -> sb.append("\\u2028")
            '\u2029' -> sb.append("\\u2029")
            else ->
                if (ch < ' ') sb.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                else sb.append(ch)
        }
    }
    sb.append('"')
    return sb.toString()
}

private fun blockedResponse(): WebResourceResponse = WebResourceResponse(
    "text/plain",
    "utf-8",
    403,
    "Forbidden",
    emptyMap(),
    ByteArrayInputStream(ByteArray(0))
)

/** Serves only the single already-imported copy inside `filesDir/fonts`. */
private class ImportedFontPathHandler(
    context: Context,
    private val configuredPath: () -> String
) : WebViewAssetLoader.PathHandler {
    private val fontDir = File(context.filesDir, "fonts").canonicalFile

    override fun handle(path: String): WebResourceResponse? {
        if (path != "imported") return null
        val raw = configuredPath()
        if (raw.isBlank()) return null
        val file = runCatching { File(raw).canonicalFile }.getOrNull() ?: return null
        if (file.parentFile != fontDir || !file.isFile) return null
        if (!AmllWebPolicy.isSafeFontFile(file.name)) return null
        val length = file.length()
        if (length <= 0L || length > AmllWebPolicy.MAX_FONT_BYTES) return null
        val mime = if (file.name.endsWith(".otf", ignoreCase = true)) "font/otf" else "font/ttf"
        val stream = runCatching { file.inputStream() }.getOrNull() ?: return null
        return WebResourceResponse(
            mime,
            null,
            200,
            "OK",
            mapOf(
                "Cache-Control" to "no-store",
                "X-Content-Type-Options" to "nosniff"
            ),
            stream
        )
    }
}

/** Serves the disk-cached album cover over the same local https origin. */
private class CoverPathHandler(context: Context) : WebViewAssetLoader.PathHandler {
    private val coverDir = File(context.cacheDir, "amll_cover").canonicalFile

    override fun handle(path: String): WebResourceResponse? {
        if (!AmllWebPolicy.isSafeCoverFile(path)) return null
        val file = runCatching { File(coverDir, path).canonicalFile }.getOrNull() ?: return null
        if (file.parentFile != coverDir || !file.isFile) return null
        val length = file.length()
        if (length <= 0L || length > AmllWebPolicy.MAX_COVER_BYTES) return null
        val stream = runCatching { file.inputStream() }.getOrNull() ?: return null
        return WebResourceResponse(
            sniffImageMime(file),
            null,
            200,
            "OK",
            mapOf(
                "Cache-Control" to "no-store",
                "X-Content-Type-Options" to "nosniff"
            ),
            stream
        )
    }

    private fun sniffImageMime(file: File): String {
        val header = ByteArray(12)
        val read = runCatching {
            file.inputStream().use { input -> input.read(header) }
        }.getOrDefault(0)
        if (read >= 8 && header[0] == 0x89.toByte() && header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() && header[3] == 0x47.toByte()
        ) return "image/png"
        if (read >= 6 && header[0] == 'G'.code.toByte() && header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte()
        ) return "image/gif"
        if (read >= 12 && header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() &&
            header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte()
        ) return "image/webp"
        return "image/jpeg"
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}