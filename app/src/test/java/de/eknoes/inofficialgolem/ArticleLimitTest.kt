package de.eknoes.inofficialgolem

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.ListPreference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceManager
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class ArticleLimitTest {

    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        prefs = PreferenceManager.getDefaultSharedPreferences(context)
        prefs.edit().clear().commit()
    }

    @Test
    fun defaultsTo200() {
        assertEquals(200, ArticleLimit.fromPreferences(prefs))
    }

    @Test
    fun readsChoicesAndUnlimited() {
        prefs.edit().putString(ArticleLimit.PREF_KEY, "2000").commit()
        assertEquals(2000, ArticleLimit.fromPreferences(prefs))
        prefs.edit().putString(ArticleLimit.PREF_KEY, ArticleLimit.UNLIMITED).commit()
        assertEquals(ArticleLimit.NO_LIMIT, ArticleLimit.fromPreferences(prefs))
        prefs.edit().putString(ArticleLimit.PREF_KEY, "nonsense").commit()
        assertEquals(200, ArticleLimit.fromPreferences(prefs))
    }

    @Test
    fun oldSliderValueRoundsUpToTheNextChoice() {
        fun migrated(old: Int): Int {
            prefs.edit().clear().putInt("article_limit", old).commit()
            val limit = ArticleLimit.fromPreferences(prefs)
            assertFalse(prefs.contains("article_limit"))
            return limit
        }
        assertEquals(50, migrated(0))
        assertEquals(50, migrated(50))
        assertEquals(100, migrated(73))
        assertEquals(200, migrated(150))
        assertEquals(200, migrated(200))
    }

    @Test
    fun newValueWinsOverOldSliderValue() {
        prefs.edit().putInt("article_limit", 30).putString(ArticleLimit.PREF_KEY, "1000").commit()
        assertEquals(1000, ArticleLimit.fromPreferences(prefs))
        assertFalse(prefs.contains("article_limit"))
    }

    @Test
    fun settingsShowMigratedValueAndSummary() {
        prefs.edit().putInt("article_limit", 120).commit()

        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val fragment = activity.supportFragmentManager.findFragmentById(R.id.settings) as PreferenceFragmentCompat
                val preference = fragment.findPreference<ListPreference>(ArticleLimit.PREF_KEY)!!
                assertEquals("200", preference.value)
                assertEquals(context.getString(R.string.pref_article_limit_sum, "200"), preference.summary.toString())

                preference.value = ArticleLimit.UNLIMITED
                assertEquals(context.getString(R.string.pref_article_limit_sum_all), preference.summary.toString())
            }
        }
    }
}
