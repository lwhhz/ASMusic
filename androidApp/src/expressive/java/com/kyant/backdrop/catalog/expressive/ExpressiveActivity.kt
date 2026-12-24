package com.kyant.backdrop.catalog.expressive

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import com.asmusic.expressive.ui.ExpressiveApp
import com.kyant.backdrop.catalog.AppHost
import com.kyant.backdrop.catalog.MusicRuntime
import com.kyant.backdrop.catalog.PlaybackService
import com.kyant.backdrop.catalog.appstore.music.MusicServices
import com.kyant.backdrop.catalog.installPlatformBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

class ExpressiveActivity :
    ComponentActivity(),
    AppHost {
    private lateinit var picker: ActivityResultLauncher<String>
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var systemMotionReduced by mutableStateOf(false)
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
        AppHost.register(this)
        installPlatformBridge(this)
        picker =
            registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                if (uri == null) return@registerForActivityResult
                val name = queryDisplayName(uri) ?: "imported.js"
                val content =
                    runCatching {
                        contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    }.getOrNull()
                val message =
                    if (content.isNullOrBlank()) {
                        "文件读取失败"
                    } else {
                        val info = MusicServices.bridge.importScript(name, content)
                        when {
                            info == null -> "脚本格式无法识别"
                            info.enabled -> "已导入 ${info.name}"
                            else -> "已导入 ${info.name}，请在脚本列表中手动启用"
                        }
                    }
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            }

        MusicRuntime.ensure(applicationContext)
        Thread { runCatching { MusicRuntime.playerOrNull()?.warmCache() } }.start()
        startService(Intent(this, PlaybackService::class.java))
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        WindowCompat.setDecorFitsSystemWindows(window, false)
        val adapter = LegacyMusicAdapter(MusicServices.bridge, applicationContext, uiScope)
        systemMotionReduced = readSystemReduceMotion()
        setContent {
            ExpressiveApp(
                ports = adapter.ports,
                systemMotionReduced = systemMotionReduced,
                onDarkThemeChange = { dark ->
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !dark
                        isAppearanceLightNavigationBars = !dark
                    }
                },
            )
        }
    }

    override fun onResume() {
        super.onResume()
        systemMotionReduced = readSystemReduceMotion()
    }

    override fun onDestroy() {
        AppHost.unregister(this)
        uiScope.cancel()
        super.onDestroy()
    }

    private fun readSystemReduceMotion(): Boolean =
        runCatching {
            android.provider.Settings.Global.getFloat(
                contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)

    private fun queryDisplayName(uri: android.net.Uri): String? =
        runCatching {
            contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
}
