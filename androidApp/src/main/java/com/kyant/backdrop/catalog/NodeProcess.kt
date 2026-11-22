package com.kyant.backdrop.catalog

import android.content.Context
import android.util.Log
import java.io.File

/** Child Node process; owned by NodeService. */
internal object NodeProcess {
    private const val PORT = 32123
    private const val ASSET = "node_source_server.js"
    @Volatile private var process: Process? = null

    /** 当前子进程用的 bundles 根目录；用于发现"升级后还跑着旧包"。 */
    @Volatile var currentRoot: String? = null
        private set

    fun start(context: Context, root: File?) {
        synchronized(this) {
            if (process?.isAlive == true) return
            runCatching {
                val nativeDir = File(context.applicationInfo.nativeLibraryDir)
                val executable = File(nativeDir, "libnode_exec.so").apply { setExecutable(true) }
                if (!executable.exists()) return
                val script = File(context.filesDir, ASSET)
                val asset = context.assets.open(ASSET).use { it.readBytes() }
                if (!script.exists() || !script.readBytes().contentEquals(asset)) {
                    script.writeBytes(asset)
                }
                val sources = File(context.filesDir, "node_sources").apply { mkdirs() }
                // QQ / 酷狗 的上游实现（MIT）由 MusicApiBundle 解压后作为第 4 个参数传入；
                // 解压失败或缺失时为 null，Node 侧会把两个平台标成 missing，播放不受影响。
                val musicApiRoot = root
                val builder = ProcessBuilder(
                    executable.absolutePath,
                    script.absolutePath,
                    PORT.toString(),
                    sources.absolutePath,
                    musicApiRoot?.absolutePath ?: ""
                )
                    .directory(context.filesDir)
                    .redirectErrorStream(true)
                builder.environment()["LD_LIBRARY_PATH"] = nativeDir.absolutePath
                val child = builder.start()
                currentRoot = root?.absolutePath
                runCatching { File(context.filesDir, "music-api/last_node_root.txt").writeText(root?.absolutePath ?: "null") }
                process = child
                Thread({
                    runCatching {
                        child.inputStream.bufferedReader().forEachLine { Log.i("NODEJS-MOBILE", it) }
                        child.waitFor()
                    }
                }, "node-log").apply { isDaemon = true }.start()
            }.onFailure { Log.e("NODEJS-MOBILE", "launch failed", it) }
        }
    }

    fun isRunning(): Boolean = process?.isAlive == true

    fun stop() {
        runCatching { process?.destroy() }
        process = null
        currentRoot = null
    }
}
