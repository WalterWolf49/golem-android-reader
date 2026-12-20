package de.eknoes.inofficialgolem

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.os.Handler
import android.os.Looper
import androidx.annotation.VisibleForTesting
import androidx.core.database.sqlite.transaction
import de.eknoes.inofficialgolem.FeedReaderContract.Article as Columns
import java.util.concurrent.Callable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.function.Consumer

/**
 * The one place the UI reads articles and changes their read and starred state.
 *
 * The blocking methods must not run on the main thread: call them through [runAsync].
 * Every change notifies the registered listeners on the main thread, so all open screens
 * (for example the list next to an article in two-pane mode) can reload.
 *
 * The fetcher still writes feed data itself; it only touches the feed columns, never
 * read or starred, so refreshes keep that state.
 */
internal class ArticleRepository private constructor(context: Context) {

    private val dbHelper = FeedReaderDbHelper.getInstance(context.applicationContext)
    private val executor: Executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<Runnable>()

    /** Runs [work] in the background and hands its result to [callback] on the main thread. */
    fun <T> runAsync(work: Callable<T>, callback: Consumer<T>?) {
        executor.execute {
            val result = work.call()
            if (callback != null) {
                mainHandler.post { callback.accept(result) }
            }
        }
    }

    /** Runs [work] in the background without a result. */
    fun runAsync(work: Runnable) {
        executor.execute(work)
    }

    fun addListener(listener: Runnable) {
        listeners.addIfAbsent(listener)
    }

    fun removeListener(listener: Runnable) {
        listeners.remove(listener)
    }

    private fun notifyChanged() {
        mainHandler.post { listeners.forEach { it.run() } }
    }

    private val db: SQLiteDatabase
        get() = dbHelper.writableDatabase

    /**
     * The newest [limit] articles plus every starred article that pass [filter] and are not
     * hidden by [excludeFilter], newest first, or oldest first when [oldestFirst] is set.
     * Starred articles never drop out of the list because of the limit, which always keeps the
     * newest articles whatever the order. A negative [limit] loads every article.
     * Read articles with an id in [keepReadIds] pass a filter that hides read articles.
     */
    @JvmOverloads
    fun loadArticles(
        limit: Int,
        filter: ArticleFilter = ArticleFilter(),
        excludeFilter: ExcludeFilter = ExcludeFilter.NONE,
        keepReadIds: Collection<Int> = emptyList(),
        oldestFirst: Boolean = false,
    ): List<Article> {
        // The limit picks the newest articles first; the filter then narrows those down.
        val filterCondition = filter.sqlCondition(keepReadIds)?.let { " AND ($it)" } ?: ""
        val limitCondition = if (limit < 0) "1" else
            "${Columns.COLUMN_NAME_STARRED} = 1 OR ${Columns.COLUMN_NAME_ID} IN" +
                    " (SELECT ${Columns.COLUMN_NAME_ID} FROM ${Columns.TABLE_NAME}" +
                    " ORDER BY ${Columns.COLUMN_NAME_DATE} DESC LIMIT $limit)"
        val sql = "SELECT ${LIST_COLUMNS.joinToString()} FROM ${Columns.TABLE_NAME}" +
                " WHERE ($limitCondition)" +
                filterCondition +
                " ORDER BY ${Columns.COLUMN_NAME_DATE} ${if (oldestFirst) "ASC" else "DESC"}"
        return db.rawQuery(sql, null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    // Patterns can be regular expressions, which SQLite cannot evaluate.
                    val article = cursor.toArticle()
                    if (!excludeFilter.excludes(article)) add(article)
                }
            }
        }
    }

    fun findByUrl(url: String): Article? {
        return db.query(Columns.TABLE_NAME, LIST_COLUMNS + Columns.COLUMN_NAME_FULLTEXT, "${Columns.COLUMN_NAME_URL} = ?",
            arrayOf(url), null, null, null, "1").use { cursor ->
            if (cursor.moveToFirst()) cursor.toArticle() else null
        }
    }

    /** Marks the article with [url] read or unread. Returns whether a row changed. */
    fun setRead(url: String, read: Boolean): Boolean = setRead(listOf(url), read) > 0

    fun setRead(urls: Collection<String>, read: Boolean): Int {
        if (urls.isEmpty()) return 0
        val values = ContentValues().apply {
            put(Columns.COLUMN_NAME_READ, if (read) 1 else 0)
            if (read) put(Columns.COLUMN_NAME_READ_AT, System.currentTimeMillis())
            else putNull(Columns.COLUMN_NAME_READ_AT)
        }
        var changed = 0
        db.transaction {
            for (url in urls) {
                // Only touch rows whose state differs, so read_at keeps the first time read.
                changed += update(Columns.TABLE_NAME, values,
                    "${Columns.COLUMN_NAME_URL} = ? AND ${Columns.COLUMN_NAME_READ} != ?",
                    arrayOf(url, if (read) "1" else "0"))
            }
        }
        if (changed > 0) notifyChanged()
        return changed
    }

    /** Marks every unread article read and returns their URLs, so the change can be undone. */
    fun markAllRead(): List<String> {
        val urls = db.query(Columns.TABLE_NAME, arrayOf(Columns.COLUMN_NAME_URL),
            "${Columns.COLUMN_NAME_READ} = 0", null, null, null, null).use { cursor ->
            buildList { while (cursor.moveToNext()) cursor.getString(0)?.let { add(it) } }
        }
        setRead(urls, true)
        return urls
    }

    /** Stars or unstars the article with [url]. Returns whether a row changed. */
    fun setStarred(url: String, starred: Boolean): Boolean {
        val values = ContentValues().apply {
            put(Columns.COLUMN_NAME_STARRED, if (starred) 1 else 0)
            if (starred) put(Columns.COLUMN_NAME_STARRED_AT, System.currentTimeMillis())
            else putNull(Columns.COLUMN_NAME_STARRED_AT)
        }
        val changed = db.update(Columns.TABLE_NAME, values,
            "${Columns.COLUMN_NAME_URL} = ? AND ${Columns.COLUMN_NAME_STARRED} != ?",
            arrayOf(url, if (starred) "1" else "0")) > 0
        if (changed) notifyChanged()
        return changed
    }

    /** Tells listeners that articles changed outside the repository, e.g. after a refresh. */
    fun articlesUpdated() = notifyChanged()

    private fun Cursor.toArticle(): Article = Article().also { a ->
        a.id = getInt(getColumnIndexOrThrow(Columns.COLUMN_NAME_ID))
        a.title = getString(getColumnIndexOrThrow(Columns.COLUMN_NAME_TITLE))
        a.subheadline = getString(getColumnIndexOrThrow(Columns.COLUMN_NAME_SUBHEADING))
        a.teaser = getString(getColumnIndexOrThrow(Columns.COLUMN_NAME_TEASER))
        a.setDate(getLong(getColumnIndexOrThrow(Columns.COLUMN_NAME_DATE)))
        a.imgUrl = getString(getColumnIndexOrThrow(Columns.COLUMN_NAME_IMG))
        a.url = getString(getColumnIndexOrThrow(Columns.COLUMN_NAME_URL))
        a.commentUrl = getString(getColumnIndexOrThrow(Columns.COLUMN_NAME_COMMENTURL))
        a.commentNr = getString(getColumnIndexOrThrow(Columns.COLUMN_NAME_COMMENTNR))
        a.isOffline = getInt(getColumnIndexOrThrow(Columns.COLUMN_NAME_OFFLINE)) == 1
        // The list leaves out the full text: it can be large and only the article view needs it.
        val fulltextIndex = getColumnIndex(Columns.COLUMN_NAME_FULLTEXT)
        if (fulltextIndex >= 0) a.fulltext = getString(fulltextIndex)
        a.isRead = getInt(getColumnIndexOrThrow(Columns.COLUMN_NAME_READ)) == 1
        a.isStarred = getInt(getColumnIndexOrThrow(Columns.COLUMN_NAME_STARRED)) == 1
    }

    companion object {
        private val LIST_COLUMNS = arrayOf(
            Columns.COLUMN_NAME_ID,
            Columns.COLUMN_NAME_TITLE,
            Columns.COLUMN_NAME_SUBHEADING,
            Columns.COLUMN_NAME_TEASER,
            Columns.COLUMN_NAME_DATE,
            Columns.COLUMN_NAME_IMG,
            Columns.COLUMN_NAME_URL,
            Columns.COLUMN_NAME_COMMENTURL,
            Columns.COLUMN_NAME_COMMENTNR,
            Columns.COLUMN_NAME_OFFLINE,
            Columns.COLUMN_NAME_READ,
            Columns.COLUMN_NAME_STARRED,
        )

        @Volatile
        private var instance: ArticleRepository? = null

        @VisibleForTesting
        fun resetForTests() {
            synchronized(this) { instance = null }
            FeedReaderDbHelper.resetInstanceForTests()
        }

        @JvmStatic
        fun get(context: Context): ArticleRepository =
            instance ?: synchronized(this) {
                instance ?: ArticleRepository(context).also { instance = it }
            }
    }
}
