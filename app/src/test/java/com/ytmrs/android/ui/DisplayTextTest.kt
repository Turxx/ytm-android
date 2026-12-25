package com.ytmrs.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DisplayTextTest {

    @Test
    fun displayTitleRemovesFromWhenContextMatches() {
        assertEquals("Blinding Lights", displayTitle("Blinding Lights (From \"After Hours\")", "After Hours"))
        assertEquals("Blinding Lights", displayTitle("Blinding Lights (From After Hours)", "after hours (deluxe)"))
    }

    @Test
    fun displayTitleKeepsFromWhenContextDiffers() {
        val title = "Blinding Lights (From \"After Hours\")"
        assertEquals(title, displayTitle(title, "Other Album"))
        assertEquals(title, displayTitle(title, null))
    }

    @Test
    fun displayTitleRemovesSingleOrEpOnlyWhenContextSaysSo() {
        assertEquals("Song", displayTitle("Song - Single", "Song - Single"))
        assertEquals("Song - Single", displayTitle("Song - Single", "Some Album"))
        assertEquals("Song", displayTitle("Song - EP", "The EP"))
        assertEquals("Song - EP", displayTitle("Song - EP", "Regular album"))
    }

    @Test
    fun totalDurationIsNullForZeroOrNegative() {
        assertNull(formatTotalDurationOrNull(0))
        assertNull(formatTotalDurationOrNull(-5))
        assertEquals("4m", formatTotalDurationOrNull(240))
        assertEquals("1h 23m", formatTotalDurationOrNull(4980))
    }

    @Test
    fun statIsNullForMissingOrZero() {
        assertNull(formatStatOrNull(null))
        assertNull(formatStatOrNull(0UL))
        assertEquals("269.0M", formatStatOrNull(269_000_000UL))
        assertEquals("210.0K", formatStatOrNull(210_000UL))
    }

    @Test
    fun cleanSubtitleDropsTitleAndRepeats() {
        assertEquals("2021 · 12 songs", cleanSubtitle(listOf("2021", "12 songs"), "Album"))
        assertEquals("Artist · 2021", cleanSubtitle(listOf("Artist", " Artist ", "\"Album\"", "2021", "Artist"), "Album"))
        assertEquals("", cleanSubtitle(listOf(null, "  ", "Album"), "album"))
    }
}
