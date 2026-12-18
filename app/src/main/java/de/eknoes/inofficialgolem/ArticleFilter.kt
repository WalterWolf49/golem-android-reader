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
     * Hiding read articles still shows those with an id in [keepIds], for example ones just read.
     */
    fun sqlCondition(keepIds: Collection<Int> = emptyList()): String? {
        val parts = buildList {
            if (hideRead) {
                val read = "${Columns.COLUMN_NAME_READ} = 0"
                add(if (keepIds.isEmpty()) read
                else "($read OR ${Columns.COLUMN_NAME_ID} IN (${keepIds.joinToString()}))")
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
