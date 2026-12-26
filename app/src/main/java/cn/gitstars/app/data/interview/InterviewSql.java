package cn.gitstars.app.data.interview;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import cn.gitstars.app.data.DeviceStore;
import cn.gitstars.app.data.repo.RepoJson;
import cn.gitstars.app.data.skills.SkillBookmarks;

public final class InterviewSql {
    private InterviewSql() {}

    public static void initialize(SQLiteDatabase db, Context app) {
        db.beginTransaction();
        try {
            if (!InterviewSeeds.VERSION.equals(meta(db, "seedVersion"))) {
                for (InterviewBank bank : InterviewSeeds.BANKS) upsert(db, bank);
                meta(db, "seedVersion", InterviewSeeds.VERSION);
            }
            if (meta(db, "preferencesMigrated").isEmpty()) {
                migrate(db, app);
                meta(db, "preferencesMigrated", "1");
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static void migrate(SQLiteDatabase db, Context app) {
        var oldSkills = new SkillBookmarks(DeviceStore.open(app, SkillBookmarks.FILE));
        for (var repo : oldSkills.all()) {
            db.execSQL("INSERT OR IGNORE INTO skill_bookmarks VALUES(?,?,?,?,1)",
                    new Object[]{repo.fullName(), repo.id(), RepoJson.snapshot(repo), System.currentTimeMillis()});
        }
        DeviceStore prefs = DeviceStore.open(app, LocalInterviewRepository.FILE);
        var old = new LocalInterviewRepository(prefs);
        for (var bank : InterviewSeeds.BANKS) {
            for (var q : bank.questions()) {
                if (!prefs.get("q:" + q.id()).isEmpty()) save(db, bank.id(), q.id(), old.progress(q), 1);
            }
            var position = old.resume(bank);
            if (position != null) meta(db, "position:" + bank.id(), position.id());
        }
        var last = old.last();
        if (last != null) visit(db, last.bankId(), last.id(), !old.reminderVisible(), true);
        meta(db, "dismissed", prefs.get("dismissed"));
    }

    // Do not REPLACE either parent table: replacing a row would cascade-delete its progress.
    static void upsert(SQLiteDatabase db, InterviewBank bank) {
        ContentValues b = new ContentValues();
        b.put("id", bank.id());
        b.put("name", bank.name());
        b.put("category", bank.category());
        b.put("tabGroup", bank.tabGroup());
        b.put("tagsJson", json(bank.categories()));
        b.put("iconKey", bank.iconKey());
        b.put("colorKey", bank.colorKey());
        b.put("description", bank.description());
        b.put("sortOrder", bank.sortOrder());
        if (db.update("interview_banks", b, "id=?", new String[]{bank.id()}) == 0)
            db.insertOrThrow("interview_banks", null, b);
        for (var q : bank.questions()) {
            ContentValues v = new ContentValues();
            v.put("id", q.id());
            v.put("bankId", bank.id());
            v.put("seq", q.seq());
            v.put("title", q.title());
            v.put("difficulty", q.difficulty().name());
            v.put("isFeatured", q.isFeatured());
            v.put("sourceKind", q.scenario() ? "scenario" : "bagu");
            v.put("tagsJson", json(q.tags()));
            v.put("quickAnswer", q.answer());
            v.put("bulletsJson", json(q.points()));
            v.put("codeSnippet", q.code());
            v.put("followUp", q.followUp());
            v.put("oralChecklistJson", json(q.checks()));
            v.put("repoFullName", q.fullName());
            if (db.update("interview_questions", v, "id=? AND bankId=?", new String[]{q.id(), bank.id()}) == 0)
                db.insertOrThrow("interview_questions", null, v);
        }
    }

    static List<InterviewBank> catalog(SQLiteDatabase db) {
        Map<String, List<InterviewQuestion>> questions = new HashMap<>();
        try (Cursor c = db.rawQuery("SELECT id, bankId, title, difficulty, isFeatured, sourceKind, quickAnswer,"
                + " bulletsJson, codeSnippet, followUp, oralChecklistJson, repoFullName, seq, tagsJson"
                + " FROM interview_questions ORDER BY bankId, seq, id", null)) {
            while (c.moveToNext()) {
                var q = new InterviewQuestion(c.getString(0), c.getString(1), c.getString(2),
                        InterviewQuestion.Difficulty.valueOf(c.getString(3)), c.getInt(4) != 0,
                        "scenario".equals(c.getString(5)), c.getString(6), strings(c.getString(7)),
                        c.getString(8), c.getString(9), strings(c.getString(10)), c.getString(11),
                        c.getInt(12), strings(c.getString(13)));
                questions.computeIfAbsent(q.bankId(), key -> new ArrayList<>()).add(q);
            }
        }
        List<InterviewBank> banks = new ArrayList<>();
        try (Cursor c = db.rawQuery("SELECT id,name,tagsJson,category,tabGroup,iconKey,colorKey,description,"
                + "sortOrder FROM interview_banks ORDER BY sortOrder,id", null)) {
            while (c.moveToNext()) {
                String id = c.getString(0);
                if (questions.containsKey(id)) banks.add(new InterviewBank(id, c.getString(1), strings(c.getString(2)),
                        questions.get(id), c.getString(3), c.getString(4), c.getString(5), c.getString(6),
                        c.getString(7), c.getInt(8)));
            }
        }
        return banks;
    }

    private static String json(List<String> items) {
        JsonArray array = new JsonArray();
        items.forEach(array::add);
        return array.toString();
    }

    private static List<String> strings(String json) {
        List<String> list = new ArrayList<>();
        JsonParser.parseString(json).getAsJsonArray().forEach(value -> list.add(value.getAsString()));
        return list;
    }

    static String meta(SQLiteDatabase db, String key) {
        try (Cursor c = db.rawQuery("SELECT metaValue FROM interview_meta WHERE metaKey=?", new String[]{key})) {
            return c.moveToFirst() ? c.getString(0) : "";
        }
    }

    static void meta(SQLiteDatabase db, String key, String value) {
        db.execSQL("INSERT OR REPLACE INTO interview_meta VALUES(?,?,?)",
                new Object[]{key, value, System.currentTimeMillis()});
    }

    static QuestionProgress progress(SQLiteDatabase db, String id) {
        try (Cursor c = db.rawQuery("SELECT favorite, flagged, mastery, checkedPointsJson"
                + " FROM interview_progress WHERE questionId=?", new String[]{id})) {
            return c.moveToFirst() ? new QuestionProgress(c.getInt(0) != 0, c.getInt(1) != 0,
                    InterviewApi.mastery(c.getString(2)), InterviewApi.checks(JsonParser.parseString(c.getString(3))))
                    : QuestionProgress.EMPTY;
        }
    }

    static void save(SQLiteDatabase db, String bank, String question, QuestionProgress progress, int dirty) {
        db.execSQL("INSERT OR REPLACE INTO interview_progress VALUES(?,?,?,?,?,?,?,?)",
                new Object[]{question, bank, progress.saved() ? 1 : 0, progress.marked() ? 1 : 0,
                        InterviewApi.mastery(progress.mastery()), InterviewApi.checkedPoints(progress).toString(),
                        System.currentTimeMillis(), dirty});
    }

    static void visit(SQLiteDatabase db, String bank, String question, boolean dismissed, boolean dirty) {
        db.beginTransaction();
        try {
            meta(db, "lastBankId", bank);
            meta(db, "lastQuestionId", question);
            meta(db, "position:" + bank, question);
            meta(db, "resumeDismissed", dismissed ? "1" : "0");
            if (dismissed) meta(db, "dismissed", bank + "/" + question);
            meta(db, "lastDirty", dirty ? "1" : "0");
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    static int mastered(SQLiteDatabase db, String bank) {
        return (int) DatabaseUtils.queryNumEntries(db, "interview_progress",
                bank == null ? "mastery='MASTERED'" : "mastery='MASTERED' AND bankId=?",
                bank == null ? null : new String[]{bank});
    }
}
