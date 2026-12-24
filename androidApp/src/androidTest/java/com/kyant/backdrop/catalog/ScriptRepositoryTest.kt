package com.kyant.backdrop.catalog

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kyant.backdrop.catalog.appstore.music.MusicState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 音源脚本仓库：导入、同源覆盖、启用/删除、示例脚本与远端导入的前置校验。
 *
 * 覆盖两条容易回归的约定：用户导入的脚本默认禁用；任何记录变更都必须通知桥接层
 * 清掉解析缓存（否则会继续播放旧脚本解析的地址）。
 */
@RunWith(AndroidJUnit4::class)
class ScriptRepositoryTest {

    private fun script(name: String, version: String = "1.0.0") = """
        /**
         * @name $name
         * @version $version
         * @description 测试音源
         */
        lx.on("request", () => {})
    """.trimIndent()

    private class Backing(records: List<AppConfig.ScriptRecord> = emptyList()) {
        var records: List<AppConfig.ScriptRecord> = records
    }

    private fun repoOf(backing: Backing, changed: () -> Unit = {}): ScriptRepository =
        ScriptRepository(read = { backing.records }, write = { backing.records = it }, onScriptsChanged = changed)

    @Test
    fun importValidScriptPersistsDisabledAndRefreshesState() {
        val backing = Backing()
        val changed = CopyOnWriteArrayList<Long>()
        val repo = repoOf(backing) { changed.add(1L) }
        val state = MusicState()

        val info = repo.importScript(state, "my-source.js", script("测试源"))

        assertNotNull(info)
        assertEquals("测试源", info!!.name)
        assertEquals("1.0.0", info.version)
        assertFalse("用户导入的脚本默认禁用", info.enabled)
        assertEquals(1, backing.records.size)
        assertEquals("测试源", backing.records[0].name)
        assertEquals(1, state.scripts.size)
        assertEquals(info, state.scripts[0])
        assertEquals(1, changed.size)
    }

    @Test
    fun importInvalidScriptWritesNothing() {
        val backing = Backing()
        var changes = 0
        val repo = repoOf(backing) { changes++ }
        val state = MusicState()

        val info = repo.importScript(state, "bad.js", "console.log('not a lx script')")

        assertNull(info)
        assertTrue(backing.records.isEmpty())
        assertTrue(state.scripts.isEmpty())
        assertEquals(0, changes)
    }

    @Test
    fun fallbackNameComesFromFileNameWithoutAtNameHeader() {
        val backing = Backing()
        val repo = repoOf(backing)
        val state = MusicState()
        val content = "lx.on('request', () => {})"

        val info = repo.importScript(state, "https://example.com/sources/cool-source.js?token=1#top", content)

        assertEquals("cool-source", info?.name)
    }

    @Test
    fun reimportSameNameUpdatesInPlaceKeepingIdAndEnabledFlag() {
        val backing = Backing()
        val repo = repoOf(backing)
        val state = MusicState()

        val first = repo.importScript(state, "a.js", script("同名源", "1.0.0"))!!
        repo.setEnabled(state, first.id, true)
        val second = repo.importScript(state, "a.js", script("同名源", "2.0.0"))!!

        assertEquals(first.id, second.id)
        assertEquals("2.0.0", second.version)
        assertTrue("覆盖已有记录不改变启用状态", second.enabled)
        assertEquals(1, backing.records.size)
        assertEquals("2.0.0", backing.records[0].version)
        assertEquals(1, state.scripts.size)
        assertEquals("2.0.0", state.scripts[0].version)
    }

    @Test
    fun setEnabledUpdatesRecordStateAndNotifiesCacheInvalidation() {
        val backing = Backing()
        var changes = 0
        val repo = repoOf(backing) { changes++ }
        val state = MusicState()
        val info = repo.importScript(state, "a.js", script("开关源"))!!

        repo.setEnabled(state, info.id, true)
        assertTrue(backing.records[0].enabled)
        assertTrue(state.scripts[0].enabled)

        repo.setEnabled(state, info.id, false)
        assertFalse(backing.records[0].enabled)
        assertFalse(state.scripts[0].enabled)
        assertEquals(3, changes) // import + 2 次开关
    }

    @Test
    fun removeDropsRecordFromStorageAndState() {
        val backing = Backing()
        var changes = 0
        val repo = repoOf(backing) { changes++ }
        val state = MusicState()
        val a = repo.importScript(state, "a.js", script("源A"))!!
        repo.importScript(state, "b.js", script("源B"))

        repo.remove(state, a.id)

        assertEquals(1, backing.records.size)
        assertEquals("源B", backing.records[0].name)
        assertEquals(1, state.scripts.size)
        assertEquals("源B", state.scripts[0].name)
        assertEquals(3, changes) // 2 次导入 + 1 次删除
    }

    @Test
    fun loadSampleImportsAndEnablesBuiltInFixture() {
        val backing = Backing()
        val repo = repoOf(backing)
        val state = MusicState()

        repo.loadSample(state)

        assertEquals(1, backing.records.size)
        assertTrue(backing.records[0].enabled)
        assertEquals(1, state.scripts.size)
        assertTrue(state.scripts[0].enabled)
    }

    @Test
    fun importFromUrlRejectsNonHttpsAndMalformedShaWithoutNetwork() = runBlocking {
        val backing = Backing()
        var changes = 0
        val repo = repoOf(backing) { changes++ }
        val state = MusicState()

        assertNull(repo.importFromUrl(state, "http://example.com/a.js", "", ""))
        assertNull(repo.importFromUrl(state, "javascript:alert(1)", "", ""))
        assertNull(repo.importFromUrl(state, "https://example.com/a.js", "", "not-a-sha256"))

        assertTrue(backing.records.isEmpty())
        assertEquals(0, changes)
    }

    @Test
    fun concurrentImportsDoNotLoseRecords() {
        val backing = Backing()
        val repo = repoOf(backing)
        val state = MusicState()
        val threads = 6
        val ready = CountDownLatch(1)
        val done = CountDownLatch(threads)
        val pool = Executors.newFixedThreadPool(threads)
        val errors = CopyOnWriteArrayList<Throwable>()

        repeat(threads) { t ->
            pool.execute {
                try {
                    ready.await()
                    repo.importScript(state, "source-$t.js", script("并发源$t"))
                } catch (e: Throwable) {
                    errors.add(e)
                } finally {
                    done.countDown()
                }
            }
        }
        ready.countDown()
        assertTrue(done.await(30, TimeUnit.SECONDS))
        pool.shutdownNow()

        assertTrue("并发导入异常: $errors", errors.isEmpty())
        assertEquals(threads, backing.records.size)
        assertEquals(threads, state.scripts.size)
    }
}