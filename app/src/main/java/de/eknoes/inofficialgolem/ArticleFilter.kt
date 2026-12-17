package de.eknoes.inofficialgolem

import android.content.SharedPreferences
import androidx.core.content.edit
import de.eknoes.inofficialgolem.FeedReaderContract.Article as Columns

/** Which articles the list shows. Saved in the preferences so it survives restarts. */
internal data class ArticleFilter(
    val hideRead: Boolean = false,
    val starred: Starred = Starred.ALL,
) {
    enum class Starred { ALL, ONLY, HIDE }

    val isActive: Boolean
        get() = hideRead || starred != Starred.ALL

    /**
     * The SQL condition for this filter, or null when it shows everything. Contains no user input.
     * Hiding read articles keeps those read in the last [READ_GRACE_MILLIS] before [now], so an
     * article does not vanish the moment it is opened or marked read.
     */
    fun sqlCondition(now: Long = System.currentTimeMillis()): String? {
        val parts = buildList {
            if (hideRead) {
                add("(${Columns.COLUMN_NAME_READ} = 0 OR ${Columns.COLUMN_NAME_READ_AT} >= ${now - READ_GRACE_MILLIS})")
            }
            when (starred) {
                Starred.ONLY -> add("${Columns.COLUMN_NAME_STARRED} = 1")
                Starred.HIDE -> add("${Columns.COLUMN_NAME_STARRED} = 0")
                Starred.ALL -> Unit
            }
        }
        return if (parts.isEmpty()) null else parts.joinToString(" AND ")
    }

    fun save(prefs: SharedPreferences) {
        prefs.edit {
            putBoolean(PREF_HIDE_READ, hideRead)
            putString(PREF_STARRED, starred.name)
        }
    }

    fun withHideRead(hideRead: Boolean) = copy(hideRead = hideRead)

    fun withStarred(starred: Starred) = copy(starred = starred)

    companion object {
        /** How long a read article stays in the list while read articles are hidden. */
        const val READ_GRACE_MILLIS = 2 * 60 * 1000L

        private const val PREF_HIDE_READ = "filter_hide_read"
        private const val PREF_STARRED = "filter_starred"

        @JvmStatic
        fun fromPreferences(prefs: SharedPreferences): ArticleFilter {
            val starred = prefs.getString(PREF_STARRED, null)
                ?.let { name -> Starred.entries.firstOrNull { it.name == name } }
                ?: Starred.ALL
            return ArticleFilter(prefs.getBoolean(PREF_HIDE_READ, false), starred)
        }
    }
}
