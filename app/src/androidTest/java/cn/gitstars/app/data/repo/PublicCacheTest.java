package cn.gitstars.app.data.repo;

import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteConstraintException;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;

import cn.gitstars.app.data.repo.RankRepository.Snapshot;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class PublicCacheTest {
    private static Repo project(int id) throws Exception {
        return RepoJson.ranking("[{\"id\":" + id + ",\"fullName\":\"fixture/p" + id + "\"}]").get(0);
    }

    @Test public void sharedSnapshotRetainsOrderAndDuplicateInsertRollsBack() throws Exception {
        try (PublicCache db = new PublicCache(ApplicationProvider.getApplicationContext(), null)) {
            Repo one = project(1), two = project(2);
            Snapshot first = new Snapshot(java.util.Arrays.asList(two, one), 100);
            db.write(Rank.TOTAL, first);
            db.write(Rank.NEW, new Snapshot(java.util.Collections.singletonList(one), 200));
            assertEquals(first, db.read(Rank.TOTAL, 300));
            Snapshot invalid = new Snapshot(java.util.Arrays.asList(two, two), 400);
            assertThrows(SQLiteConstraintException.class, () -> db.write(Rank.TOTAL, invalid));
            assertEquals(first, db.read(Rank.TOTAL, 500));
            Snapshot empty = new Snapshot(java.util.Collections.emptyList(), 600);
            db.write(Rank.NEW, empty);
            assertEquals(empty, db.read(Rank.NEW, 700));
            assertEquals(first, db.read(Rank.TOTAL, 800));
            assertNull(db.read(Rank.ACTIVE, 900));
        }
    }

    @Test public void readTouchesRecencyAndOverflowEvictsOnlyLeastRecentlyAccessed() throws Exception {
        try (PublicCache db = new PublicCache(ApplicationProvider.getApplicationContext(), null)) {
            Snapshot protectedPage = new Snapshot(java.util.Collections.singletonList(project(1)), 1);
            db.write(Rank.TOTAL, protectedPage);
            db.write(Rank.NEW, new Snapshot(java.util.Collections.singletonList(project(2)), 2));
            for (int i = 3; i <= 500; i += 20) {
                List<Repo> items = new ArrayList<>();
                for (int j = i; j < i + 20 && j <= 500; j++) items.add(project(j));
                db.write(Rank.WEEKLY, new Snapshot(items, i));
            }
            assertEquals(500, DatabaseUtils.queryNumEntries(db.getReadableDatabase(), "repos"));
            assertEquals(protectedPage, db.read(Rank.TOTAL, 501));
            db.write(Rank.ACTIVE, new Snapshot(java.util.Collections.singletonList(project(501)), 502));
            assertEquals(500, DatabaseUtils.queryNumEntries(db.getReadableDatabase(), "repos"));
            assertEquals(protectedPage, db.read(Rank.TOTAL, 503));
            assertNull(db.read(Rank.NEW, 504));
            assertEquals(0, DatabaseUtils.queryNumEntries(db.getReadableDatabase(), "entries",
                    "fullName=?", new String[]{"fixture/p2"}));
            assertEquals(501, db.read(Rank.ACTIVE, 505).items().get(0).id());
        }
    }
}
