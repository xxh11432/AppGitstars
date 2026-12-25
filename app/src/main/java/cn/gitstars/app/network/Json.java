package cn.gitstars.app.network;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Tolerant reads for optional server fields. Required fields are checked at their use site. */
public final class Json {
    private Json() {}

    public static JsonObject object(JsonElement value) {
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : new JsonObject();
    }

    public static JsonObject child(JsonElement value, String key) {
        return object(object(value).get(key));
    }

    public static String text(JsonElement value) {
        return value != null && value.isJsonPrimitive() ? value.getAsString().trim() : "";
    }

    public static String str(JsonElement value, String key) {
        return text(object(value).get(key));
    }

    public static String or(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value;
    }

    public static long number(JsonElement value, String key, long fallback) {
        try {
            return Long.parseLong(str(value, key));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    public static JsonObject body(String... entries) {
        JsonObject body = new JsonObject();
        for (int i = 0; i < entries.length; i += 2) body.addProperty(entries[i], entries[i + 1]);
        return body;
    }
}
