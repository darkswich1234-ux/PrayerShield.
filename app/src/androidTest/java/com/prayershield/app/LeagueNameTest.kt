package com.prayershield.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The league name is the only free text this app shows to other people, so the
 * cleaning rules are worth pinning down: no markup, no control characters, no
 * endless strings, but normal names and apostrophes survive.
 */
@RunWith(AndroidJUnit4::class)
class LeagueNameTest {

    @Test
    fun keepsOrdinaryNames() {
        assertEquals("Mohammad", StreakApi.sanitizeLeagueName("  Mohammad  "))
        assertEquals("Abu Bakr", StreakApi.sanitizeLeagueName("Abu   Bakr"))
        assertEquals("O'Brien-Smith", StreakApi.sanitizeLeagueName("O'Brien-Smith"))
        assertEquals("Amina 2", StreakApi.sanitizeLeagueName("Amina 2"))
    }

    @Test
    fun stripsMarkupAndControlCharacters() {
        val cleaned = StreakApi.sanitizeLeagueName("<script>alert('x')</script>\n\t\u0000")
        assertFalse(cleaned.contains("<"))
        assertFalse(cleaned.contains(">"))
        assertFalse(cleaned.contains("\n"))
        assertFalse(cleaned.contains("\u0000"))
        assertEquals("scriptalert'x'script", cleaned)
        assertEquals("", StreakApi.sanitizeLeagueName("!!! ??? ..."))
    }

    @Test
    fun capsTheLength() {
        assertEquals(StreakApi.MAX_LEAGUE_NAME, StreakApi.sanitizeLeagueName("a".repeat(200)).length)
        assertEquals(StreakApi.MAX_LEAGUE_NAME, StreakApi.sanitizeLeagueName("ب".repeat(200)).length)
    }
}
