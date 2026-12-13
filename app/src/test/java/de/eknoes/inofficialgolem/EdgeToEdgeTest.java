package de.eknoes.inofficialgolem;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.webkit.WebView;

import androidx.activity.ComponentActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowWebView;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 36)
public class EdgeToEdgeTest {

    private static final int STATUS_BAR = 63;
    private static final int NAV_BAR = 48;

    /** Simulates the system dispatching status/navigation bar insets to the activity's content. */
    private static void dispatchInsets(Activity activity, Insets systemBars, Insets cutout) {
        WindowInsetsCompat insets = new WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.systemBars(), systemBars)
                .setInsets(WindowInsetsCompat.Type.displayCutout(), cutout)
                .build();
        ViewCompat.dispatchApplyWindowInsets(activity.findViewById(android.R.id.content), insets);
    }

    private static void assertPadding(View v, int left, int top, int right, int bottom) {
        assertEquals("left", left, v.getPaddingLeft());
        assertEquals("top", top, v.getPaddingTop());
        assertEquals("right", right, v.getPaddingRight());
        assertEquals("bottom", bottom, v.getPaddingBottom());
    }

    private static void assertBarsApplied(Activity a, int contentId) {
        dispatchInsets(a, Insets.of(0, STATUS_BAR, 0, NAV_BAR), Insets.NONE);
        assertPadding(a.findViewById(R.id.app_bar), 0, STATUS_BAR, 0, 0);
        assertPadding(a.findViewById(contentId), 0, 0, 0, NAV_BAR);
    }

    private static Intent articleIntent() {
        Intent intent = new Intent(ApplicationProvider.getApplicationContext(), ArticleView.class);
        intent.setData(Uri.parse("https://www.golem.de/sonstiges/impressum.html"));
        intent.putExtra(ArticleFragment.FORCE_WEBVIEW, true);
        intent.putExtra(ArticleFragment.NO_ARTICLE, true);
        return intent;
    }

    @Test
    public void mainActivity_appliesSystemBarInsets() {
        try (ActivityScenario<MainActivity> s = ActivityScenario.launch(MainActivity.class)) {
            s.onActivity(a -> assertBarsApplied(a, R.id.main_content));
        }
    }

    @Test
    @Config(qualifiers = "w1000dp-h600dp-land")
    public void mainActivity_twoPaneLandscape_appliesSideInsets() {
        try (ActivityScenario<MainActivity> s = ActivityScenario.launch(MainActivity.class)) {
            s.onActivity(a -> {
                assertTrue(a.getResources().getBoolean(R.bool.twoPaneMode));
                // Landscape: status bar on top, navigation bar on the right, camera cutout on the left.
                dispatchInsets(a, Insets.of(0, STATUS_BAR, NAV_BAR, 0), Insets.of(80, 0, 0, 0));
                assertPadding(a.findViewById(R.id.app_bar), 80, STATUS_BAR, NAV_BAR, 0);
                assertPadding(a.findViewById(R.id.main_content), 80, 0, NAV_BAR, 0);
            });
        }
    }

    @Test
    public void articleView_appliesSystemBarInsets() {
        try (ActivityScenario<ArticleView> s = ActivityScenario.launch(articleIntent())) {
            s.onActivity(a -> assertBarsApplied(a, R.id.articleFragment));
        }
    }

    @Test
    public void settingsActivity_hasToolbarAndAppliesSystemBarInsets() {
        try (ActivityScenario<SettingsActivity> s = ActivityScenario.launch(SettingsActivity.class)) {
            s.onActivity(a -> {
                assertTrue(a.getSupportActionBar() != null);
                assertBarsApplied(a, R.id.settings);
            });
        }
    }

    @Test
    public void articleView_backNavigatesWebViewHistoryBeforeLeaving() {
        try (ActivityScenario<ArticleView> s = ActivityScenario.launch(articleIntent())) {
            s.onActivity(a -> {
                WebView webView = a.findViewById(R.id.articleWebView);
                ShadowWebView shadow = shadowOf(webView);
                shadow.pushEntryToHistory("https://www.golem.de/a.html");
                shadow.pushEntryToHistory("https://www.golem.de/b.html");
                assertTrue(webView.canGoBack());

                pressBack(a);
                assertEquals(1, shadow.getGoBackInvocations());
                assertFalse(a.isFinishing());
            });
        }
    }

    @Test
    public void articleView_backWithoutHistoryFinishesActivity() {
        try (ActivityScenario<ArticleView> s = ActivityScenario.launch(articleIntent())) {
            s.onActivity(a -> {
                pressBack(a);
                assertTrue(a.isFinishing());
            });
        }
    }

    private static void pressBack(ComponentActivity a) {
        a.getOnBackPressedDispatcher().onBackPressed();
    }
}
