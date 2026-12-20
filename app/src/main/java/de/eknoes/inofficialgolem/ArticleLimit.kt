package de.eknoes.inofficialgolem

import android.content.SharedPreferences

/**
 * How many of the newest articles the list shows. Starred articles always show on top of that.
 * The setting only limits the list: the database keeps every article it has fetched.
 */
object ArticleLimit {
    /** The list preference: one of [CHOICES] as a string, or [UNLIMITED]. */
    const val PREF_KEY = "article_list_limit"
    const val UNLIMITED = "unlimited"
    const val DEFAULT = 200

    /** What [ArticleRepository.loadArticles] takes for no limit. */
    const val NO_LIMIT = -1

    val CHOICES = intArrayOf(50, 100, 200, 500, 1000, 2000)

    /** The old slider preference, an Int from 0 to 200. */
    private const val LEGACY_KEY = "article_limit"

    /** The limit to load with, or [NO_LIMIT]. */
    fun fromPreferences(prefs: SharedPreferences): Int {
        migrate(prefs)
        return parse(prefs.getString(PREF_KEY, null))
    }

    fun parse(value: String?): Int = when (value) {
        null -> DEFAULT
        UNLIMITED -> NO_LIMIT
        else -> value.toIntOrNull()?.takeIf { it >= 0 } ?: DEFAULT
    }

    /**
     * Moves a value of the old slider to the list, rounded up to the next choice so the
     * list never shows fewer articles than before.
     */
    fun migrate(prefs: SharedPreferences) {
        if (!prefs.contains(LEGACY_KEY)) return
        val editor = prefs.edit().remove(LEGACY_KEY)
        if (!prefs.contains(PREF_KEY)) {
            val old = runCatching { prefs.getInt(LEGACY_KEY, DEFAULT) }.getOrDefault(DEFAULT)
            val choice = CHOICES.firstOrNull { it >= old } ?: CHOICES.last()
            editor.putString(PREF_KEY, choice.toString())
        }
        editor.apply()
    }
}
