package com.ytmrs.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ytmrs.core.coreInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CoreSmokeTest {

    @Test
    fun coreInfoReturnsValuesFromRust() {
        val info = coreInfo()
        assertEquals("ytm-rs core", info.name)
        assertEquals("0.1.0", info.version)
        assertTrue(info.target.endsWith("-android"))
    }

    @Test
    fun appContextHasExpectedName() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("ytm-android", context.getString(R.string.app_name))
    }
}
