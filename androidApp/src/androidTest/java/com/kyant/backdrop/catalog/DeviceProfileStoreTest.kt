package com.kyant.backdrop.catalog

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * `config.deviceProfile` 的首次并发读取。
 *
 * 搜索、播放、登录会同时从 IO 协程里拿设备身份；早期实现是先读后写，多个线程各自
 * 生成一套 nuid/wnmcid 并互相覆盖，等于同一台设备在服务端反复换身份。
 */
@RunWith(AndroidJUnit4::class)
class DeviceProfileStoreTest {

    private fun withTempStore(
        block: suspend (DataStore<Preferences>, SettingsPrefs) -> Unit
    ) = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, "device_profile_test_${System.nanoTime()}.preferences_pb")
        val dataStoreScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(scope = dataStoreScope, produceFile = { file })
        try {
            val prefs = SettingsPrefs(dataStore, null)
            prefs.initialize()
            block(dataStore, prefs)
            prefs.awaitWrites()
        } finally {
            dataStoreScope.cancel()
            file.delete()
        }
    }

    @Test
    fun concurrentFirstReadsReturnOneIdentity() = withTempStore { _, prefs ->
        val store = DeviceProfileStore(prefs)
        val threads = 8
        val results = ConcurrentHashMap<String, Int>()
        val errors = ConcurrentHashMap<String, String>()
        val ready = CountDownLatch(1)
        val done = CountDownLatch(threads)
        val pool = Executors.newFixedThreadPool(threads)

        repeat(threads) {
            pool.execute {
                try {
                    ready.await()
                    val p = store.current()
                    results.merge("${p.nuid}|${p.wnmcid}|${p.deviceId}|${p.createdAt}", 1, Int::plus)
                } catch (t: Throwable) {
                    errors[t.toString()] = t.message.orEmpty()
                } finally {
                    done.countDown()
                }
            }
        }
        ready.countDown()
        assertTrue("并发读取超时", done.await(60, TimeUnit.SECONDS))
        pool.shutdownNow()

        assertTrue("并发读取抛出异常: $errors", errors.isEmpty())
        assertEquals("所有线程必须看到同一份身份: $results", 1, results.size)
        assertEquals(threads, results.values.first())

        val parts = results.keys.first().split("|")
        assertEquals(32, parts[0].length)
        assertEquals(6, parts[1].length)
        assertEquals(16, parts[2].length)
        assertTrue(parts[3].toLong() > 0L)
    }

    @Test
    fun reloadedPrefsReuseStoredIdentity() = withTempStore { dataStore, prefs ->
        val first = DeviceProfileStore(prefs).current()
        // 写入是异步落盘的，等它落完再模拟“进程重启后重新加载”。
        prefs.awaitWrites()

        // 模拟进程重启：同一份存储重新加载，身份不能变。
        val reloaded = SettingsPrefs(dataStore, null)
        reloaded.initialize()
        val second = DeviceProfileStore(reloaded).current()

        assertEquals(first.nuid, second.nuid)
        assertEquals(first.wnmcid, second.wnmcid)
        assertEquals(first.deviceId, second.deviceId)
        assertEquals(first.createdAt, second.createdAt)
        assertEquals(
            "${first.nuid},${first.wnmcid},${first.deviceId},${first.createdAt}",
            dataStore.data.first()[stringPreferencesKey(DeviceProfileStore.KEY)]
        )
    }

    @Test
    fun corruptedStoredValueIsRegeneratedOnce() = withTempStore { _, prefs ->
        prefs.edit().putString(DeviceProfileStore.KEY, "broken,value").apply()

        val a = DeviceProfileStore(prefs).current()
        val b = DeviceProfileStore(prefs).current()
        assertEquals(32, a.nuid.length)
        assertEquals(a, b)
        assertTrue(a.createdAt > 0L)
    }
}