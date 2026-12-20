package com.ytmrs.android

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccountStoreTest {
    @Test
    fun cookieIsEncryptedAtRestAndRoundTrips() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        AccountStore.init(context)
        AccountStore.clear()
        assertNull(AccountStore.load())

        val cookie = "SAPISID=test-value-123; SID=other"
        AccountStore.save(cookie)
        assertEquals(cookie, AccountStore.load())

        // The stored values must not contain the cookie in plain text.
        val prefs = context.getSharedPreferences("ytm_account", Context.MODE_PRIVATE)
        val raw = prefs.all.values.joinToString(" ")
        assertFalse(raw.contains("SAPISID"))
        assertFalse(raw.contains("test-value-123"))

        AccountStore.clear()
        assertNull(AccountStore.load())
    }
}
