package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 脚本文件同步：只写出启用的脚本、id 中的非法字符清洗为下划线、目录不存在时自动创建、
 * 内容未变不重写（保留原修改时间）、内容变化时覆盖。
 */
@RunWith(AndroidJUnit4::class)
class SourceScriptWriterTest {

    private lateinit var dir: File

    private fun script(
        id: String,
        content: String = "console.log(1)",
        enabled: Boolean = true
    ) = AppConfig.ScriptRecord(
        id = id,
        name = "n-$id",
        version = "1.0",
        description = "",
        enabled = enabled,
        content = content
    )

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        dir = File(context.cacheDir, "source_script_writer_test_${System.nanoTime()}/nested")
    }

    @After
    fun tearDown() {
        dir.parentFile?.deleteRecursively()
    }

    @Test
    fun createsDirectoryAndWritesEnabledScript() {
        assertFalse(dir.exists())
        SourceScriptWriter(dir).rewrite(listOf(script("s1", "abc")))

        val file = File(dir, "s1.js")
        assertTrue(file.exists())
        assertEquals("abc", file.readText())
    }

    @Test
    fun disabledScriptsAreNotWritten() {
        SourceScriptWriter(dir).rewrite(listOf(script("off", enabled = false), script("on")))

        assertFalse(File(dir, "off.js").exists())
        assertTrue(File(dir, "on.js").exists())
    }

    @Test
    fun unsafeIdCharactersAreReplacedWithUnderscore() {
        SourceScriptWriter(dir).rewrite(listOf(script("a b/c@d.e", "x")))

        val expected = File(dir, "a_b_c_d_e.js")
        assertTrue(expected.exists())
        assertEquals("x", expected.readText())
    }

    @Test
    fun unchangedContentIsNotRewritten() {
        val file = File(dir, "same.js").apply {
            parentFile?.mkdirs()
            writeText("unchanged")
            setLastModified(1_000_000L)
        }
        val before = file.lastModified()

        SourceScriptWriter(dir).rewrite(listOf(script("same", "unchanged")))

        assertEquals(before, file.lastModified())
        assertEquals("unchanged", file.readText())
    }

    @Test
    fun changedContentOverwritesExistingFile() {
        val file = File(dir, "s.js").apply {
            parentFile?.mkdirs()
            writeText("old")
        }
        SourceScriptWriter(dir).rewrite(listOf(script("s", "new")))

        assertEquals("new", file.readText())
    }

    @Test
    fun emptyScriptListStillCreatesDirectory() {
        SourceScriptWriter(dir).rewrite(emptyList())

        assertTrue(dir.isDirectory)
        assertEquals(0, dir.listFiles()?.size ?: 0)
    }
}