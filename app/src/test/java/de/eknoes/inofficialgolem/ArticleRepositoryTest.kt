package de.eknoes.inofficialgolem

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.eknoes.inofficialgolem.FeedReaderContract.Article as Columns
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class ArticleRepositoryTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        ArticleRepository.resetForTests()
        context.deleteDatabase(DB_NAME)
    }

    @After
    fun tearDown() {
        ArticleRepository.resetForTests()
    }

    private fun repository() = ArticleRepository.get(context)

    private fun insert(url: String, date: Long, title: String = "Title $url") {
        val values = ContentValues().apply {
            put(Columns.COLUMN_NAME_URL, url)
            put(Columns.COLUMN_NAME_TITLE, title)
            put(Columns.COLUMN_NAME_SUBHEADING, "Sub")
            put(Columns.COLUMN_NAME_DATE, date)
        }
        FeedReaderDbHelper.getInstance(context).writableDatabase.insert(Columns.TABLE_NAME, null, values)
    }

    @Test
    fun upgradeFrom15KeepsArticlesAndAddsColumns() {
        // A database as version 1.9.1 of the app left it.
        val file = context.getDatabasePath(DB_NAME)
        file.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            old.execSQL("CREATE TABLE articles (_id INTEGER PRIMARY KEY, title TEXT, subheading TEXT, " +
                    "teaser TEXT, url TEXT, commenturl TEXT, commentnr TEXT, img TEXT, date INTEGER," +
                    "fulltext TEXT,offline_available INTEGER)")
            old.execSQL("INSERT INTO articles (title, url, date, fulltext, offline_available) " +
                    "VALUES ('Kept', 'https://www.golem.de/a.html', 1000, '<html/>', 1)")
            old.version = 15
        }

        val article = repository().findByUrl("https://www.golem.de/a.html")

        assertNotNull(article)
        assertEquals("Kept", article!!.title)
        assertEquals("<html/>", article.fulltext)
        assertTrue(article.isOffline)
        assertFalse(article.isRead)
        assertFalse(article.isStarred)
        val db = FeedReaderDbHelper.getInstance(context).readableDatabase
        assertEquals(17, db.version)
        assertTrue(hasIndex(db, "articles_date"))
    }

    @Test
    fun newDatabaseHasDateIndex() {
        assertTrue(hasIndex(FeedReaderDbHelper.getInstance(context).readableDatabase, "articles_date"))
    }

    private fun hasIndex(db: SQLiteDatabase, name: String) =
        db.rawQuery("SELECT 1 FROM sqlite_master WHERE type = 'index' AND name = ?", arrayOf(name)).use { it.moveToFirst() }

    @Test
    fun readStateSurvivesFetcherStyleUpdate() {
        insert("u1", 1000)
        assertTrue(repository().setRead("u1", true))

        // The fetcher updates existing rows with only the feed columns.
        val values = ContentValues().apply { put(Columns.COLUMN_NAME_TITLE, "New title") }
        FeedReaderDbHelper.getInstance(context).writableDatabase
            .update(Columns.TABLE_NAME, values, "${Columns.COLUMN_NAME_URL} = ?", arrayOf("u1"))

        val article = repository().findByUrl("u1")!!
        assertEquals("New title", article.title)
        assertTrue(article.isRead)
    }

    @Test
    fun setReadAndStarredReportOnlyRealChanges() {
        insert("u1", 1000)
        assertTrue(repository().setRead("u1", true))
        assertFalse(repository().setRead("u1", true))
        assertTrue(repository().setRead("u1", false))
        assertTrue(repository().setStarred("u1", true))
        assertFalse(repository().setStarred("u1", true))
        assertTrue(repository().findByUrl("u1")!!.isStarred)
        assertFalse(repository().setRead("missing", true))
    }

    @Test
    fun markAllReadReturnsChangedUrlsForUndo() {
        insert("u1", 1000)
        insert("u2", 2000)
        insert("u3", 3000)
        repository().setRead("u2", true)

        val changed = repository().markAllRead()

        assertEquals(setOf("u1", "u3"), changed.toSet())
        assertTrue(repository().loadArticles(10).all { it.isRead })

        repository().setRead(changed, false)
        assertFalse(repository().findByUrl("u1")!!.isRead)
        assertTrue(repository().findByUrl("u2")!!.isRead)
    }

    @Test
    fun loadArticlesIsNewestFirstAndLimited() {
        insert("old", 1000)
        insert("new", 3000)
        insert("mid", 2000)

        val urls = repository().loadArticles(2).map { it.url }

        assertEquals(listOf("new", "mid"), urls)
        assertNull(repository().loadArticles(2).first().fulltext)
    }

    @Test
    fun negativeLimitLoadsEveryArticle() {
        insert("old", 1000)
        insert("new", 3000)
        insert("mid", 2000)

        val urls = repository().loadArticles(ArticleLimit.NO_LIMIT).map { it.url }

        assertEquals(listOf("new", "mid", "old"), urls)
    }

    @Test
    fun zeroLimitShowsOnlyStarredArticles() {
        insert("old", 1000)
        insert("new", 3000)
        repository().setStarred("old", true)

        assertEquals(listOf("old"), repository().loadArticles(0).map { it.url })
    }

    @Test
    fun oldestFirstReversesTheOrderButKeepsTheNewestArticles() {
        insert("old", 1000)
        insert("new", 3000)
        insert("mid", 2000)

        val urls = repository().loadArticles(2, oldestFirst = true).map { it.url }

        assertEquals(listOf("mid", "new"), urls)
    }

    @Test
    fun starredArticlesAreKeptBeyondTheLimit() {
        insert("old", 1000)
        insert("new", 3000)
        insert("mid", 2000)
        repository().setStarred("old", true)

        val urls = repository().loadArticles(1).map { it.url }

        assertEquals(listOf("new", "old"), urls)
    }

    @Test
    fun filtersByReadAndStarredState() {
        insert("plain", 1000)
        insert("read", 2000)
        insert("starred", 3000)
        insert("readStarred", 4000)
        repository().setRead("read", true)
        repository().setRead("readStarred", true)
        repository().setStarred("starred", true)
        repository().setStarred("readStarred", true)

        fun load(filter: ArticleFilter) = repository().loadArticles(10, filter).map { it.url }.toSet()

        assertEquals(setOf("plain", "read", "starred", "readStarred"), load(ArticleFilter()))
        assertEquals(setOf("plain", "starred"), load(ArticleFilter(hideRead = true)))
        assertEquals(setOf("starred", "readStarred"), load(ArticleFilter(starred = ArticleFilter.Starred.ONLY)))
        assertEquals(setOf("plain", "read"), load(ArticleFilter(starred = ArticleFilter.Starred.HIDE)))
        assertEquals(setOf("starred"), load(ArticleFilter(true, ArticleFilter.Starred.ONLY)))
    }

    @Test
    fun hideReadStillShowsReadArticlesItIsToldToKeep() {
        insert("plain", 1000)
        insert("read", 2000)
        insert("readToo", 3000)
        repository().setRead("read", true)
        repository().setRead("readToo", true)
        val keep = listOf(repository().findByUrl("read")!!.id)

        val urls = repository().loadArticles(10, ArticleFilter(hideRead = true), keepReadIds = keep).map { it.url }

        assertEquals(setOf("plain", "read"), urls.toSet())
    }

    @Test
    fun filterIsSavedInPreferences() {
        val prefs = context.getSharedPreferences("filter-test", Context.MODE_PRIVATE)
        assertEquals(ArticleFilter(), ArticleFilter.fromPreferences(prefs))
        assertFalse(ArticleFilter().isActive)

        val filter = ArticleFilter(true, ArticleFilter.Starred.HIDE)
        filter.save(prefs)

        assertEquals(filter, ArticleFilter.fromPreferences(prefs))
        assertTrue(filter.isActive)
    }

    @Test
    fun titleFilterHidesMatchingArticles() {
        insert("a", 1000, title = "Neues iPhone")
        insert("b", 2000, title = "Neuer Kernel")

        val urls = repository().loadArticles(10, ArticleFilter(), ExcludeFilter(title = PatternList.parse("IPHONE", false))).map { it.url }

        assertEquals(listOf("b"), urls)
    }

    private companion object {
        const val DB_NAME = "FeedReader.db"
    }
}
