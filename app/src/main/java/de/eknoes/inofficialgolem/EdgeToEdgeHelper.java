package de.eknoes.inofficialgolem;

import android.graphics.Color;
import android.view.View;

import androidx.activity.ComponentActivity;
import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

/**
 * Edge-to-edge support. Apps targeting Android 15+ are always drawn behind the
 * status and navigation bars, so each screen has to move its own content out of the way.
 */
final class EdgeToEdgeHelper {

    // Scrims for the 3-button navigation bar, matching androidx.activity's defaults.
    private static final int LIGHT_SCRIM = Color.argb(0xe6, 0xFF, 0xFF, 0xFF);
    private static final int DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b);

    private EdgeToEdgeHelper() {
    }

    /**
     * Draw the activity edge-to-edge. The toolbar is dark in both day and night themes,
     * so the status bar always gets light icons; the navigation bar follows the theme.
     * Call after super.onCreate() and before setContentView().
     */
    static void enable(ComponentActivity activity) {
        EdgeToEdge.enable(activity,
                SystemBarStyle.dark(Color.TRANSPARENT),
                SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM));
    }

    /**
     * Pad {@code appBar} below the status bar (its background then fills the status bar area)
     * and pad {@code content} above the navigation bar. Both get side padding for landscape
     * navigation bars and display cutouts. Insets are consumed at {@code root}.
     */
    static void applyInsets(View root, @Nullable View appBar, View content) {
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            if (appBar != null) {
                appBar.setPadding(bars.left, bars.top, bars.right, 0);
                content.setPadding(bars.left, 0, bars.right, bars.bottom);
            } else {
                content.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            }
            return WindowInsetsCompat.CONSUMED;
        });
    }
}
