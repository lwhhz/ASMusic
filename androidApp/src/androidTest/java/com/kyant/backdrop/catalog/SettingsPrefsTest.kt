package com.kyant.backdrop.catalog

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SettingsPrefsTest {
    @Test
    fun typedValuesPersistAcrossReloadAndRemoval() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, "settings_prefs_test_${System.nanoTime()}.preferences_pb")
        val dataStoreScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = dataStoreScope,
            produceFile = { file }
        )
        try {
            val prefs = SettingsPrefs(dataStore, null)
            prefs.initialize()

            assertEquals(false, prefs.getBoolean("missing", false))
            assertEquals("fallback", prefs.getString("missing", "fallback"))

            prefs.edit()
                .putBoolean("flag", true)
                .putInt("number", 7)
                .putLong("position", 62_599L)
                .putFloat("scale", 1.25f)
                .putString("title", "告别")
                .apply()
            prefs.awaitWrites()

            assertEquals(true, prefs.getBoolean("flag", false))
            assertEquals(7, prefs.getInt("number", 0))
            assertEquals(62_599L, prefs.getLong("position", 0L))
            assertEquals(1.25f, prefs.getFloat("scale", 0f), 0.001f)
            assertEquals("告别", prefs.getString("title", ""))

            val reloaded = SettingsPrefs(dataStore, null)
            reloaded.initialize()
            assertEquals(true, reloaded.getBoolean("flag", false))
            assertEquals(7, reloaded.getInt("number", 0))
            assertEquals(62_599L, reloaded.getLong("position", 0L))
            assertEquals("告别", reloaded.getString("title", ""))

            reloaded.edit().remove("title").apply()
            reloaded.awaitWrites()
            assertNull(reloaded.getString("title", null))
            assertTrue(file.exists())
        } finally {
            dataStoreScope.cancel()
            file.delete()
        }
    }

    @Test
    fun fontFamilyValuesFiveToSevenSurviveReload() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, "settings_prefs_font_${System.nanoTime()}.preferences_pb")
        val dataStoreScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = dataStoreScope,
            produceFile = { file }
        )
        try {
            val prefs = SettingsPrefs(dataStore, null)
            prefs.initialize()
            prefs.edit().putInt("amll_font_family", 7).apply()
            prefs.awaitWrites()

            val reloaded = SettingsPrefs(dataStore, null)
            reloaded.initialize()
            assertEquals(7, reloaded.getInt("amll_font_family", 0))
        } finally {
            dataStoreScope.cancel()
            file.delete()
        }
    }
}