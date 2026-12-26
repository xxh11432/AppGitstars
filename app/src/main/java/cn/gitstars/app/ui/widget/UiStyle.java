package cn.gitstars.app.ui.widget;

import android.content.Context;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.annotation.Nullable;

import cn.gitstars.app.R;

/** Shared repository identity and numeric typography. */
public final class UiStyle {
    // Legacy context-free call sites use the light pair. New views resolve the same pair in DayNight.
    private static final int[][] SWATCHES = {
            {0xFFE8F1EC, 0xFF1C4E3E, R.color.gs_sage_bg, R.color.gs_sage_fg},
            {0xFFE7EEF7, 0xFF1D3B61, R.color.gs_navy_bg, R.color.gs_navy_fg},
            {0xFFF9EBE4, 0xFF963B20, R.color.gs_clay_bg, R.color.gs_clay_fg},
            {0xFFE4F2F2, 0xFF165157, R.color.gs_teal_bg, R.color.gs_teal_fg},
            {0xFFFBF1D9, 0xFF825400, R.color.gs_amber_bg, R.color.gs_amber_fg},
            {0xFFECEAE4, 0xFF3B3A36, R.color.gs_slate_bg, R.color.gs_slate_fg}
    };

    private UiStyle() {}

    /** Use the repository part of owner/repo. Skip separators and preserve Unicode code points. */
    public static String monogram(@Nullable String key) {
        if (key == null) return "?";
        StringBuilder letters = new StringBuilder();
        for (int i = key.lastIndexOf('/') + 1; i < key.length(); ) {
            int cp = key.codePointAt(i);
            i += Character.charCount(cp);
            if (!Character.isLetterOrDigit(cp)) continue;
            if (letters.length() > 0) return letters.appendCodePoint(cp).toString();
            letters.appendCodePoint(Character.toUpperCase(cp));
        }
        return letters.length() == 0 ? "?" : letters.toString();
    }

    private static int[] swatch(String key) {
        return SWATCHES[Math.floorMod(key.hashCode(), SWATCHES.length)];
    }

    @ColorInt public static int avatarBackground(String key) { return swatch(key)[0]; }

    @ColorInt public static int avatarForeground(String key) { return swatch(key)[1]; }

    @ColorInt public static int avatarBackground(Context context, String key) {
        return context.getColor(swatch(key)[2]);
    }

    @ColorInt public static int avatarForeground(Context context, String key) {
        return context.getColor(swatch(key)[3]);
    }

    public static void tabular(TextView view) { view.setFontFeatureSettings("tnum"); }
}
