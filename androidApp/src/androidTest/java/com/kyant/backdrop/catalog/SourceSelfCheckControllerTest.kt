package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.SelfCheckItem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 音源自检 / 修复：自检只跑运行时检查；修复严格按「清 URL 缓存 → 停 Node → 重写脚本 → 重启 Node → 再检查」
 * 的顺序执行并返回最后一次检查结果。
 */
@RunWith(AndroidJUnit4::class)
class SourceSelfCheckControllerTest {

    private class Harness {
        val log = CopyOnWriteArrayList<String>()
        val result = listOf(
            SelfCheckItem(label = "运行环境", ok = true, detail = "ok")
        )
        var checkCalls = 0

        fun controller() = SourceSelfCheckController(
            clearUrlCache = { log += "clearUrlCache" },
            stopNode = { log += "stopNode" },
            rewriteSources = { log += "rewriteSources" },
            restartNode = { log += "restartNode" },
            check = {
                log += "check"
                checkCalls++
                result
            }
        )
    }

    @Test
    fun selfCheckOnlyRunsRuntimeCheck() = runBlocking {
        val h = Harness()
        val items = h.controller().selfCheck()

        assertEquals(listOf("check"), h.log.toList())
        assertEquals(h.result, items)
        assertEquals(1, h.checkCalls)
    }

    @Test
    fun selfRepairRunsStepsInOrderThenChecks() = runBlocking {
        val h = Harness()
        val items = h.controller().selfRepair()

        assertEquals(
            listOf("clearUrlCache", "stopNode", "rewriteSources", "restartNode", "check"),
            h.log.toList()
        )
        assertEquals(h.result, items)
    }

    @Test
    fun selfRepairInvokesCheckExactlyOnce() = runBlocking {
        val h = Harness()
        h.controller().selfRepair()

        assertEquals(1, h.checkCalls)
        assertEquals("check", h.log.last())
    }
}