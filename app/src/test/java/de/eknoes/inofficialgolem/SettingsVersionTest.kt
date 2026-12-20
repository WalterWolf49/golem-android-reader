package de.eknoes.inofficialgolem

import android.content.Context
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class SettingsVersionTest {

    @Test
    fun versionIsFirstInContactAndInfo() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val fragment = activity.supportFragmentManager.findFragmentById(R.id.settings) as PreferenceFragmentCompat
                val category = fragment.findPreference<PreferenceCategory>("info_category")!!
                val version: Preference = category.getPreference(0)

                assertEquals("app_version", version.key)
                assertFalse(version.isSelectable)
                val expected = context.getString(R.string.pref_version_sum, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE) +
                        if (BuildConfig.BUILD_TYPE == "release") "" else " · ${BuildConfig.BUILD_TYPE}"
                assertEquals(expected, version.summary.toString())
            }
        }
    }
}
