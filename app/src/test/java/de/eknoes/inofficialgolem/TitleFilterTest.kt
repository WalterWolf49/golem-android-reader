package de.eknoes.inofficialgolem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleFilterTest {

    @Test
    fun emptyTextHidesNothing() {
        val filter = TitleFilter.parse("  \n\n", regex = false)
        assertEquals(0, filter.patternCount)
        assertFalse(filter.matches("Apple", "Neues iPhone"))
        assertFalse(TitleFilter.parse(null, regex = true).matches("A", "B"))
    }

    @Test
    fun plainTextMatchesCaseInsensitiveSubstrings() {
        val filter = TitleFilter.parse("iphone\n  Anzeige  ", regex = false)
        assertEquals(2, filter.patternCount)
        assertTrue(filter.matches("Apple", "Neues iPhone vorgestellt"))
        assertTrue(filter.matches("ANZEIGE", "Gutes Angebot"))
        assertFalse(filter.matches("Linux", "Neuer Kernel"))
    }

    @Test
    fun plainTextTreatsRegexCharactersLiterally() {
        val filter = TitleFilter.parse("c++\n(Test)", regex = false)
        assertTrue(filter.matches(null, "Neues in C++ 26"))
        assertTrue(filter.matches(null, "Ein (Test) Artikel"))
        assertFalse(filter.matches(null, "Neues in C 26"))
        assertTrue(filter.invalidPatterns.isEmpty())
    }

    @Test
    fun matchesAcrossSubheadingAndTitle() {
        val filter = TitleFilter.parse("Apple: Neues", regex = false)
        assertTrue(filter.matches("Apple", "Neues iPhone"))
    }

    @Test
    fun regexModeSkipsInvalidPatterns() {
        val filter = TitleFilter.parse("^Anzeige\n([unclosed\n\\bKI\\b", regex = true)
        assertEquals(2, filter.patternCount)
        assertEquals(listOf("([unclosed"), filter.invalidPatterns)
        assertTrue(filter.matches("Anzeige", "Angebot"))
        assertFalse(filter.matches("Software", "Anzeige im Titel"))
        assertTrue(filter.matches(null, "Was KI kann"))
        assertFalse(filter.matches(null, "Kino"))
    }
}
