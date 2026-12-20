package com.ytmrs.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ytmrs.android.lyrics.LrcParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CookieImportTest {
    @Test
    fun readsCookieHeader() {
        val header = CookieImport.toHeader("SID=abc; SAPISID=secret1; HSID=xyz")
        assertEquals("SID=abc; SAPISID=secret1; HSID=xyz", header)
    }

    @Test
    fun rejectsDataWithoutSignInCookie() {
        assertNull(CookieImport.toHeader("SID=abc; HSID=xyz"))
        assertNull(CookieImport.toHeader(""))
    }

    @Test
    fun readsNetscapeFile() {
        val raw = """
            # Netscape HTTP Cookie File
            .youtube.com	TRUE	/	TRUE	0	SAPISID	secret2
            .google.com	TRUE	/	TRUE	0	SID	other
            .youtube.com	TRUE	/	TRUE	0	__Secure-1PSID	psid3
        """.trimIndent()
        val header = CookieImport.toHeader(raw)
        assertEquals("SAPISID=secret2; __Secure-1PSID=psid3", header)
    }

    @Test
    fun parsesLrcAndFindsActiveLine() {
        val lines = LrcParser.parse("[ar:Artist]\n[00:01.50]One\n[00:10.00][00:20.00]Two\n")
        assertEquals(3, lines.size)
        assertEquals(1500L, lines[0].timeMs)
        assertEquals("Two", lines[1].text)
        assertEquals(20000L, lines[2].timeMs)
        assertEquals(-1, LrcParser.findActiveLineIndex(lines, 0))
        assertEquals(0, LrcParser.findActiveLineIndex(lines, 2000))
        assertEquals(2, LrcParser.findActiveLineIndex(lines, 25000))
        assertTrue(lines.isNotEmpty())
    }
}
