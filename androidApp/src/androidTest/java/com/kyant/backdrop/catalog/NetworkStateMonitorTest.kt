package com.kyant.backdrop.catalog

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 网络状态监听在真机 ConnectivityManager 上的冒烟：查询不抛异常、重复注册 / 注销安全，
 * 回调不会在注册时主动触发（只有系统推送 NOT_METERED 能力变化才会回调）。
 */
@RunWith(AndroidJUnit4::class)
class NetworkStateMonitorTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun queriesAndCallbackRegistrationAreSafe() {
        var fired = 0
        val monitor = NetworkStateMonitor(context) { fired++ }

        monitor.isWifi()
        monitor.isUnmeteredNetwork()

        monitor.registerPrefetchCallback()
        monitor.registerPrefetchCallback()
        monitor.unregisterPrefetchCallback()
        monitor.unregisterPrefetchCallback()

        // 注册本身不会同步触发回调（等系统 onCapabilitiesChanged），重复注销也不抛异常
        assertEquals("注册时不应主动触发回调", 0, fired)
    }
}