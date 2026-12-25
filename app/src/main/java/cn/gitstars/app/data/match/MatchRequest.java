package cn.gitstars.app.data.match;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Problem;

/** Original text stays on the device when matching a saved idea by ID. */
public record MatchRequest(String rawText, Long ideaId, int limit) {
    public static final int MAX_CHARS = 4000;
    public static final int DEFAULT_LIMIT = 5;

    public MatchRequest {
        if (!valid(rawText) || ideaId != null && ideaId <= 0 || limit < 1 || limit > 10) {
            throw new IllegalArgumentException("Invalid match request");
        }
    }

    public static boolean valid(String text) {
        return text != null && text.codePointCount(0, text.length()) <= MAX_CHARS
                && text.codePoints().anyMatch(c -> !Character.isWhitespace(c) && !Character.isSpaceChar(c));
    }

    public static MatchRequest load(Api snapshot, long id) throws Problem {
        if (id <= 0) throw Problem.format();
        JsonElement idea = snapshot.get("ideas/" + id);
        JsonElement text = Json.object(idea).get("rawText");
        if (Json.number(idea, "id", -1) != id || text == null || !text.isJsonPrimitive()
                || !text.getAsJsonPrimitive().isString() || !valid(text.getAsString())) throw Problem.format();
        return new MatchRequest(text.getAsString(), id, DEFAULT_LIMIT);
    }

    JsonObject body() {
        JsonObject body = new JsonObject();
        if (ideaId != null) body.addProperty("ideaId", ideaId);
        else body.addProperty("rawText", rawText);
        body.addProperty("limit", limit);
        return body;
    }

    @Override public String toString() { return "MatchRequest"; }
}
