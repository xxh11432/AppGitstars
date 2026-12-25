package cn.gitstars.app.data.favorites;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import cn.gitstars.app.data.detail.SafeLinks;
import cn.gitstars.app.data.repo.Repo;
import cn.gitstars.app.data.repo.RepoJson;
import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Problem;

import static cn.gitstars.app.network.Json.number;
import static cn.gitstars.app.network.Json.str;

/** Private wire data. Never pass these responses to the public repository cache. */
public final class FavoriteApi {
    public static final int MAX_NOTE = 500;
    static final int BATCH = 50;
    static final int SIZE = 20;
    private final Api api;

    FavoriteApi(Api api) { this.api = api; }

    public record Usage(long used, long limit) {}
    public record Quota(Usage chat, Usage compare, OffsetDateTime resetAt) {}
    public record Profile(long id, String nickname, String avatarUrl, Quota quota) {
        @Override public String toString() { return "Profile"; }
    }
    public record Status(long favoriteId, String note) {
        public boolean saved() { return favoriteId > 0; }
        @Override public String toString() { return "FavoriteStatus"; }
    }
    record Item(Repo repo, Status status, String createdAt, String updatedAt) {
        @Override public String toString() { return "FavoriteItem"; }
    }
    record Page(List<Item> items, long total, int page, int size) {}

    // Reuse the authenticated /auth/me already obtained by LoginRepository.confirm().
    static Profile profile(JsonElement me) {
        Quota quota = null;
        try { quota = quota(Json.child(me, "quota")); } catch (Problem ignored) {
            // An old/incomplete me response must not hide the manual /quota retry.
        }
        return new Profile(number(me, "id", 0), str(me, "nickname"), str(me, "avatarUrl"), quota);
    }

    Quota quota() throws Problem { return quota(api.get("quota")); }

    private static Quota quota(JsonElement data) throws Problem {
        try {
            return new Quota(usage(Json.child(data, "chat")), usage(Json.child(data, "compare")),
                    OffsetDateTime.parse(str(data, "resetAt")));
        } catch (DateTimeParseException invalid) {
            throw Problem.format();
        }
    }

    private static Usage usage(JsonElement data) throws Problem {
        long used = number(data, "used", -1), limit = number(data, "limit", -1);
        if (used < 0 || limit < 0) throw Problem.format();
        return new Usage(used, limit);
    }

    Page page(int page) throws Problem {
        JsonElement data = api.get("favorites", "page", Integer.toString(page), "size", Integer.toString(SIZE));
        JsonElement rows = Json.object(data).get("items");
        long total = number(data, "total", -1);
        long size = number(data, "size", -1);
        if (rows == null || !rows.isJsonArray() || total < 0 || number(data, "page", -1) != page
                || size < 1 || size > 50 || rows.getAsJsonArray().size() > size) throw Problem.format();
        List<Item> items = new ArrayList<>();
        for (JsonElement row : rows.getAsJsonArray()) items.add(item(row));
        return new Page(items, total, page, (int) size);
    }

    Status status(String name) throws Problem {
        return parseStatus(api.get("favorites/status", "fullName", name));
    }

    Map<String, Status> statuses(List<String> names) throws Problem {
        if (names.isEmpty() || names.size() > BATCH) throw Problem.format();
        JsonObject data = Json.object(api.get("favorites/statuses", "fullNames", String.join(",", names)));
        Map<String, Status> out = new LinkedHashMap<>();
        for (String name : names) out.put(name, parseStatus(data.get(name)));
        return out;
    }

    private static boolean flag(JsonElement data, String key) throws Problem {
        JsonElement field = Json.object(data).get(key);
        if (field == null || !field.isJsonPrimitive() || !field.getAsJsonPrimitive().isBoolean()) {
            throw Problem.format();
        }
        return field.getAsBoolean();
    }

    private static Status parseStatus(JsonElement data) throws Problem {
        return flag(data, "favorited") ? saved(data) : new Status(0, "");
    }

    private static Status saved(JsonElement data) throws Problem {
        long id = number(data, "id", 0);
        JsonElement note = Json.object(data).get("note");
        if (id <= 0 || note != null && !note.isJsonNull()
                && (!note.isJsonPrimitive() || !note.getAsJsonPrimitive().isString())) throw Problem.format();
        return new Status(id, str(data, "note"));
    }

    private static Item item(JsonElement data) throws Problem {
        Repo repo = RepoJson.parse(Json.child(data, "repo"));
        if (!valid(repo.fullName())) throw Problem.format();
        return new Item(repo, saved(data), str(data, "createdAt"), str(data, "updatedAt"));
    }

    static boolean valid(String name) {
        return SafeLinks.validName(name) && name.length() <= 255 && !name.contains(",");
    }

    static void checkNote(String note) throws Problem {
        if (note != null && note.length() > MAX_NOTE) throw Problem.local("备注不能超过 500 个字符");
    }

    Status add(String name, String note) throws Problem {
        checkNote(note);
        // Null preserves an existing web note if another client won the race to add.
        Item item = item(api.post("favorites", Json.body("fullName", name, "note", note)));
        if (!item.repo.fullName().equals(name)) throw Problem.format();
        return item.status;
    }

    Status edit(String name, long favoriteId, String note) throws Problem {
        checkNote(note);
        Item item = item(api.patch("favorites/" + favoriteId, Json.body("note", note)));
        if (!item.repo.fullName().equals(name) || item.status.favoriteId != favoriteId) throw Problem.format();
        return item.status;
    }

    Status delete(long favoriteId) throws Problem {
        if (!flag(api.delete("favorites/" + favoriteId), "ok")) throw Problem.format();
        return new Status(0, "");
    }
}
