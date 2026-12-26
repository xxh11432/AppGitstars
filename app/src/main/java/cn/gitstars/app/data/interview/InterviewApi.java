package cn.gitstars.app.data.interview;

import android.database.sqlite.SQLiteDatabase;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.TimeUnit;

import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Gateway;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Problem;

import static cn.gitstars.app.network.Json.str;

public final class InterviewApi {
    private final Api api;

    public InterviewApi(Api api) { this.api = api; }

    public static void refresh(SQLiteDatabase db) throws Problem {
        String cached = InterviewSql.meta(db, "catalogFetched");
        long now = System.currentTimeMillis();
        if (!cached.isEmpty()) {
            long age = now - Long.parseLong(cached);
            if (age >= 0 && age < TimeUnit.HOURS.toMillis(12)) return;
        }
        // Dedicated anonymous jar. Never use the authenticated Api for a public catalog.
        Api client = new Api(Gateway.configured());
        try {
            List<InterviewBank> banks = new InterviewApi(client).banks();
            db.beginTransaction();
            try {
                for (InterviewBank bank : banks) InterviewSql.upsert(db, bank);
                InterviewSql.meta(db, "catalogFetched", Long.toString(now));
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        } finally {
            client.close(false);
        }
    }

    List<InterviewBank> banks() throws Problem {
        JsonElement data = api.get("interview/banks");
        if (!data.isJsonArray() || data.getAsJsonArray().size() > 100) throw Problem.format();
        List<InterviewBank> banks = new ArrayList<>();
        for (var row : data.getAsJsonArray()) {
            String id = identifier(row, "id");
            banks.add(parseBank(row, api.get("interview/banks/" + id + "/questions")));
        }
        if (banks.isEmpty()) throw Problem.format();
        return banks;
    }

    private static String identifier(JsonElement row, String key) throws Problem {
        String id = str(row, key);
        if (!id.matches("[a-zA-Z0-9_-]{1,64}")) throw Problem.format();
        return id;
    }

    private static List<String> strings(JsonElement row, String key) throws Problem {
        var array = Json.object(row).get(key);
        if (array == null || !array.isJsonArray()) throw Problem.format();
        List<String> list = new ArrayList<>();
        for (JsonElement element : array.getAsJsonArray()) {
            if (Json.text(element).isEmpty()) throw Problem.format();
            list.add(Json.text(element));
        }
        return list;
    }

    static InterviewBank parseBank(JsonElement bank, JsonElement rows) throws Problem {
        String id = identifier(bank, "id");
        List<InterviewQuestion> questions = new ArrayList<>();
        var seen = new HashSet<String>();
        if (!rows.isJsonArray() || str(bank, "name").isEmpty()) throw Problem.format();
        for (JsonElement row : rows.getAsJsonArray()) {
            String q = identifier(row, "id");
            String kind = str(row, "sourceKind");
            var checks = strings(row, "oralChecklist");
            if (!id.equals(str(row, "bankId")) || !seen.add(q) || str(row, "title").isEmpty()
                    || str(row, "quickAnswer").isEmpty() || checks.isEmpty() || checks.size() > Integer.SIZE
                    || !("scenario".equals(kind) || "bagu".equals(kind))) throw Problem.format();
            questions.add(new InterviewQuestion(q, id, str(row, "title"),
                    InterviewQuestion.Difficulty.valueOf(str(row, "difficulty")),
                    Boolean.parseBoolean(str(row, "isFeatured")), kind.equals("scenario"), str(row, "quickAnswer"),
                    strings(row, "bullets"), str(row, "codeSnippet"), str(row, "followUp"), checks,
                    str(row, "repoFullName"), (int) Json.number(row, "seq", questions.size() + 1), strings(row, "tags")));
        }
        if (questions.isEmpty() || questions.size() != Json.number(bank, "questionCount", questions.size()))
            throw Problem.format();
        return new InterviewBank(id, str(bank, "name"), strings(bank, "tags"), questions, str(bank, "category"),
                str(bank, "tabGroup"), str(bank, "iconKey"), str(bank, "colorKey"), str(bank, "description"),
                (int) Json.number(bank, "sortOrder", 0));
    }

    static String mastery(Mastery value) {
        return switch (value) {
            case UNRATED -> "NONE";
            case UNSURE -> "FUZZY";
            default -> value.name();
        };
    }

    static Mastery mastery(String value) {
        return switch (value) {
            case "NONE" -> Mastery.UNRATED;
            case "FUZZY" -> Mastery.UNSURE;
            default -> Mastery.valueOf(value);
        };
    }

    static int checks(JsonElement values) {
        int mask = 0;
        for (JsonElement e : values.getAsJsonArray()) {
            int bit = Integer.parseInt(e.getAsString());
            if (bit < 0 || bit >= Integer.SIZE) throw new IllegalArgumentException();
            mask |= 1 << bit;
        }
        return mask;
    }

    static JsonArray checkedPoints(QuestionProgress p) {
        JsonArray result = new JsonArray();
        for (int i = 0; i < Integer.SIZE; i++) if (p.checked(i)) result.add(i);
        return result;
    }

    JsonObject state() throws Problem {
        api.requireSession();
        var state = Json.object(api.get("me/interview/state"));
        if (!state.has("progress") || !state.get("progress").isJsonArray()) throw Problem.format();
        return state;
    }

    void save(String id, QuestionProgress p) throws Problem {
        api.requireSession();
        JsonObject body = Json.body("mastery", mastery(p.mastery()));
        body.addProperty("favorite", p.saved());
        body.addProperty("flagged", p.marked());
        body.add("checkedPoints", checkedPoints(p));
        var reply = api.put("me/interview/progress/" + id, body);
        if (!id.equals(str(reply, "questionId"))) throw Problem.format();
    }

    void last(String bank, String question, boolean dismissed) throws Problem {
        api.requireSession();
        JsonObject body = Json.body("lastBankId", bank, "lastQuestionId", question);
        body.addProperty("resumeDismissed", dismissed);
        var reply = api.put("me/interview/last", body);
        if (!question.equals(str(reply, "lastQuestionId"))) throw Problem.format();
    }
}
