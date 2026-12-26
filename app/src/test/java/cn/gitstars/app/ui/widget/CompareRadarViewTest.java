package cn.gitstars.app.ui.widget;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CompareRadarViewTest {
    private static final int[] FIVE = {0, 25, 50, 75, 100};

    @Test public void acceptsTwoThroughFourCompleteSeriesIncludingEndpoints() {
        assertTrue(CompareRadarView.valid(new String[]{"a", "b"}, new int[][]{FIVE, FIVE}));
        assertTrue(CompareRadarView.valid(new String[]{"a", "b", "c"}, new int[][]{FIVE, FIVE, FIVE}));
        assertTrue(CompareRadarView.valid(new String[]{"a", "b", "c", "d"},
                new int[][]{FIVE, FIVE, FIVE, FIVE}));
    }

    @Test public void missingOrInvalidEvidenceUsesEmptyState() {
        String[] names = {"a", "b"};
        assertFalse(CompareRadarView.valid(null, null));
        assertFalse(CompareRadarView.valid(new String[]{"a"}, new int[][]{FIVE}));
        assertFalse(CompareRadarView.valid(new String[]{"a", "b", "c", "d", "e"},
                new int[][]{FIVE, FIVE, FIVE, FIVE, FIVE}));
        assertFalse(CompareRadarView.valid(names, new int[][]{FIVE}));
        assertFalse(CompareRadarView.valid(names, new int[][]{FIVE, null}));
        assertFalse(CompareRadarView.valid(names, new int[][]{FIVE, {1, 2, 3, 4}}));
        assertFalse(CompareRadarView.valid(names, new int[][]{FIVE, {-1, 2, 3, 4, 5}}));
        assertFalse(CompareRadarView.valid(names, new int[][]{FIVE, {1, 2, 3, 4, 101}}));
        assertFalse(CompareRadarView.valid(new String[]{"a", " "}, new int[][]{FIVE, FIVE}));
    }
}
