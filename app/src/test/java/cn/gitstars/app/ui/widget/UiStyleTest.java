package cn.gitstars.app.ui.widget;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class UiStyleTest {
    @Test public void contextFreeAvatarsUseSixDistinctLegiblePairs() {
        Set<Integer> backgrounds = new HashSet<>();
        for (char c = 'a'; c <= 'z'; c++) {
            String key = "owner/" + c;
            int bg = UiStyle.avatarBackground(key);
            int fg = UiStyle.avatarForeground(key);
            backgrounds.add(bg);
            assertEquals(255, bg >>> 24);
            assertEquals(255, fg >>> 24);
            assertTrue((luminance(bg) + .05) / (luminance(fg) + .05) >= 5);
        }
        assertEquals(6, backgrounds.size());
    }

    private static double luminance(int rgb) {
        return .2126 * channel(rgb >> 16) + .7152 * channel(rgb >> 8) + .0722 * channel(rgb);
    }

    private static double channel(int component) {
        double value = (component & 255) / 255.0;
        return value <= .04045 ? value / 12.92 : Math.pow((value + .055) / 1.055, 2.4);
    }
}
