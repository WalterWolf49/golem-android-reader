package de.eknoes.inofficialgolem

import android.content.SharedPreferences

/**
 * One list of user patterns. Each non-blank line is one pattern and matches case-insensitively
 * anywhere in the text. As plain text a pattern matches where it appears literally; with
 * `regex` each line is a regular expression instead, and lines that are not valid expressions
 * are skipped and listed in [invalidPatterns].
 */
internal class PatternList private constructor(
    private val patterns: List<Regex>,
    val invalidPatterns: List<String>,
) {
    val patternCount: Int
        get() = patterns.size

    fun matches(text: String?): Boolean =
        !text.isNullOrEmpty() && patterns.any { it.containsMatchIn(text) }

    companion object {
        @JvmField
        val NONE = PatternList(emptyList(), emptyList())

        @JvmStatic
        fun parse(text: String?, regex: Boolean): PatternList {
            val lines = text.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }
            val patterns = mutableListOf<Regex>()
            val invalid = mutableListOf<String>()
            for (line in lines) {
                if (regex) {
                    try {
                        patterns += Regex(line, RegexOption.IGNORE_CASE)
                    } catch (e: IllegalArgumentException) {
                        // PatternSyntaxException is an IllegalArgumentException.
                        invalid += line
                    }
                } else {
                    patterns += Regex(Regex.escape(line), RegexOption.IGNORE_CASE)
                }
            }
            return PatternList(patterns, invalid)
        }
    }
}

/**
 * Hides articles whose title, subheading or teaser matches one of the user's patterns.
 * Each field has its own pattern list and is only checked against that list.
 */
internal class ExcludeFilter(
    val title: PatternList = PatternList.NONE,
    val subheading: PatternList = PatternList.NONE,
    val teaser: PatternList = PatternList.NONE,
) {
    fun excludes(article: Article): Boolean =
        title.matches(article.title) || subheading.matches(article.subheadline) || teaser.matches(article.teaser)

    /** Which preference holds the patterns for which article field. */
    enum class Field(val prefKey: String) {
        // The title key predates the other fields and keeps its name so saved patterns stay.
        TITLE("exclude_patterns"),
        SUBHEADING("exclude_subheading"),
        TEASER("exclude_teaser"),
    }

    companion object {
        const val PREF_REGEX = "exclude_regex"

        @JvmField
        val NONE = ExcludeFilter()

        @JvmStatic
        fun fromPreferences(prefs: SharedPreferences): ExcludeFilter {
            val regex = prefs.getBoolean(PREF_REGEX, false)
            fun list(field: Field) = PatternList.parse(prefs.getString(field.prefKey, null), regex)
            return ExcludeFilter(list(Field.TITLE), list(Field.SUBHEADING), list(Field.TEASER))
        }
    }
}
