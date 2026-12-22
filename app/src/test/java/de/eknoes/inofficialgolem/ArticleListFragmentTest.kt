package de.eknoes.inofficialgolem

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.text.Spanned
import android.text.style.URLSpan
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.lifecycle.Lifecycle
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.eknoes.inofficialgolem.FeedReaderContract.Article as Columns
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.fakes.RoboMenuItem
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class ArticleListFragmentTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        ArticleListFragment.forgetPositionForTests()
        context = ApplicationProvider.getApplicationContext()
        ArticleRepository.resetForTests()
        context.deleteDatabase("FeedReader.db")
        // No automatic refresh: the tests must not touch the network.
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .clear()
            .putInt("refresh_limit", 0)
            .putBoolean("has_abo", false)
            .commit()
        insert("https://www.golem.de/a.html", "Erster", 2000)
        insert("https://www.golem.de/b.html", "Zweiter", 1000)
    }

    @After
    fun tearDown() {
        ArticleRepository.resetForTests()
    }

    private fun insert(url: String, title: String, date: Long) {
        val values = ContentValues().apply {
            put(Columns.COLUMN_NAME_URL, url)
            put(Columns.COLUMN_NAME_TITLE, title)
            put(Columns.COLUMN_NAME_SUBHEADING, "Sub")
            put(Columns.COLUMN_NAME_DATE, date)
        }
        FeedReaderDbHelper.getInstance(context).writableDatabase.insert(Columns.TABLE_NAME, null, values)
    }

    /** The repository works on its own thread; wait for it and then run the main looper. */
    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5000
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            check(System.currentTimeMillis() < deadline) { "Timed out" }
            Thread.sleep(10)
        }
    }

    private fun RecyclerView.titles(): List<String> = (0 until childCount).map {
        getChildAt(it).findViewById<TextView>(R.id.articleTitle).text.toString()
    }

    private fun RecyclerView.performAction(position: Int, label: String) {
        val item = getChildAt(position)
        val info = AccessibilityNodeInfoCompat.obtain()
        ViewCompat.onInitializeAccessibilityNodeInfo(item, info)
        val action = info.actionList.first { it.label == label }
        assertTrue(ViewCompat.performAccessibilityAction(item, action.id, null))
    }

    @Test
    fun showsArticlesAndTogglesReadAndStarredState() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val list = activity.findViewById<RecyclerView>(R.id.articleList)
                waitUntil { list.childCount == 2 }
                assertEquals(listOf("Erster", "Zweiter"), list.titles())
                assertEquals(1f, list.getChildAt(0).findViewById<View>(R.id.articleTitle).alpha)

                list.performAction(0, context.getString(R.string.action_mark_read))
                waitUntil { ArticleRepository.get(context).findByUrl("https://www.golem.de/a.html")!!.isRead }
                waitUntil { list.getChildAt(0).findViewById<View>(R.id.articleTitle).alpha < 1f }

                list.performAction(1, context.getString(R.string.action_star))
                waitUntil { ArticleRepository.get(context).findByUrl("https://www.golem.de/b.html")!!.isStarred }

                // Swiping the same way again undoes it.
                waitUntil { list.getChildAt(0).findViewById<View>(R.id.articleTitle).alpha < 1f }
                list.performAction(0, context.getString(R.string.action_mark_unread))
                waitUntil { !ArticleRepository.get(context).findByUrl("https://www.golem.de/a.html")!!.isRead }
            }
        }
    }

    @Test
    fun sortMenuSwitchesBetweenNewestAndOldestFirst() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val list = activity.findViewById<RecyclerView>(R.id.articleList)
                waitUntil { list.childCount == 2 }
                assertEquals(listOf("Erster", "Zweiter"), list.titles())

                val fragment = activity.supportFragmentManager.fragments.filterIsInstance<ArticleListFragment>().first()
                @Suppress("DEPRECATION")
                fragment.onOptionsItemSelected(RoboMenuItem(R.id.sort_oldest_first))
                waitUntil { list.titles() == listOf("Zweiter", "Erster") }
                assertTrue(PreferenceManager.getDefaultSharedPreferences(context)
                    .getBoolean(ArticleListFragment.PREF_OLDEST_FIRST, false))

                @Suppress("DEPRECATION")
                fragment.onOptionsItemSelected(RoboMenuItem(R.id.sort_newest_first))
                waitUntil { list.titles() == listOf("Erster", "Zweiter") }
            }
        }
    }

    /** Drags the item at [position] horizontally by [fraction] of its width, like a finger would. */
    private fun RecyclerView.swipe(position: Int, fraction: Float) {
        val item = getChildAt(position)
        val y = item.top + item.height / 2f
        val startX = width / 2f
        val endX = startX + width * fraction
        var time = SystemClock.uptimeMillis()
        fun send(action: Int, x: Float) {
            val event = MotionEvent.obtain(time, time, action, x, y, 0)
            dispatchTouchEvent(event)
            event.recycle()
            // ItemTouchHelper decides from what it draws, and Robolectric draws no frames itself.
            draw(Canvas(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)))
            time += 16
        }
        send(MotionEvent.ACTION_DOWN, startX)
        for (step in 1..20) {
            send(MotionEvent.ACTION_MOVE, startX + (endX - startX) * step / 20)
        }
        send(MotionEvent.ACTION_UP, endX)
    }

    private fun RecyclerView.settle() {
        repeat(50) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            draw(Canvas(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)))
            Thread.sleep(5)
        }
    }

    /** Fails while ItemTouchHelper still holds a swiped item that it keeps drawing swiped out. */
    private fun RecyclerView.assertNoSwipeLeftOver() {
        for (i in 0 until itemDecorationCount) {
            val decoration = getItemDecorationAt(i)
            if (decoration !is ItemTouchHelper) continue
            for (name in listOf("mRecoverAnimations", "mPendingCleanup")) {
                val field = ItemTouchHelper::class.java.getDeclaredField(name).apply { isAccessible = true }
                assertEquals(name, 0, (field.get(decoration) as List<*>).size)
            }
        }
        for (i in 0 until childCount) {
            assertEquals("item $i translationX", 0f, getChildAt(i).translationX)
        }
    }

    @Test
    fun swipedItemSlidesBackAfterTheAction() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val list = activity.findViewById<RecyclerView>(R.id.articleList)
                waitUntil { list.childCount == 2 }

                list.swipe(0, -0.9f)
                list.settle()

                assertTrue(ArticleRepository.get(context).findByUrl("https://www.golem.de/a.html")!!.isRead)
                assertEquals(2, list.childCount)
                list.assertNoSwipeLeftOver()

                list.swipe(1, 0.9f)
                list.settle()

                assertTrue(ArticleRepository.get(context).findByUrl("https://www.golem.de/b.html")!!.isStarred)
                list.assertNoSwipeLeftOver()

                // A short drag does nothing and also slides back.
                list.swipe(1, -0.15f)
                list.settle()

                assertFalse(ArticleRepository.get(context).findByUrl("https://www.golem.de/b.html")!!.isRead)
                list.assertNoSwipeLeftOver()
            }
        }
    }

    private fun insertMany() {
        for (i in 1..40) insert("https://www.golem.de/many$i.html", "Artikel $i", 10_000L + i)
    }

    private fun RecyclerView.firstVisible(): Int =
        (layoutManager as androidx.recyclerview.widget.LinearLayoutManager).findFirstVisibleItemPosition()

    private fun scrolledList(scenario: ActivityScenario<MainActivity>): Int {
        var position = -1
        scenario.onActivity { activity ->
            val list = activity.findViewById<RecyclerView>(R.id.articleList)
            waitUntil { list.childCount > 0 }
            list.scrollToPosition(20)
            list.settle()
            position = list.firstVisible()
        }
        assertTrue("scrolled down, at $position", position > 5)
        return position
    }

    @Test
    fun keepsPositionWhenComingBackToTheList() {
        insertMany()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val position = scrolledList(scenario)

            // Like opening an article or minimizing the app, then coming back.
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)

            scenario.onActivity { activity ->
                val list = activity.findViewById<RecyclerView>(R.id.articleList)
                list.settle()
                assertEquals(position, list.firstVisible())
            }
        }
    }

    @Test
    fun keepsTheSameArticleInViewWhenARefreshAddsNewerOnes() {
        insertMany()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val position = scrolledList(scenario)
            var firstTitle = ""
            scenario.onActivity { activity ->
                val list = activity.findViewById<RecyclerView>(R.id.articleList)
                firstTitle = list.getChildAt(0).findViewById<TextView>(R.id.articleTitle).text.toString()
            }

            // Like the automatic refresh on returning to the app bringing three new articles.
            for (i in 1..3) insert("https://www.golem.de/new$i.html", "Neu $i", 100_000L + i)
            ArticleRepository.get(context).articlesUpdated()

            scenario.onActivity { activity ->
                val list = activity.findViewById<RecyclerView>(R.id.articleList)
                waitUntil { list.adapter!!.itemCount == 45 }
                list.settle()
                assertEquals(position + 3, list.firstVisible())
                assertEquals(firstTitle, list.getChildAt(0).findViewById<TextView>(R.id.articleTitle).text.toString())
            }
        }
    }

    @Test
    fun upButtonReturnsToTheOpenListInsteadOfStartingANewOne() {
        val opened = Intent(context, ArticleView::class.java)
            .setData(Uri.parse("https://www.golem.de/many1.html"))
        ActivityScenario.launch<ArticleView>(opened).use { scenario ->
            scenario.onActivity { activity ->
                // Opened from the list: Up just closes the article, like Back.
                shadowOf(activity).setIsTaskRoot(false)
                assertFalse(activity.supportShouldUpRecreateTask(activity.supportParentActivityIntent!!))
                assertTrue(activity.onSupportNavigateUp())
                assertTrue(activity.isFinishing)
                assertNull(shadowOf(activity).nextStartedActivity)
            }
        }
    }

    @Test
    fun aNewListScreenContinuesWhereTheLastOneWasLeft() {
        insertMany()
        val position = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scrolledList(scenario).also {
                scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
            }
        }

        // Like Up starting a fresh list screen in the same app process.
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val list = activity.findViewById<RecyclerView>(R.id.articleList)
                waitUntil { list.childCount > 0 }
                list.settle()
                assertEquals(position, list.firstVisible())
            }
        }
    }

    @Test
    fun keepsTheArticleInViewWhenARefreshRanWhileAway() {
        insertMany()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val position = scrolledList(scenario)
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)

            // Newer articles arrive while the article screen is open.
            for (i in 1..3) insert("https://www.golem.de/new$i.html", "Neu $i", 100_000L + i)

            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            scenario.onActivity { activity ->
                val list = activity.findViewById<RecyclerView>(R.id.articleList)
                waitUntil { list.adapter!!.itemCount == 45 }
                list.settle()
                assertEquals(position + 3, list.firstVisible())
            }
        }
    }

    @Test
    fun keepsPositionWhenTheActivityIsRecreated() {
        insertMany()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val position = scrolledList(scenario)

            // Like Android dropping the minimized app and restoring it.
            scenario.recreate()

            scenario.onActivity { activity ->
                val list = activity.findViewById<RecyclerView>(R.id.articleList)
                waitUntil { list.childCount > 0 }
                list.settle()
                assertEquals(position, list.firstVisible())
            }
        }
    }

    @Test
    fun hideReadFilterRemovesReadArticlesAndExplainsAnEmptyList() {
        ArticleRepository.get(context).setRead("https://www.golem.de/a.html", true)
        ArticleRepository.get(context).setRead("https://www.golem.de/b.html", true)
        ArticleFilter(hideRead = true).save(PreferenceManager.getDefaultSharedPreferences(context))

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val empty = activity.findViewById<TextView>(R.id.emptyText)
                waitUntil { empty.visibility == View.VISIBLE }
                assertEquals(context.getString(R.string.empty_filtered), empty.text.toString())
                assertFalse(activity.findViewById<RecyclerView>(R.id.articleList).childCount > 0)
            }
        }
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land")
    fun welcomePanelCreditsTheOriginalAuthorWithALink() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val credits = activity.findViewById<TextView>(R.id.welcomeThanks)
                val links = (credits.text as Spanned).getSpans(0, credits.text.length, URLSpan::class.java)
                assertEquals(listOf("https://github.com/eknoes"), links.map { it.url })
            }
        }
    }

    @Test
    fun hideReadFilterKeepsAnArticleMarkedReadInTheListForAWhile() {
        ArticleFilter(hideRead = true).save(PreferenceManager.getDefaultSharedPreferences(context))

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val list = activity.findViewById<RecyclerView>(R.id.articleList)
                waitUntil { list.childCount == 2 }

                ArticleRepository.get(context).setRead("https://www.golem.de/a.html", true)
                // Shown dimmed as read, but still in the list.
                waitUntil { list.isShownRead(0) }
                assertEquals(2, list.adapter!!.itemCount)

                idleFor(ArticleListFragment.KEEP_READ_MILLIS - 60_000)
                assertEquals(2, list.adapter!!.itemCount)
                idleFor(61_000)
                waitUntil { list.adapter!!.itemCount == 1 }
            }
        }
    }

    @Test
    fun hideReadFilterCountsFromTheReturnToTheList() {
        ArticleFilter(hideRead = true).save(PreferenceManager.getDefaultSharedPreferences(context))

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                waitUntil { activity.findViewById<RecyclerView>(R.id.articleList).childCount == 2 }
            }

            // Away from the list (for example reading the article) for longer than it keeps one.
            scenario.moveToState(Lifecycle.State.CREATED)
            ArticleRepository.get(context).setRead("https://www.golem.de/a.html", true)
            idleFor(ArticleListFragment.KEEP_READ_MILLIS + 60_000)
            scenario.moveToState(Lifecycle.State.RESUMED)

            scenario.onActivity { activity ->
                val list = activity.findViewById<RecyclerView>(R.id.articleList)
                waitUntil { list.isShownRead(0) }
                assertEquals(2, list.adapter!!.itemCount)

                idleFor(ArticleListFragment.KEEP_READ_MILLIS + 1000)
                waitUntil { list.adapter!!.itemCount == 1 }
            }
        }
    }

    @Test
    fun keptReadKeepsArticlesShownUnreadAndCountsFromTheLoadThatFindsThemRead() {
        fun article(id: Int, read: Boolean) = Article().apply { this.id = id; isRead = read }
        val kept = ArticleListFragment.KeptRead()
        val minute = 60_000L

        // Article 2 was already read when first shown: the filter hides it straight away.
        kept.shown(listOf(article(1, false), article(2, true)), 0)
        assertEquals(setOf(1), kept.keep(0))
        assertNull(kept.firstExpiry())

        // Article 1 is found read much later: its time starts at that load.
        kept.shown(listOf(article(1, true)), 60 * minute)
        assertEquals(60 * minute + ArticleListFragment.KEEP_READ_MILLIS, kept.firstExpiry())
        assertEquals(setOf(1), kept.keep(60 * minute + ArticleListFragment.KEEP_READ_MILLIS - 1))
        kept.shown(listOf(article(1, true)), 61 * minute)
        assertEquals(emptySet<Int>(), kept.keep(60 * minute + ArticleListFragment.KEEP_READ_MILLIS))
    }

    private fun idleFor(millis: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
    }

    /** Whether the item at [position] is shown dimmed, as read articles are. */
    private fun RecyclerView.isShownRead(position: Int) =
        findViewHolderForAdapterPosition(position)?.itemView
            ?.findViewById<TextView>(R.id.articleTitle)?.alpha == 0.5f
}
