package cn.gitstars.app.data.repo;

import android.content.Context;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import cn.gitstars.app.data.interview.LocalInterviewRepository;
import cn.gitstars.app.data.skills.SkillBookmarks;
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

    @Test public void realV1FileMigratesRanksPreferencesAndPreservesSubsequentChanges() throws Exception {
        Context app = ApplicationProvider.getApplicationContext();
        String name = "instrumentation-v1-" + java.util.UUID.randomUUID() + ".db";
        var skills = app.getSharedPreferences(SkillBookmarks.FILE, Context.MODE_PRIVATE);
        var questions = app.getSharedPreferences(LocalInterviewRepository.FILE, Context.MODE_PRIVATE);
        Repo item = project(7);
        try {
            try (var db = app.openOrCreateDatabase(name, Context.MODE_PRIVATE, null)) {
                PublicCache.createRanks(db);
                db.execSQL("INSERT INTO repos VALUES(?,?,42)", new Object[]{item.fullName(), RepoJson.snapshot(item)});
                db.execSQL("INSERT INTO ranks VALUES('total',42)");
                db.execSQL("INSERT INTO entries VALUES('total',0,?)", new Object[]{item.fullName()});
                db.setVersion(1);
            }
            skills.edit().putString(item.fullName(), RepoJson.snapshot(item)).apply();
            questions.edit().putString("q:java-hot-equals", "true,true,MASTERED,3")
                    .putString("last", "java-hot/java-hot-equals").putString("dismissed", "java-hot/java-hot-equals")
                    .putString("position:java-hot", "java-hot-equals").putString("position:redis", "redis-persist").apply();
            try (var cache = new PublicCache(app, name)) {
                SQLiteDatabase db = cache.getWritableDatabase();
                assertEquals(2, db.getVersion());
                assertEquals(1, DatabaseUtils.longForQuery(db, "PRAGMA foreign_keys", null));
                assertEquals(new Snapshot(java.util.Collections.singletonList(item), 42), cache.read(Rank.TOTAL, 43));
                assertEquals(20, DatabaseUtils.queryNumEntries(db, "interview_banks"));
                assertEquals(80, DatabaseUtils.queryNumEntries(db, "interview_questions"));
                assertEquals(1, DatabaseUtils.queryNumEntries(db, "skill_bookmarks"));
                assertEquals(1, DatabaseUtils.queryNumEntries(db, "interview_progress",
                        "favorite=1 AND flagged=1 AND mastery='MASTERED' AND checkedPointsJson='[0,1]'", null));
                assertEquals(4, DatabaseUtils.queryNumEntries(db, "interview_meta",
                        "(metaKey='lastBankId' AND metaValue='java-hot') OR (metaKey='lastQuestionId' AND metaValue='java-hot-equals')"
                        + " OR (metaKey='position:redis' AND metaValue='redis-persist') OR (metaKey='resumeDismissed' AND metaValue='1')", null));
                db.delete("skill_bookmarks", null, null);
                db.execSQL("UPDATE interview_progress SET mastery='FUZZY'");
                db.execSQL("UPDATE interview_meta SET metaValue='1' WHERE metaKey='seedVersion'");
            }
            try (var reopened = new PublicCache(app, name)) {
                var db = reopened.getWritableDatabase();
                assertEquals(0, DatabaseUtils.queryNumEntries(db, "skill_bookmarks"));
                assertEquals(1, DatabaseUtils.queryNumEntries(db, "interview_progress", "mastery='FUZZY'", null));
                db.execSQL("DELETE FROM interview_banks WHERE id='java-hot'");
                assertEquals(0, DatabaseUtils.queryNumEntries(db, "interview_progress"));
                assertEquals(74, DatabaseUtils.queryNumEntries(db, "interview_questions"));
                assertEquals(1, DatabaseUtils.queryNumEntries(db, "entries"));
            }
        } finally {
            skills.edit().clear().apply();
            questions.edit().clear().apply();
            app.deleteDatabase(name);
        }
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
