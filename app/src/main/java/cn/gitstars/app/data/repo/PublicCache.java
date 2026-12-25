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
import cn.gitstars.app.network.Problem;

/** Only accepts the five fixed public ranks. No arbitrary cache keys, URLs or raw responses. */
final class PublicCache extends SQLiteOpenHelper implements RankRepository.Cache {
    PublicCache(Context context, String name) {
        super(context.getApplicationContext(), name, null, 1);
    }

    @Override public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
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
        throw new IllegalStateException("Missing public cache migration");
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
