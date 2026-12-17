package de.eknoes.inofficialgolem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExcludeFilterTest {

    private fun article(subheading: String? = null, title: String? = null, teaser: String? = null) =
        Article().also {
            it.subheadline = subheading
            it.title = title
            it.teaser = teaser
        }

    @Test
    fun emptyTextHasNoPatterns() {
        val patterns = PatternList.parse("  \n\n", regex = false)
        assertEquals(0, patterns.patternCount)
        assertFalse(patterns.matches("Neues iPhone"))
        assertFalse(PatternList.parse(null, regex = true).matches("A"))
        assertFalse(ExcludeFilter.NONE.excludes(article("Apple", "Neues iPhone", "Text")))
    }

    @Test
    fun plainTextMatchesCaseInsensitiveSubstrings() {
        val patterns = PatternList.parse("iphone\n  Anzeige  ", regex = false)
        assertEquals(2, patterns.patternCount)
        assertTrue(patterns.matches("Neues iPhone vorgestellt"))
        assertTrue(patterns.matches("ANZEIGE"))
        assertFalse(patterns.matches("Neuer Kernel"))
        assertFalse(patterns.matches(null))
    }

    @Test
    fun plainTextTreatsRegexCharactersLiterally() {
        val patterns = PatternList.parse("c++\n(Test)", regex = false)
        assertTrue(patterns.matches("Neues in C++ 26"))
        assertTrue(patterns.matches("Ein (Test) Artikel"))
        assertFalse(patterns.matches("Neues in C 26"))
        assertTrue(patterns.invalidPatterns.isEmpty())
    }

    @Test
    fun regexModeSkipsInvalidPatterns() {
        val patterns = PatternList.parse("^Anzeige\n([unclosed\n\\bKI\\b", regex = true)
        assertEquals(2, patterns.patternCount)
        assertEquals(listOf("([unclosed"), patterns.invalidPatterns)
        assertTrue(patterns.matches("Anzeige: Angebot"))
        assertFalse(patterns.matches("Eine Anzeige im Titel"))
        assertTrue(patterns.matches("Was KI kann"))
        assertFalse(patterns.matches("Kino"))
    }

    @Test
    fun eachFieldIsCheckedOnlyAgainstItsOwnPatterns() {
        val filter = ExcludeFilter(
            title = PatternList.parse("iphone", false),
            subheading = PatternList.parse("anzeige", false),
            teaser = PatternList.parse("gewinnspiel", false),
        )
        assertTrue(filter.excludes(article(title = "Neues iPhone")))
        assertTrue(filter.excludes(article(subheading = "Anzeige")))
        assertTrue(filter.excludes(article(teaser = "Jetzt beim Gewinnspiel mitmachen")))

        // A title pattern does not hide articles that only mention it in the teaser, and so on.
        assertFalse(filter.excludes(article(subheading = "Apple", title = "Neues Macbook", teaser = "Kein iPhone")))
        assertFalse(filter.excludes(article(title = "Anzeige im Titel")))
        assertFalse(filter.excludes(article(subheading = "Gewinnspiel")))
    }
}
