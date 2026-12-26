package cn.gitstars.app.data.detail;

import android.database.DatabaseUtils;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;

import java.time.LocalDate;
import java.util.Arrays;

import cn.gitstars.app.data.repo.PublicCache;

import static org.junit.Assert.*;

public class StarHistoryTest {
    @Test public void boundedCacheKeepsRealPointsPerRange() {
        try (var cache = new PublicCache(ApplicationProvider.getApplicationContext(), null)) {
            var db = cache.getWritableDatabase();
            var points = Arrays.asList(new StarHistory.Point(LocalDate.of(2026, 1, 1), 8, 1, 0),
                    new StarHistory.Point(LocalDate.of(2026, 1, 5), 9, 1, 0));
            for (int i = 0; i <= 300; i++) new StarHistory("owner/p" + i, 7, points, false).cache(db);
            assertEquals(300, DatabaseUtils.queryNumEntries(db, "repo_star_history"));
            assertNull(StarHistory.read(db, "owner/p0", 7));
            assertNull(StarHistory.read(db, "owner/p300", 30));
            var saved = StarHistory.read(db, "owner/p300", 7);
            assertTrue(saved.cached());
            assertEquals(points, saved.points());
        }
    }
}
