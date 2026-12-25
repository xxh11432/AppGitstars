package cn.gitstars.app.data.repo;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import cn.gitstars.app.network.Problem;

import static cn.gitstars.app.network.Json.number;

/** Explicit wire and disk allowlist. Never persist an entire server object or unknown fields. */
public final class RepoJson {
    private RepoJson() {}

    public static List<Repo> ranking(String body) throws Problem {
        try {
            JsonArray array = JsonParser.parseString(body).getAsJsonArray();
            Map<String, Repo> unique = new LinkedHashMap<>();
            for (JsonElement item : array) {
                Repo repo = parse(item);
                unique.putIfAbsent(repo.fullName(), repo);
            }
            return new ArrayList<>(unique.values());
        } catch (RuntimeException malformed) {
            throw Problem.format();
        }
    }

    public static Repo parse(JsonElement item) throws Problem {
        long id = number(item, "id", 0);
        String fullName = text(item, "fullName");
        String[] parts = fullName.split("/", -1);
        if (id <= 0 || parts.length != 2 || !segment(parts[0]) || !segment(parts[1])) {
            throw Problem.format();
        }
        return new Repo(id, fullName, text(item, "name"), text(item, "owner"),
                text(item, "description"), text(item, "homepage"), text(item, "language"),
                text(item, "license"), count(item, "stars"), count(item, "forks"),
                count(item, "watchers"), count(item, "openIssues"), count(item, "heatScore"),
                strings(item, "topics"), text(item, "category"), text(item, "platform"),
                strings(item, "platforms"), text(item, "latestReleaseTag"),
                text(item, "latestReleaseAt"), text(item, "defaultBranch"), text(item, "pushedAt"),
                text(item, "createdAt"), text(item, "repoSummary"));
    }

    private static boolean segment(String value) {
        return !value.isEmpty() && !value.equals(".") && !value.equals("..")
                && value.chars().noneMatch(c -> c == '\\' || Character.isISOControl(c)
                        || Character.isWhitespace(c));
    }

    private static String text(JsonElement item, String field) {
        return item != null && item.isJsonObject() ? string(item.getAsJsonObject().get(field)) : "";
    }

    private static String string(JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                ? value.getAsString().trim() : "";
    }

    private static Integer count(JsonElement item, String field) {
        long n = number(item, field, Long.MIN_VALUE);
        return n < Integer.MIN_VALUE || n > Integer.MAX_VALUE ? null : (int) n;
    }

    private static List<String> strings(JsonElement item, String field) {
        List<String> result = new ArrayList<>();
        JsonElement list = item.getAsJsonObject().get(field);
        if (list != null && list.isJsonArray()) {
            for (JsonElement value : list.getAsJsonArray()) {
                String s = string(value);
                if (!s.isEmpty() && !result.contains(s)) result.add(s);
            }
        }
        return result;
    }

    static String snapshot(Repo repo) {
        JsonObject obj = new JsonObject();
        obj.addProperty("id", repo.id());
        obj.addProperty("fullName", repo.fullName());
        obj.addProperty("name", repo.name());
        obj.addProperty("owner", repo.owner());
        obj.addProperty("description", repo.description());
        obj.addProperty("homepage", repo.homepage());
        obj.addProperty("language", repo.language());
        obj.addProperty("license", repo.license());
        obj.addProperty("stars", repo.stars());
        obj.addProperty("forks", repo.forks());
        obj.addProperty("watchers", repo.watchers());
        obj.addProperty("openIssues", repo.openIssues());
        obj.addProperty("heatScore", repo.heatScore());
        JsonArray topics = new JsonArray();
        repo.topics().forEach(topics::add);
        obj.add("topics", topics);
        obj.addProperty("category", repo.category());
        obj.addProperty("platform", repo.platform());
        JsonArray platforms = new JsonArray();
        repo.platforms().forEach(platforms::add);
        obj.add("platforms", platforms);
        obj.addProperty("latestReleaseTag", repo.latestReleaseTag());
        obj.addProperty("latestReleaseAt", repo.latestReleaseAt());
        obj.addProperty("defaultBranch", repo.defaultBranch());
        obj.addProperty("pushedAt", repo.pushedAt());
        obj.addProperty("createdAt", repo.createdAt());
        obj.addProperty("repoSummary", repo.repoSummary());
        return obj.toString();
    }
}
