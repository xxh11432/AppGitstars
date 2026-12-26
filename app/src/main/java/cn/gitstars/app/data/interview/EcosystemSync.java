package cn.gitstars.app.data.interview;

import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Map;
import java.util.function.Consumer;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.data.Accounts;
import cn.gitstars.app.data.skills.SkillBookmarkApi;
import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Problem;
import cn.gitstars.app.network.Work;

import static cn.gitstars.app.network.Json.str;

/** One serialized, coalescing writer. Failures leave dirty rows for the next edit/login. */
public final class EcosystemSync {
    private final GitStarsApp app;
    private final MutableLiveData<Boolean> changes = new MutableLiveData<>();
    private Work catalog;
    private Work privateWork;
    private boolean again;
    private volatile Api session;

    public EcosystemSync(GitStarsApp app) { this.app = app; }

    public LiveData<Boolean> changes() { return changes; }

    public void refreshCatalog() {
        if (catalog != null || app.getClass() != GitStarsApp.class || !app.accounts().configured()) return;
        catalog = Work.run(() -> {
            InterviewApi.refresh(app.database().getWritableDatabase());
            return true;
        }, done -> {
            catalog = null;
            changes.setValue(true);
        }, ignored -> catalog = null);
    }

    public void accountChanged(Accounts.State state) {
        if (privateWork != null) privateWork.cancel();
        privateWork = null;
        again = false;
        session = null;
        switchProfile(app.database().getWritableDatabase(), state.id());
        changes.setValue(true);
        if (!state.signedIn()) return;
        session = app.accounts().api();
        schedule(true);
    }

    // The v2 primary keys identify items in the active profile. Archive inactive rows atomically,
    // retaining guest data and never replaying an account's pending changes on a different session.
    static void switchProfile(SQLiteDatabase db, long user) {
        String id = Long.toString(user);
        String old = Json.or(InterviewSql.meta(db, "profile"), "0");
        if (id.equals(old)) return;
        db.beginTransaction();
        try {
            boolean firstLogin = user > 0 && old.equals("0") && InterviewSql.meta(db, "firstLogin").isEmpty();
            swap(db, "skill_bookmarks", "fullName,repoId,snapshot,savedAt,syncState", "1", old, id, firstLogin);
            swap(db, "interview_progress", "questionId,bankId,favorite,flagged,mastery,checkedPointsJson,updatedAt,syncState",
                    "1", old, id, firstLogin);
            swap(db, "interview_meta", "metaKey,metaValue,updatedAt",
                    "metaKey IN ('lastBankId','lastQuestionId','resumeDismissed','dismissed','lastDirty')"
                            + " OR metaKey LIKE 'position:%'", old, id, firstLogin);
            if (firstLogin) InterviewSql.meta(db, "firstLogin", "1");
            InterviewSql.meta(db, "profile", id);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static void swap(SQLiteDatabase db, String table, String columns, String where, String old, String id,
                             boolean firstLogin) {
        String archive = "profiles_" + table;
        db.execSQL("INSERT INTO " + archive + " SELECT ?," + columns + " FROM " + table + " WHERE " + where,
                new Object[]{old});
        if (!firstLogin) {
            db.delete(table, where, null);
            db.execSQL("INSERT INTO " + table + " SELECT " + columns + " FROM " + archive + " WHERE profile=?",
                    new Object[]{id});
            db.delete(archive, "profile=?", new String[]{id});
        }
    }

    public void push() {
        if (session == null) return;
        if (privateWork != null) again = true;
        else schedule(false);
    }

    private void schedule(boolean pull) {
        Api api = session;
        privateWork = Work.run(() -> {
            SQLiteDatabase db = app.database().getWritableDatabase();
            var interviews = new InterviewApi(api);
            var skills = new SkillBookmarkApi(api);
            if (pull) {
                try {
                    var state = interviews.state();
                    apply(db, api, sql -> mergeState(sql, state));
                } catch (Problem | RuntimeException ignored) { /* Older server or malformed snapshot. */ }
                try {
                    var list = skills.list();
                    apply(db, api, sql -> mergeSkills(sql, list));
                } catch (Problem | RuntimeException ignored) { /* Local snapshots stay available. */ }
            }
            var writes = new ArrayList<Write>();
            apply(db, api, sql -> pending(sql, interviews, skills, writes));
            for (Write write : writes) {
                if (api != session) break;
                try {
                    Consumer<SQLiteDatabase> acknowledge = write.send();
                    apply(db, api, acknowledge);
                } catch (Problem failure) {
                    if (failure.status != 400 && failure.status != 422) break;
                }
            }
            return pull;
        }, this::finished, ignored -> finished(false));
    }

    private void finished(boolean pulled) {
        privateWork = null;
        if (pulled) changes.setValue(true);
        if (again) {
            again = false;
            push();
        }
    }

    private void apply(SQLiteDatabase db, Api api, Consumer<SQLiteDatabase> action) {
        db.beginTransaction();
        try {
            if (session == api) action.accept(db);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private interface Write { Consumer<SQLiteDatabase> send() throws Problem; }

    // Snapshot before network I/O. Acknowledgements match the original rowid, never an intervening edit.
    private static void pending(SQLiteDatabase db, InterviewApi interviews, SkillBookmarkApi skills, ArrayList<Write> out) {
        try (var rows = db.rawQuery("SELECT rowid,questionId FROM interview_progress WHERE syncState=1", null)) {
            while (rows.moveToNext()) {
                String row = rows.getString(0), id = rows.getString(1);
                var value = InterviewSql.progress(db, id);
                out.add(() -> {
                    interviews.save(id, value);
                    return sql -> sql.execSQL("UPDATE interview_progress SET syncState=0 WHERE rowid=? AND questionId=?",
                            new Object[]{row, id});
                });
            }
        }
        try (var rows = db.rawQuery("SELECT rowid FROM interview_meta WHERE metaKey='lastDirty' AND metaValue='1'", null)) {
            if (rows.moveToFirst()) {
                String row = rows.getString(0);
                String bank = InterviewSql.meta(db, "lastBankId");
                String q = InterviewSql.meta(db, "lastQuestionId");
                boolean dismissed = "1".equals(InterviewSql.meta(db, "resumeDismissed"));
                out.add(() -> {
                    interviews.last(bank, q, dismissed);
                    return sql -> sql.execSQL("UPDATE interview_meta SET metaValue='0' WHERE metaKey='lastDirty' AND rowid=?",
                            new Object[]{row});
                });
            }
        }
        try (var rows = db.rawQuery("SELECT rowid,fullName,snapshot IS NOT NULL FROM skill_bookmarks WHERE syncState=1", null)) {
            while (rows.moveToNext()) {
                String row = rows.getString(0), name = rows.getString(1);
                boolean saved = rows.getInt(2) != 0;
                out.add(() -> {
                    skills.save(name, saved);
                    return sql -> sql.execSQL((saved ? "UPDATE skill_bookmarks SET syncState=0" : "DELETE FROM skill_bookmarks")
                            + " WHERE rowid=? AND fullName=?", new Object[]{row, name});
                });
            }
        }
    }

    static void mergeState(SQLiteDatabase db, JsonObject state) {
        for (var row : state.getAsJsonArray("progress")) {
            String q = str(row, "questionId"), bank = str(row, "bankId");
            if (!exists(db, bank, q) || DatabaseUtils.queryNumEntries(db, "interview_progress",
                    "questionId=? AND syncState<>0", new String[]{q}) > 0) continue;
            var item = row.getAsJsonObject();
            var value = new QuestionProgress(item.get("favorite").getAsBoolean(), item.get("flagged").getAsBoolean(),
                    InterviewApi.mastery(str(row, "mastery")), InterviewApi.checks(item.get("checkedPoints")));
            InterviewSql.save(db, bank, q, value, 0);
        }
        String bank = str(state, "lastBankId"), q = str(state, "lastQuestionId");
        if (!"1".equals(InterviewSql.meta(db, "lastDirty")) && exists(db, bank, q))
            InterviewSql.visit(db, bank, q, state.get("resumeDismissed").getAsBoolean(), false);
    }

    private static boolean exists(SQLiteDatabase db, String bank, String q) {
        return DatabaseUtils.queryNumEntries(db, "interview_questions", "id=? AND bankId=?", new String[]{q, bank}) == 1;
    }

    static void mergeSkills(SQLiteDatabase db, Map<String, Long> remote) {
        var saved = new java.util.TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        saved.addAll(remote.keySet());
        var removed = new ArrayList<String>();
        try (var rows = db.rawQuery("SELECT fullName FROM skill_bookmarks WHERE syncState=0", null)) {
            while (rows.moveToNext()) if (!saved.contains(rows.getString(0))) removed.add(rows.getString(0));
        }
        for (String name : removed) db.delete("skill_bookmarks", "fullName=?", new String[]{name});
        for (var entry : remote.entrySet()) {
            String name = entry.getKey();
            long id = entry.getValue();
            var snapshot = Json.body("fullName", name);
            snapshot.addProperty("id", id);
            db.execSQL("INSERT OR IGNORE INTO skill_bookmarks VALUES(?,?,"
                            + "COALESCE((SELECT snapshot FROM repos WHERE fullName=? COLLATE NOCASE),?),?,0)",
                    new Object[]{name, id > 0 ? id : null, name, snapshot.toString(), System.currentTimeMillis()});
        }
    }
}
