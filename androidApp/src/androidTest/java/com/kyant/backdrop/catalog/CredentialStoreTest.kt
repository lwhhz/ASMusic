package com.kyant.backdrop.catalog

import android.content.Context
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.security.KeyStore

@RunWith(AndroidJUnit4::class)
class CredentialStoreTest {

    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        deleteAlias()
    }

    @After
    fun tearDown() {
        prefs.edit().clear().commit()
        context.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        deleteAlias()
    }

    @Test
    fun roundTripStoresOnlyCiphertext() {
        val store = CredentialStore(context, PREFS, ALIAS)
        val secret = "MUSIC_U=topsecret-cookie-value; __csrf=csrf123"
        assertTrue(store.put("cookie", secret))
        assertEquals(secret, store.get("cookie"))

        val raw = prefs.getString("cookie", null)
        assertFalse(raw.isNullOrBlank())
        assertFalse(raw!!.contains("MUSIC_U"))
        assertFalse(raw.contains("topsecret"))
        assertFalse(raw.contains("csrf123"))
    }

    @Test
    fun legacyPlaintextIsEncryptedAndRemoved() {
        val legacy = context.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
        legacy.edit().putString("cookie", "MUSIC_U=legacy-cookie").apply()
        legacy.edit().putString("cookie_tx", "qqmusic_key=legacy-qq").apply()

        val store = CredentialStore(context, PREFS, ALIAS)
        store.migrateLegacy(legacy, mapOf("cookie" to "cookie", "cookie_tx" to "cookie_tx"))

        assertEquals("MUSIC_U=legacy-cookie", store.get("cookie"))
        assertEquals("qqmusic_key=legacy-qq", store.get("cookie_tx"))
        assertNull(legacy.getString("cookie", null))
        assertNull(legacy.getString("cookie_tx", null))
        val encrypted = prefs.getString("cookie", null)
        assertFalse(encrypted.isNullOrBlank())
        assertFalse(encrypted!!.contains("legacy-cookie"))
    }

    @Test
    fun removeClearsCacheAndCiphertext() {
        val store = CredentialStore(context, PREFS, ALIAS)
        assertTrue(store.put("proxy_token", "token-abc"))
        assertEquals("token-abc", store.get("proxy_token"))
        store.remove("proxy_token")
        assertNull(store.get("proxy_token"))
        assertNull(prefs.getString("proxy_token", null))
    }

    private fun deleteAlias() {
        runCatching {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS)
        }
    }

    private companion object {
        const val PREFS = "test_credentials_p18"
        const val LEGACY_PREFS = "test_legacy_p18"
        const val ALIAS = "test_alias_p18"
    }
}