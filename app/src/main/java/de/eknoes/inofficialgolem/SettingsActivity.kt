package de.eknoes.inofficialgolem

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceManager
import androidx.preference.SwitchPreferenceCompat
import de.eknoes.inofficialgolem.ArticleFragment.FORCE_WEBVIEW
import de.eknoes.inofficialgolem.ArticleFragment.NO_ARTICLE


class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        EdgeToEdgeHelper.enable(this)
        setContentView(R.layout.settings_activity)
        EdgeToEdgeHelper.applyInsets(findViewById(android.R.id.content),
            findViewById(R.id.app_bar), findViewById(R.id.settings))
        setSupportActionBar(findViewById(R.id.toolbar))
        supportFragmentManager
            .beginTransaction()
            .replace(R.id.settings, SettingsFragment())
            .commit()
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
    }

    /** Up returns to the open list like Back, so the list keeps its scroll position (see ArticleView). */
    override fun onSupportNavigateUp(): Boolean {
        val upIntent = supportParentActivityIntent
        if (isTaskRoot || upIntent == null || supportShouldUpRecreateTask(upIntent)) return super.onSupportNavigateUp()
        finish()
        return true
    }

    class SettingsFragment : PreferenceFragmentCompat() {
        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            // Before the list reads its value, so it shows a value moved from the old slider.
            ArticleLimit.migrate(PreferenceManager.getDefaultSharedPreferences(requireContext()))
            setPreferencesFromResource(R.xml.preferences, rootKey)

            setUpExcludePatterns()
            findPreference<ListPreference>(ArticleLimit.PREF_KEY)?.setSummaryProvider { preference ->
                val limit = ArticleLimit.parse((preference as ListPreference).value)
                if (limit == ArticleLimit.NO_LIMIT) getString(R.string.pref_article_limit_sum_all)
                else getString(R.string.pref_article_limit_sum, limit.toString())
            }

            findPreference<Preference>("app_version")?.summary = versionSummary()
            findPreference<Preference>("start_contact")?.summary =
                getString(R.string.pref_contact_sum, getString(R.string.contact_email))

            val aboKey = findPreference<EditTextPreference>("abo_key")
            aboKey?.setOnPreferenceChangeListener { _: Preference, _: Any ->
                PreferenceManager.getDefaultSharedPreferences(requireContext()).edit().putLong("last_refresh", 0).apply()
                true
            }
        }

        /** The version name and code, plus the build type for builds other than release. */
        private fun versionSummary(): String {
            val version = getString(R.string.pref_version_sum, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
            return if (BuildConfig.BUILD_TYPE == "release") version else "$version · ${BuildConfig.BUILD_TYPE}"
        }

        private fun setUpExcludePatterns() {
            val regex = findPreference<SwitchPreferenceCompat>(ExcludeFilter.PREF_REGEX) ?: return
            val fields = ExcludeFilter.Field.entries.mapNotNull { findPreference<EditTextPreference>(it.prefKey) }

            for (patterns in fields) {
                patterns.setOnBindEditTextListener { editText ->
                    editText.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    editText.isSingleLine = false
                    editText.minLines = 3
                    editText.setSelection(editText.text.length)
                }
                updateExcludeSummary(patterns, patterns.text, regex.isChecked)
                patterns.setOnPreferenceChangeListener { _, newValue ->
                    updateExcludeSummary(patterns, newValue as String?, regex.isChecked)
                    true
                }
            }
            regex.setOnPreferenceChangeListener { _, newValue ->
                fields.forEach { updateExcludeSummary(it, it.text, newValue as Boolean) }
                true
            }
        }

        private fun updateExcludeSummary(preference: Preference, text: String?, regex: Boolean) {
            val patterns = PatternList.parse(text, regex)
            val summary = StringBuilder(
                if (patterns.patternCount == 0 && patterns.invalidPatterns.isEmpty()) getString(R.string.pref_exclude_none)
                else resources.getQuantityString(R.plurals.pref_exclude_count, patterns.patternCount, patterns.patternCount)
            )
            for (invalid in patterns.invalidPatterns) {
                summary.append('\n').append(getString(R.string.pref_exclude_invalid, invalid))
            }
            preference.summary = summary
        }

        override fun onPreferenceTreeClick(preference: Preference): Boolean {
            when (preference.key) {
                "choose_layout" -> {
                    val intent = Intent(context, ArticleView::class.java)
                    intent.setData(Uri.parse("https://www.golem.de/sonstiges/ansicht/"))
                    intent.putExtra(FORCE_WEBVIEW, true)
                    intent.putExtra(NO_ARTICLE, true)
                    startActivity(intent)
                    return true
                }

                "how_to_key" -> {
                    val intent = Intent(context, ArticleView::class.java)
                    intent.setData(Uri.parse("https://account.golem.de/product/subscription"))
                    intent.putExtra(FORCE_WEBVIEW, true)
                    intent.putExtra(NO_ARTICLE, true)
                    startActivity(intent)
                    return true
                }

                "how_to_darkmode" -> {
                    val intent = Intent(context, ArticleView::class.java)
                    intent.setData(Uri.parse("https://account.golem.de/product/subscription#videotype1"))
                    intent.putExtra(FORCE_WEBVIEW, true)
                    intent.putExtra(NO_ARTICLE, true)
                    startActivity(intent)
                    return true
                }

                "github" -> {
                    val intent = Intent(Intent.ACTION_VIEW)
                    intent.data = Uri.parse("https://github.com/WalterWolf49/golem-android-reader/issues")
                    startActivity(intent)
                    return true
                }

                "start_contact" -> {
                    val intent = Intent(Intent.ACTION_SENDTO).apply {
                        data = Uri.parse("mailto:" + getString(R.string.contact_email))
                        putExtra(Intent.EXTRA_SUBJECT, "Unofficial Golem Reader")
                    }
                    startActivity(Intent.createChooser(intent, getString(R.string.sendMail)))
                    return true
                }

                "website" -> {
                    val intent = Intent(Intent.ACTION_VIEW)
                    intent.data = Uri.parse(getString(R.string.website_url))
                    startActivity(intent)
                    return true
                }

                "join_beta" -> {
                    val intent = Intent(Intent.ACTION_VIEW)
                    intent.data = Uri.parse("https://play.google.com/apps/testing/" + BuildConfig.APPLICATION_ID)
                    startActivity(intent)
                    return true
                }

                "privacy" -> {
                    val intent = Intent(context, ArticleView::class.java)
                    intent.setData(Uri.parse("https://walterwolf49.github.io/golem-android-reader/privacy.html"))
                    intent.putExtra(FORCE_WEBVIEW, true)
                    intent.putExtra(NO_ARTICLE, true)
                    startActivity(intent)
                    return true
                }

                "open_imprint" -> {
                    val intent = Intent(context, ArticleView::class.java)
                    intent.setData(Uri.parse("https://www.golem.de/sonstiges/impressum.html"))
                    startActivity(intent)
                    return true
                }
            }

            return super.onPreferenceTreeClick(preference)
        }

    }
}