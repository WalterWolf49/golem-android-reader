package de.eknoes.inofficialgolem

import android.content.SharedPreferences

/**
 * Hides articles whose title matches one of the user's patterns.
 *
 * Each non-blank line is one pattern. Patterns match case-insensitively anywhere in
 * "Subheading: Title", the way the list shows an article. As plain text a pattern matches
 * where it appears literally; with [regex] each line is a regular expression instead, and
 * lines that are not valid expressions are skipped and listed in [invalidPatterns].
 */
internal class TitleFilter private constructor(
    private val patterns: List<Regex>,
    val invalidPatterns: List<String>,
) {
    val patternCount: Int
        get() = patterns.size

    fun matches(subheading: String?, title: String?): Boolean {
        if (patterns.isEmpty()) return false
        val text = listOfNotNull(subheading?.takeIf { it.isNotBlank() }, title).joinToString(": ")
        return patterns.any { it.containsMatchIn(text) }
    }

    fun excludes(article: Article): Boolean = matches(article.subheadline, article.title)

    companion object {
        const val PREF_PATTERNS = "exclude_patterns"
        const val PREF_REGEX = "exclude_regex"

        @JvmField
        val NONE = TitleFilter(emptyList(), emptyList())

        @JvmStatic
        fun parse(text: String?, regex: Boolean): TitleFilter {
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
            return TitleFilter(patterns, invalid)
        }

        @JvmStatic
        fun fromPreferences(prefs: SharedPreferences): TitleFilter =
            parse(prefs.getString(PREF_PATTERNS, null), prefs.getBoolean(PREF_REGEX, false))
    }
}
