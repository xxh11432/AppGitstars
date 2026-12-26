package cn.gitstars.app.data.repo;

import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;

import cn.gitstars.app.data.repo.RankRepository.Snapshot;
import cn.gitstars.app.data.interview.InterviewSql;
import cn.gitstars.app.network.Problem;

/** Shared v2 device database. The original filename and v1 rank tables are retained. */
public final class PublicCache extends SQLiteOpenHelper implements RankRepository.Cache {
    public static final String FILE = "public-ranks.db";
    private final Context app;

    public PublicCache(Context context, String name) {
        super(context.getApplicationContext(), name, null, 2);
        app = context.getApplicationContext();
    }

    @Override public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        createRanks(db);
        createEcosystem(db);
    }

    static void createRanks(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE repos(fullName TEXT PRIMARY KEY, snapshot TEXT NOT NULL,"
                + " accessedAt INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX repo_access ON repos(accessedAt)");
        db.execSQL("CREATE TABLE ranks(type TEXT PRIMARY KEY, fetchedAt INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE entries(type TEXT REFERENCES ranks(type) ON DELETE CASCADE,"
                + " position INTEGER NOT NULL, fullName TEXT REFERENCES repos(fullName) ON DELETE CASCADE,"
                + " PRIMARY KEY(type, position), UNIQUE(type, fullName))");
        db.execSQL("CREATE INDEX repo_entries ON entries(fullName)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) createEcosystem(db);
    }

    private static void createEcosystem(SQLiteDatabase db) {
        db.execSQL("""
                CREATE TABLE skill_bookmarks(fullName TEXT PRIMARY KEY COLLATE NOCASE, repoId INTEGER,
                snapshot TEXT, savedAt INTEGER NOT NULL, syncState INTEGER NOT NULL DEFAULT 0)
                """);
        db.execSQL("""
                CREATE TABLE interview_banks(id TEXT PRIMARY KEY, name TEXT NOT NULL, category TEXT,
                tabGroup TEXT, tagsJson TEXT, iconKey TEXT, colorKey TEXT, description TEXT,
                sortOrder INTEGER NOT NULL DEFAULT 0)
                """);
        db.execSQL("""
                CREATE TABLE interview_questions(id TEXT PRIMARY KEY,
                bankId TEXT NOT NULL REFERENCES interview_banks(id) ON DELETE CASCADE,
                seq INTEGER NOT NULL, title TEXT NOT NULL, difficulty TEXT, isFeatured INTEGER NOT NULL DEFAULT 0,
                sourceKind TEXT, tagsJson TEXT, quickAnswer TEXT, bulletsJson TEXT, codeSnippet TEXT,
                followUp TEXT, oralChecklistJson TEXT, repoFullName TEXT)
                """);
        db.execSQL("CREATE INDEX question_order ON interview_questions(bankId, seq)");
        db.execSQL("""
                CREATE TABLE interview_progress(
                questionId TEXT PRIMARY KEY REFERENCES interview_questions(id) ON DELETE CASCADE,
                bankId TEXT NOT NULL, favorite INTEGER NOT NULL DEFAULT 0, flagged INTEGER NOT NULL DEFAULT 0,
                mastery TEXT NOT NULL DEFAULT 'NONE', checkedPointsJson TEXT, updatedAt INTEGER NOT NULL,
                syncState INTEGER NOT NULL DEFAULT 0)
                """);
        db.execSQL("CREATE INDEX progress_bank ON interview_progress(bankId)");
        db.execSQL("""
                CREATE TABLE interview_meta(metaKey TEXT PRIMARY KEY, metaValue TEXT NOT NULL, updatedAt INTEGER NOT NULL)
                """);
        // Inactive device profiles are kept separately so a new login cannot upload another user's edits.
        for (String table : new String[]{"skill_bookmarks", "interview_progress", "interview_meta"}) {
            db.execSQL("CREATE TABLE profiles_" + table + " AS SELECT 0 AS profile,* FROM " + table + " WHERE 0");
        }
        db.execSQL("""
                CREATE TABLE repo_star_history(fullName TEXT NOT NULL COLLATE NOCASE, rangeDays INTEGER NOT NULL,
                pointsJson TEXT NOT NULL, fetchedAt INTEGER NOT NULL, PRIMARY KEY(fullName, rangeDays))
                """);
    }

    @Override public void onOpen(SQLiteDatabase db) {
        super.onOpen(db);
        InterviewSql.initialize(db, app);
    }

    @Override public Snapshot read(Rank rank, long now) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        String[] key = {rank.type};
        try {
            long fetchedAt;
            try (Cursor meta = db.rawQuery("SELECT fetchedAt FROM ranks WHERE type=?", key)) {
                if (!meta.moveToFirst()) return null;
                fetchedAt = meta.getLong(0);
            }
            List<Repo> rows = new ArrayList<>();
            try (Cursor cursor = db.rawQuery("SELECT snapshot FROM entries JOIN repos USING(fullName)"
                    + " WHERE type=? ORDER BY position", key)) {
                while (cursor.moveToNext()) {
                    rows.add(RepoJson.parse(JsonParser.parseString(cursor.getString(0))));
                }
            } catch (Problem malformed) {
                return null;
            }
            db.execSQL("UPDATE repos SET accessedAt=? WHERE fullName IN"
                    + " (SELECT fullName FROM entries WHERE type=?)", new Object[]{now, rank.type});
            db.setTransactionSuccessful();
            return new Snapshot(rows, fetchedAt);
        } finally {
            db.endTransaction();
        }
    }

    @Override public void write(Rank rank, Snapshot data) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            // REPLACE cascades only this rank's old entries. Preserve snapshots shared by other ranks.
            db.execSQL("INSERT OR REPLACE INTO ranks VALUES(?,?)", new Object[]{rank.type, data.fetchedAt()});
            int position = 0;
            for (Repo repo : data.items()) {
                db.execSQL("INSERT OR IGNORE INTO repos VALUES(?, '', ?)",
                        new Object[]{repo.fullName(), data.fetchedAt()});
                db.execSQL("UPDATE repos SET snapshot=?, accessedAt=? WHERE fullName=?",
                        new Object[]{RepoJson.snapshot(repo), data.fetchedAt(), repo.fullName()});
                db.execSQL("INSERT INTO entries VALUES(?,?,?)",
                        new Object[]{rank.type, position++, repo.fullName()});
            }
            long overflow = evictionCount(DatabaseUtils.queryNumEntries(db, "repos"));
            if (overflow > 0) {
                // Invalidate any affected rank as a whole so partial results never appear complete.
                String oldest = "SELECT fullName FROM repos ORDER BY accessedAt, rowid LIMIT ?";
                Object[] limit = {overflow};
                db.execSQL("DELETE FROM ranks WHERE type IN (SELECT type FROM entries WHERE fullName IN ("
                        + oldest + "))", limit);
                db.execSQL("DELETE FROM repos WHERE fullName IN (" + oldest + ")", limit);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    static long evictionCount(long size) {
        return Math.max(0, size - 500);
    }
}
