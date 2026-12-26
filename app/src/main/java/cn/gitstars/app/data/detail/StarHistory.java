package cn.gitstars.app.data.detail;

import android.database.sqlite.SQLiteDatabase;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeMap;

import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Problem;

/** Only actual dated samples. Missing days are never filled with synthetic points. */
public record StarHistory(String fullName, int days, List<Point> points, boolean cached) {
    public record Point(LocalDate date, int stars, int forks, int openIssues) {}

    private static int count(JsonElement row, String key) throws Problem {
        long n = Json.number(row, key, -1);
        if (n < 0 || n > Integer.MAX_VALUE) throw Problem.format();
        return (int) n;
    }

    static StarHistory parse(String name, int days, JsonElement rows, boolean cached) throws Problem {
        if (rows == null || !rows.isJsonArray() || rows.getAsJsonArray().size() > days) throw Problem.format();
        var sorted = new TreeMap<LocalDate, Point>();
        try {
            for (var row : rows.getAsJsonArray()) {
                LocalDate date = LocalDate.parse(Json.str(row, "date"));
                sorted.put(date, new Point(date, count(row, "stars"), count(row, "forks"), count(row, "openIssues")));
            }
            if (!sorted.isEmpty() && sorted.lastKey().toEpochDay() - sorted.firstKey().toEpochDay() >= days)
                throw Problem.format();
            return new StarHistory(name, days, Collections.unmodifiableList(new ArrayList<>(sorted.values())), cached);
        } catch (RuntimeException invalid) {
            throw Problem.format();
        }
    }

    static StarHistory read(SQLiteDatabase db, String name, int days) {
        try (var c = db.rawQuery("SELECT pointsJson,fetchedAt FROM repo_star_history WHERE fullName=? AND rangeDays=?",
                new String[]{name, Integer.toString(days)})) {
            if (!c.moveToFirst()) return null;
            long age = System.currentTimeMillis() - c.getLong(1);
            if (age < 0 || age > 24L * 3600 * 1000) return null;
            return parse(name, days, JsonParser.parseString(c.getString(0)), true);
        } catch (Problem | RuntimeException ignored) {
            return null;
        }
    }

    void cache(SQLiteDatabase db) {
        var rows = new JsonArray();
        for (var point : points) {
            JsonObject row = Json.body("date", point.date().toString());
            row.addProperty("stars", point.stars());
            row.addProperty("forks", point.forks());
            row.addProperty("openIssues", point.openIssues());
            rows.add(row);
        }
        db.beginTransaction();
        try {
            db.execSQL("INSERT OR REPLACE INTO repo_star_history VALUES(?,?,?,?)",
                    new Object[]{fullName, days, rows.toString(), System.currentTimeMillis()});
            db.execSQL("DELETE FROM repo_star_history WHERE rowid IN (SELECT rowid FROM repo_star_history"
                    + " ORDER BY fetchedAt DESC, rowid DESC LIMIT -1 OFFSET 300)");
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }
}
