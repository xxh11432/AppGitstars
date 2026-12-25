package cn.gitstars.app.data.history;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Problem;

import static cn.gitstars.app.network.Json.number;
import static cn.gitstars.app.network.Json.str;

/** One authenticated Api per generation. Never retain raw responses or share links. */
public final class HistoryApi {
    public enum Kind {
        IDEAS("ideas"), CONVERSATIONS("conversations"), COMPARISONS("comparisons");
        final String path;
        Kind(String path) { this.path = path; }
    }

    public record Entry(long id, String title, String summary, String time) {
        @Override public String toString() { return "HistoryEntry"; }
    }
    public record Page(List<Entry> items, int page, int size, long total) {
        public boolean hasNext() { return (long) page * size < total && page < Integer.MAX_VALUE; }
        @Override public String toString() { return "HistoryPage"; }
    }
    public record Detail(long id, String title, String body, boolean upgradeRequired) {
        @Override public String toString() { return "HistoryDetail"; }
    }

    private final Api api;
    HistoryApi(Api api) { this.api = api; }

    Page page(Kind kind, int page) throws Problem {
        if (page < 1) throw Problem.format();
        JsonObject data = Json.object(api.get(kind.path, "page", Integer.toString(page), "size", "20"));
        long size = number(data, "size", -1), total = number(data, "total", -1);
        if (number(data, "page", 0) != page || size < 1 || size > 50 || total < 0
                || !data.has("items") || !data.get("items").isJsonArray()
                || data.getAsJsonArray("items").size() > size) throw Problem.format();
        List<Entry> rows = new ArrayList<>();
        for (JsonElement row : data.getAsJsonArray("items")) {
            long id = number(row, "id", 0);
            if (id < 1) throw Problem.format();
            String created = time(row, "createdAt");
            rows.add(switch (kind) {
                case IDEAS -> new Entry(id, Json.or(str(row, "title"), "未命名想法"),
                        excerpt(str(row, "rawText")), created);
                case CONVERSATIONS -> new Entry(id, Json.or(str(row, "title"), "未命名会话"),
                        number(row, "messageCount", 0) + " 条消息", Json.or(time(row, "updatedAt"), created));
                case COMPARISONS -> new Entry(id, repositories(row),
                        Json.object(row).has("shared") && "true".equals(str(row, "shared")) ? "已分享" : "私人对比",
                        created);
            });
        }
        return new Page(Collections.unmodifiableList(rows), page, (int) size, total);
    }

    Detail detail(Kind kind, long id) throws Problem {
        if (id < 1) throw Problem.format();
        JsonObject data = Json.object(api.get(kind.path + "/" + id));
        JsonObject info = kind == Kind.CONVERSATIONS ? Json.child(data, "conversation") : data;
        if (number(info, "id", 0) != id) throw Problem.format();
        return switch (kind) {
            case IDEAS -> {
                long revision = number(data, "revision", 0);
                if (revision < 1) throw Problem.format();
                StringBuilder body = new StringBuilder("修订版 ").append(revision).append("\n\n")
                        .append(raw(data, "rawText"));
                JsonObject structured = Json.child(data, "structured");
                section(body, "目标", str(structured, "goal"));
                section(body, "领域", str(structured, "domain"));
                section(body, "受众", str(structured, "audience"));
                conditions(body, "必要条件", array(structured, "must"));
                conditions(body, "偏好", array(structured, "should"));
                section(body, "排除", join(array(structured, "exclude")));
                yield new Detail(id, Json.or(str(data, "title"), "未命名想法"), body.toString(), false);
            }
            case CONVERSATIONS -> {
                if (!data.has("messages") || !data.get("messages").isJsonArray()) throw Problem.format();
                StringBuilder body = new StringBuilder();
                for (JsonElement message : data.getAsJsonArray("messages")) {
                    String role = switch (str(message, "role")) {
                        case "user" -> "我";
                        case "assistant" -> "助手";
                        default -> "消息";
                    };
                    section(body, role + "  " + time(message, "createdAt"), raw(message, "content"));
                }
                yield new Detail(id, Json.or(str(info, "title"), "未命名会话"),
                        Json.or(body.toString(), "暂无消息"), false);
            }
            case COMPARISONS -> comparison(data, id);
        };
    }

    private static Detail comparison(JsonObject data, long id) throws Problem {
        // Do not interpret even the verdict when either version is unknown.
        if (!"v1".equals(raw(data, "schemaVersion"))) return new Detail(id, "对比详情", "", true);
        JsonObject result = Json.child(data, "result");
        if (result.has("schemaVersion") && !"v1".equals(raw(result, "schemaVersion"))) {
            return new Detail(id, "对比详情", "", true);
        }
        JsonObject verdict = Json.child(result, "verdict");
        StringBuilder body = new StringBuilder();
        section(body, "推荐项目", join(array(verdict, "recommended")));
        section(body, "理由", join(array(verdict, "reasons")));
        section(body, "注意事项", join(array(verdict, "caveats")));
        Map<String, String> labels = new HashMap<>();
        for (JsonElement dim : array(result, "dimensions")) {
            labels.put(str(dim, "key"), str(dim, "label"));
        }
        for (JsonElement cell : array(result, "cells")) {
            String key = str(cell, "dimensionKey");
            String title = str(cell, "repoKey") + " · " + labels.getOrDefault(key, key);
            JsonArray evidence = array(cell, "evidence");
            section(body, title, evidence.size() == 0 ? "信息不足" : Json.or(str(cell, "value"), "信息不足"));
            for (JsonElement item : evidence) {
                section(body, Json.or(str(item, "section"), "证据"), str(item, "snippet"));
            }
        }
        return new Detail(id, repositories(data), Json.or(body.toString(), "信息不足"), false);
    }

    private static JsonArray array(JsonElement data, String key) {
        JsonElement field = Json.object(data).get(key);
        return field != null && field.isJsonArray() ? field.getAsJsonArray() : new JsonArray();
    }

    private static String raw(JsonElement data, String key) {
        JsonElement field = Json.object(data).get(key);
        return field != null && field.isJsonPrimitive() && field.getAsJsonPrimitive().isString()
                ? field.getAsString() : "";
    }

    private static String join(JsonArray values) {
        List<String> parts = new ArrayList<>();
        for (JsonElement value : values) if (!Json.text(value).isEmpty()) parts.add(Json.text(value));
        return String.join("、", parts);
    }

    private static void conditions(StringBuilder body, String title, JsonArray rows) {
        List<String> lines = new ArrayList<>();
        for (JsonElement row : rows) {
            JsonElement value = Json.object(row).get("value");
            String text = value != null && value.isJsonArray() ? join(value.getAsJsonArray()) : Json.text(value);
            lines.add(str(row, "key") + " · " + text);
        }
        section(body, title, String.join("\n", lines));
    }

    private static void section(StringBuilder body, String label, String text) {
        if (text.isEmpty()) return;
        if (body.length() > 0) body.append("\n\n");
        body.append(label).append('\n').append(text);
    }

    private static String repositories(JsonElement data) throws Problem {
        String title = join(array(data, "repoKeys"));
        if (title.isEmpty()) throw Problem.format();
        return title;
    }

    private static String time(JsonElement data, String key) {
        String text = str(data, key).replace('T', ' ');
        return text.substring(0, Math.min(16, text.length()));
    }

    private static String excerpt(String text) {
        return text.codePointCount(0, text.length()) <= 100 ? text : text.substring(0, text.offsetByCodePoints(0, 100)) + "…";
    }

    void delete(Kind kind, long id) throws Problem {
        if (kind == Kind.IDEAS || id < 1) throw Problem.format();
        requireOk(api.delete(kind.path + "/" + id));
    }

    void deleteAccount() throws Problem { requireOk(api.delete("account")); }

    private static void requireOk(JsonElement value) throws Problem {
        JsonElement ok = Json.object(value).get("ok");
        if (ok == null || !ok.isJsonPrimitive() || !ok.getAsJsonPrimitive().isBoolean()
                || !ok.getAsBoolean()) throw Problem.format();
    }
}
