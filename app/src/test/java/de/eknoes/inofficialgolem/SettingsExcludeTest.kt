package de.eknoes.inofficialgolem

import android.content.Context
import androidx.preference.EditTextPreference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceManager
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class SettingsExcludeTest {

    @Test
    fun eachFieldHasItsOwnPatternsAndSummary() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .clear()
            .putString(ExcludeFilter.Field.TITLE.prefKey, "iphone\nanzeige")
            .putString(ExcludeFilter.Field.TEASER.prefKey, "([bad")
            .putBoolean(ExcludeFilter.PREF_REGEX, true)
            .commit()

        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val fragment = activity.supportFragmentManager.findFragmentById(R.id.settings) as PreferenceFragmentCompat
                fun summary(field: ExcludeFilter.Field) =
                    fragment.findPreference<EditTextPreference>(field.prefKey).let {
                        assertNotNull(field.name, it)
                        it!!.summary.toString()
                    }

                assertEquals(context.resources.getQuantityString(R.plurals.pref_exclude_count, 2, 2),
                    summary(ExcludeFilter.Field.TITLE))
                assertEquals(context.getString(R.string.pref_exclude_none), summary(ExcludeFilter.Field.SUBHEADING))
                assertEquals(context.resources.getQuantityString(R.plurals.pref_exclude_count, 0, 0) + "\n" +
                        context.getString(R.string.pref_exclude_invalid, "([bad"),
                    summary(ExcludeFilter.Field.TEASER))
            }
        }
    }
}
