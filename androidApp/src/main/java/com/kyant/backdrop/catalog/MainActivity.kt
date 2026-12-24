package com.kyant.backdrop.catalog

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Log
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat
import com.kyant.backdrop.catalog.appstore.music.DensityDefaults
import com.kyant.backdrop.catalog.appstore.music.MusicApp
import com.kyant.backdrop.catalog.appstore.music.MusicServices

class MainActivity :
    ComponentActivity(),
    AppHost {
    companion object {
        /** 当前 Activity 实例：主界面按返回时用来把 App 送到后台。 */
        @Volatile
        var instance: MainActivity? = null
    }

    private var bridge: MusicBridgeImpl? = null
    private lateinit var picker: ActivityResultLauncher<String>
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    private var mediaPermissionResult: ((Boolean) -> Unit)? = null
    private val mediaPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val callback = mediaPermissionResult
            mediaPermissionResult = null
            callback?.invoke(granted)
        }

    override fun requestMediaPermission(
        permission: String,
        onResult: (Boolean) -> Unit,
    ) {
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
            onResult(true)
        } else if (mediaPermissionResult == null) {
            mediaPermissionResult = onResult
            mediaPermission.launch(permission)
        } else {
            onResult(false)
        }
    }

    override fun launchScriptPicker() {
        if (::picker.isInitialized) runCatching { picker.launch("*/*") }
    }

    override fun sendAppToBack() {
        moveTaskToBack(true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        instance = this
        AppHost.register(this)
        installPlatformBridge(this) // keeps the legacy share Intent bridge alive
        MusicServices.installWindowSnapshot { onDone -> captureWindowSnapshot(onDone) }

        picker =
            registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                if (uri == null) return@registerForActivityResult
                val name = queryDisplayName(uri) ?: "imported.js"
                val content =
                    runCatching {
                        contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    }.getOrNull()
                if (content.isNullOrBlank()) {
                    MusicServices.bridge.showToast("文件读取失败")
                } else {
                    val info = MusicServices.bridge.importScript(name, content)
                    MusicServices.bridge.showToast(
                        when {
                            info == null -> "脚本格式无法识别"
                            info.enabled -> "已导入 ${info.name}"
                            else -> "已导入 ${info.name}，请在脚本列表中手动启用"
                        },
                    )
                }
            }

        // The runtime (player + bridge + cache) is application-scoped so playback
        // survives Activity destruction; PlaybackService owns its lifecycle.
        val created = MusicRuntime.ensure(applicationContext)
        bridge = created
        startFrameMonitor()
        // 冷启动预热缓存索引，避免第一次点缓存歌曲时卡在磁盘扫描上。
        Thread { runCatching { MusicRuntime.playerOrNull()?.warmCache() } }.start()
        startService(Intent(this, PlaybackService::class.java))
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            // Record the device density once, then apply the user's UI / font scale.
            // Lyric surfaces opt out by restoring this stored density.
            val baseDensity = LocalDensity.current
            val musicState = MusicServices.state
            DensityDefaults.original = baseDensity
            CompositionLocalProvider(
                LocalDensity provides
                    Density(
                        density = baseDensity.density * musicState.uiScale,
                        fontScale = baseDensity.fontScale,
                    ),
            ) {
                MusicApp()
            }
        }
        if (savedInstanceState == null) recordStartupMetrics()
    }

    /** Logs cold-start TTID/TTFD after the first actual draw and reports fully drawn to the system. */
    private fun recordStartupMetrics() {
        val decor = window.decorView
        val observer = decor.viewTreeObserver
        observer.addOnDrawListener(
            object : ViewTreeObserver.OnDrawListener {
                override fun onDraw() {
                    if (observer.isAlive) observer.removeOnDrawListener(this)
                    decor.post {
                        val startUptime = if (Build.VERSION.SDK_INT >= 24) Process.getStartUptimeMillis() else 0L
                        val ttid = if (startUptime > 0L) SystemClock.uptimeMillis() - startUptime else -1L
                        reportFullyDrawn()
                        val ttfd = if (startUptime > 0L) SystemClock.uptimeMillis() - startUptime else -1L
                        Log.i("StartupMetrics", "TTID=${ttid}ms TTFD=${ttfd}ms")
                    }
                }
            },
        )
    }

    override fun onResume() {
        super.onResume()
        bridge?.refreshBackgroundPermission()
    }

    /**
     * 抓一张窗口内容快照（低分辨率），供播放器形变期间冻结玻璃背景。
     * PixelCopy 是异步的，回调在主线程。
     */
    private fun captureWindowSnapshot(onDone: (androidx.compose.ui.graphics.ImageBitmap?) -> Unit) {
        val window = instance?.window
        val decor = window?.decorView
        if (window == null || decor == null || decor.width <= 0 || decor.height <= 0 || Build.VERSION.SDK_INT < 26) {
            onDone(null)
            return
        }
        val w = decor.width
        val h = decor.height
        val full = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        runCatching {
            android.view.PixelCopy.request(window, full, { result ->
                if (result == android.view.PixelCopy.SUCCESS) {
                    val small =
                        android.graphics.Bitmap.createScaledBitmap(
                            full,
                            (w / 10).coerceAtLeast(1),
                            (h / 10).coerceAtLeast(1),
                            true,
                        )
                    full.recycle()
                    onDone(small.asImageBitmap())
                } else {
                    full.recycle()
                    onDone(null)
                }
            }, android.os.Handler(android.os.Looper.getMainLooper()))
        }.onFailure {
            full.recycle()
            onDone(null)
        }
    }

    private fun queryDisplayName(uri: Uri): String? =
        runCatching {
            contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        }.getOrNull()

    override fun onDestroy() {
        AppHost.unregister(this)
        if (instance === this) instance = null
        // 取消帧回调：否则它会一直持有本 Activity 的引用并永久自我重投。
        frameCallback?.let {
            android.view.Choreographer
                .getInstance()
                .removeFrameCallback(it)
        }
        frameCallback = null
        bridge = null
        // Playback runtime and PlaybackService are process-scoped; do not release
        // the player or stop the service when the Activity goes away.
        super.onDestroy()
    }

    /**
     * 轻量帧监控：Choreographer 每帧回调，统计掉帧分布。
     * 设备无 root、trace_processor 也不可达，用这个替代 Perfetto 做第一手定位。
     *
     * 只在 debug 构建启用，并且只写 Logcat（`adb logcat -s ASMusicFrame`）：
     * 之前每个掉帧帧都同步 appendText 到 /sdcard，掉帧越多写得越多（抖动自激），
     * 文件还会无限增长；Android 11+ 分区存储下多数场景其实写不进去。
     */
    private var frameCallback: android.view.Choreographer.FrameCallback? = null

    private fun startFrameMonitor() {
        if (!BuildConfig.DEBUG) return
        val choreographer = android.view.Choreographer.getInstance()
        var last = 0L
        var frames = 0
        var jank = 0
        var worst = 0L
        var windowStart = System.currentTimeMillis()
        val cb =
            object : android.view.Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    val now = System.currentTimeMillis()
                    if (last != 0L) {
                        val dt = now - last
                        frames++
                        if (dt > 20) {
                            jank++
                            if (dt > worst) worst = dt
                            Log.d("ASMusicFrame", "jank dt=${dt}ms page=${MusicServices.state.debugPage}")
                        }
                    }
                    last = now
                    if (now - windowStart >= 5000) {
                        Log.d(
                            "ASMusicFrame",
                            "frames=$frames jank=$jank worst=${worst}ms heart=${MusicServices.state.heartMode} " +
                                "page=${MusicServices.state.debugPage}",
                        )
                        frames = 0
                        jank = 0
                        worst = 0L
                        windowStart = now
                    }
                    choreographer.postFrameCallback(this)
                }
            }
        frameCallback = cb
        choreographer.postFrameCallback(cb)
    }
}
