package com.callpilot.phone.helpers

import android.content.ComponentName
import android.content.Context
import android.telecom.PhoneAccountHandle
import androidx.test.core.app.ApplicationProvider
import com.callpilot.phone.extensions.getPhoneAccountHandleModel
import com.callpilot.phone.helpers.Config as AppConfig
import com.callpilot.phone.models.SpeedDial
import com.callpilot.phone.recorder.ShizukuAuthKeyStore
import org.fossify.commons.extensions.getSharedPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ConfigAndSecurityTest {

    private lateinit var context: Context
    private lateinit var appConfig: AppConfig

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPrefs().edit().clear().commit()
        appConfig = AppConfig.newInstance(context)
    }

    @Test
    fun getSpeedDialValuesRecoversGracefullyFromCorruptJson() {
        appConfig.speedDial = "{broken json!!!"
        val values = appConfig.getSpeedDialValues()
        assertEquals(9, values.size)
        assertEquals((1..9).toList(), values.map { it.id })
        assertTrue(values.all { !it.isValid() })
    }

    @Test
    fun customSimRoundTripMigratesLegacyKeyAndRemovesBothKeys() {
        val handle = PhoneAccountHandle(ComponentName("com.android.phone", "Telephony"), "sim-slot-1")
        appConfig.saveCustomSIM("+1 (555) 234-5678", handle)

        val retrieved = appConfig.getCustomSIM("+15552345678")
        assertNotNull(retrieved)
        assertEquals("sim-slot-1", retrieved?.id)

        // Legacy malformed preference entry returns null safely
        context.getSharedPrefs().edit().putString("bad_handle_key", "{\"packageName\":\"\",\"className\":\"\",\"id\":\"\"}").commit()
        assertNull(context.getSharedPrefs().getPhoneAccountHandleModel("bad_handle_key", null))

        appConfig.removeCustomSIM("+1 (555) 234-5678")
        assertNull(appConfig.getCustomSIM("+15552345678"))
        assertNull(appConfig.getCustomSIM("5552345678"))
    }

    @Test
    fun speedDialHandlesNullLabelWithoutCrash() {
        val entry = SpeedDial(id = 2, number = " 5551234 ", displayName = "Alice", type = 2, label = null)
        assertTrue(entry.isValid())
        assertTrue(entry.getName(context).startsWith("Alice - "))

        val empty = SpeedDial(id = 3, number = "   ", displayName = "")
        assertFalse(empty.isValid())
    }

    @Test
    fun shizukuAuthKeyStoreRoundTripAndVerificationFlags() {
        assertEquals("", ShizukuAuthKeyStore.getAuthKey(context))
        ShizukuAuthKeyStore.setAuthKey(context, "secret-intent-token-123")
        assertEquals("secret-intent-token-123", ShizukuAuthKeyStore.getAuthKey(context))

        ShizukuAuthKeyStore.setAuthKey(context, "")
        assertEquals("", ShizukuAuthKeyStore.getAuthKey(context))

        ShizukuAuthKeyStore.setAuthKeyVerified(context, true)
        ShizukuAuthKeyStore.setRecordingAllowed(context, true)
        assertTrue(ShizukuAuthKeyStore.isAuthKeyVerified(context))
        assertTrue(ShizukuAuthKeyStore.isRecordingAllowed(context))
    }
}
