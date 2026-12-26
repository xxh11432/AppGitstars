package cn.gitstars.app.data.skills;

import android.content.Context;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;

import cn.gitstars.app.GitStarsApp;

import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import cn.gitstars.app.data.DeviceStore;
import cn.gitstars.app.data.detail.SafeLinks;
import cn.gitstars.app.data.repo.Repo;
import cn.gitstars.app.data.repo.RepoJson;
import cn.gitstars.app.network.Problem;

/** A public snapshot keeps a saved item accessible offline and beyond the first page. */
public final class SkillBookmarks {
    public static final String FILE = "skill_bookmarks_v1";
    private final DeviceStore store;

    private final SQLiteDatabase db;
    private final GitStarsApp app;

    public SkillBookmarks(Context context) {
        app = GitStarsApp.from(context);
        db = app.database().getWritableDatabase();
        store = null;
    }

    public SkillBookmarks(DeviceStore store) {
        app = null;
        db = null;
        this.store = store;
    }

    public boolean contains(String name) {
        if (db != null) return SafeLinks.validName(name) && DatabaseUtils.queryNumEntries(db, "skill_bookmarks",
                "fullName=? AND snapshot IS NOT NULL", new String[]{name}) > 0;
        return SafeLinks.validName(name) && !store.get(name.toLowerCase(Locale.ROOT)).isEmpty();
    }

    public void toggle(Repo repo) {
        if (!SafeLinks.validName(repo.fullName())) return;
        if (db != null) {
            // A null snapshot is a pending remote deletion. It stays hidden across restarts.
            db.beginTransaction();
            try {
                boolean remove = contains(repo.fullName());
                db.execSQL("INSERT OR REPLACE INTO skill_bookmarks VALUES(?,?,?,?,1)",
                        new Object[]{repo.fullName(), repo.id(), remove ? null : RepoJson.snapshot(repo),
                                System.currentTimeMillis()});
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
            app.sync().push();
            return;
        }
        String key = repo.fullName().toLowerCase(Locale.ROOT);
        store.put(key, contains(key) ? null : RepoJson.snapshot(repo));
    }

    public int count() {
        return db == null ? store.keys().size() : (int) DatabaseUtils.queryNumEntries(db,
                "skill_bookmarks", "snapshot IS NOT NULL", null);
    }

    public List<Repo> all() {
        List<Repo> result = new ArrayList<>();
        if (db != null) {
            try (var rows = db.rawQuery("SELECT fullName,snapshot FROM skill_bookmarks WHERE snapshot IS NOT NULL", null)) {
                while (rows.moveToNext()) {
                    try {
                        Repo repo = RepoJson.bookmark(JsonParser.parseString(rows.getString(1)));
                        if (rows.getString(0).equalsIgnoreCase(repo.fullName())) result.add(repo);
                    } catch (Problem | RuntimeException malformed) {
                        // An unreadable row must not hide the remaining bookmarks.
                    }
                }
            }
        } else for (String key : store.keys()) {
            try {
                Repo repo = RepoJson.parse(JsonParser.parseString(store.get(key)));
                if (SafeLinks.validName(key) && key.equalsIgnoreCase(repo.fullName())) result.add(repo);
            } catch (Problem | RuntimeException malformed) {
                // Ignore an unreadable local snapshot without dropping other bookmarks.
            }
        }
        result.sort(Comparator.comparing(Repo::stars, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(Repo::fullName));
        return result;
    }
}
