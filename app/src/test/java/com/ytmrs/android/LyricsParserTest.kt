package com.ytmrs.android

import com.ytmrs.android.lyrics.LrcParser
import com.ytmrs.android.lyrics.QrcParser
import com.ytmrs.android.lyrics.LyricTokens
import com.ytmrs.android.lyrics.TtmlParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsParserTest {
    @Test
    fun parsesLrcWithTranslationFields() {
        val lines = LrcParser.parse("[00:01.00]One\n[00:05.50]Two\n")
        assertEquals(2, lines.size)
        assertEquals("One", lines[0].text)
        assertEquals(5500L, lines[1].timeMs)
    }

    @Test
    fun parsesTtmlLinesAndTranslation() {
        val xml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:lrc="http://lrc.red/lyric-ttml-internal" xml:lang="ja">
            <head><metadata>
              <translations><translation lang="en">
                <text for="L1">How good would it have been</text>
              </translation></translations>
              <transliterations><transliteration lang="ja-Latn">
                <text for="L1">Yume naraba</text>
              </transliteration></transliterations>
            </metadata></head>
            <body><div>
              <p begin="0:00.982" end="0:06.118" lrc:key="L1"><span begin="0:00.982" end="0:02.000">夢ならば</span><span begin="0:02.000" end="0:06.118">どれほど</span></p>
              <p begin="0:06.516" end="0:11.659" lrc:key="L2">未だに</p>
            </div></body></tt>
        """.trimIndent()
        val result = TtmlParser.parse(xml, 255_000)
        assertEquals(2, result.lines.size)
        assertTrue(result.wordSynced)
        assertEquals("ja", result.language)
        assertEquals(982L, result.lines[0].timeMs)
        assertEquals("夢ならばどれほど", result.lines[0].text)
        assertEquals("How good would it have been", result.lines[0].translation)
        assertEquals("Yume naraba", result.lines[0].romanization)
        assertEquals(6516L, result.lines[1].timeMs)
    }

    @Test
    fun parsesQrcXmlContent() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <QrcInfos>
            <LyricInfo LyricCount="1">
            <Lyric_1 LyricType="1" LyricContent="[ti:Song]
            [1327,1454]Hel(1327,499)lo (1826,32)world(1858,300)
            [5000,2000]Next(5000,400) line(5400,600)
            "/>
            </LyricInfo></QrcInfos>
        """.trimIndent()
        val lines = QrcParser.parse(xml, 30_000)
        assertEquals(2, lines.size)
        assertEquals(1327L, lines[0].timeMs)
        assertEquals("Hello world", lines[0].text)
        assertEquals(5000L, lines[1].timeMs)
        assertEquals("Next line", lines[1].text)
    }

    @Test
    fun ttmlKeepsSpacesBetweenWordSpansAndBackground() {
        val xml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
            <body dur="20.0"><div>
              <p begin="1.0" end="3.0"><span begin="1.0" end="1.5">こん</span><span begin="1.5" end="2.0">に</span> <span begin="2.0" end="3.0">ちは</span><span ttm:role="x-bg"><span begin="2.5" end="3.5">(yeah)</span></span></p>
              <p begin="10.0" end="11.0">Line two</p>
            </div></body></tt>
        """.trimIndent()
        val result = TtmlParser.parse(xml, 20_000)
        assertTrue(result.wordSynced)
        assertEquals("こんに ちは(yeah)", result.lines[0].text)
        val (main, bg) = LyricTokens.of(result.lines[0])
        assertEquals(listOf("こんに", "ちは"), main.map { it.text })
        assertEquals(listOf("(yeah)"), bg.map { it.text })
        assertEquals("Line two", result.lines[1].text)
        assertTrue(result.lines[1].parts.isEmpty())
    }

    @Test
    fun ttmlTimeParsesClockAndSuffix() {
        assertEquals(1500L, TtmlParser.time("1.5s"))
        assertEquals(250L, TtmlParser.time("250ms"))
        assertEquals(3_661_500L, TtmlParser.time("1:01:01.500"))
        assertNotNull(TtmlParser.time("2m"))
    }
}
