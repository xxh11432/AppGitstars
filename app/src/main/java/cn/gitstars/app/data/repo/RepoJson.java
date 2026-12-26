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
        return parse(item, false);
    }

    /** Remote Skill bookmarks can outlive their catalog entry. Zero means no catalog ID. */
    public static Repo bookmark(JsonElement item) throws Problem {
        return parse(item, true);
    }

    private static Repo parse(JsonElement item, boolean bookmark) throws Problem {
        long id = number(item, "id", 0);
        String fullName = text(item, "fullName");
        String[] parts = fullName.split("/", -1);
        if (id < (bookmark ? 0 : 1) || parts.length != 2 || !segment(parts[0]) || !segment(parts[1])) {
            throw Problem.format();
        }
        return new Repo(id, fullName, text(item, "name"), text(item, "owner"),
                text(item, "description"), descriptionZh(item), text(item, "homepage"), text(item, "language"),
                text(item, "license"), count(item, "stars"), count(item, "forks"),
                count(item, "watchers"), count(item, "openIssues"), count(item, "heatScore"),
                strings(item, "topics"), text(item, "category"), text(item, "platform"),
                strings(item, "platforms"), text(item, "latestReleaseTag"),
                text(item, "latestReleaseAt"), text(item, "defaultBranch"), text(item, "pushedAt"),
                text(item, "createdAt"), text(item, "repoSummary"),
                text(item, "poolType"), text(item, "track"), strings(item, "tracks"),
                text(item, "skillKind"), text(item, "difficulty"), text(item, "deployMode"),
                integer(item, "learnScore"), flag(item, "isHotFeatured"), sizeKb(item),
                flag(item, "isFork"), flag(item, "isTemplate"), flag(item, "hasDockerCompose"),
                signals(item.getAsJsonObject().get("localSignals")), text(item, "deltaSource"),
                integer(item, "velocityScore"), flag(item, "inCatalog"), integer(item, "catalogVersion"));
    }

    /** Also used by inline chat and match references without a repository ID. */
    public static String descriptionZh(JsonElement item) {
        String value = text(item, "descriptionZh");
        return value.chars().allMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c)) ? "" : value;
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

    // V2 fields require real JSON numbers and booleans. Do not coerce strings or truncate decimals.
    private static boolean numeric(JsonElement item, String field) {
        JsonElement value = item.getAsJsonObject().get(field);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber();
    }

    private static Integer integer(JsonElement item, String field) {
        return numeric(item, field) ? count(item, field) : null;
    }

    private static Long sizeKb(JsonElement item) {
        long size = numeric(item, "sizeKb") ? number(item, "sizeKb", -1) : -1;
        return size >= 0 ? size : null;
    }

    private static Boolean flag(JsonElement item, String field) {
        JsonElement value = item.getAsJsonObject().get(field);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()
                ? value.getAsBoolean() : null;
    }

    private static Repo.LocalSignals signals(JsonElement item) {
        if (item == null || !item.isJsonObject()) return null;
        return new Repo.LocalSignals(flag(item, "hasDockerCompose"), flag(item, "hasDockerfile"),
                flag(item, "hasEnvExample"), flag(item, "hasManifest"), flag(item, "hasTests"),
                flag(item, "hasReadmeSetup"));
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

    public static String snapshot(Repo repo) {
        JsonObject obj = new JsonObject();
        obj.addProperty("id", repo.id());
        obj.addProperty("fullName", repo.fullName());
        obj.addProperty("name", repo.name());
        obj.addProperty("owner", repo.owner());
        obj.addProperty("description", repo.description());
        obj.addProperty("descriptionZh", repo.descriptionZh());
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
        obj.addProperty("poolType", repo.poolType());
        obj.addProperty("track", repo.track());
        JsonArray tracks = new JsonArray();
        repo.tracks().forEach(tracks::add);
        obj.add("tracks", tracks);
        obj.addProperty("skillKind", repo.skillKind());
        obj.addProperty("difficulty", repo.difficulty());
        obj.addProperty("deployMode", repo.deployMode());
        obj.addProperty("learnScore", repo.learnScore());
        obj.addProperty("isHotFeatured", repo.isHotFeatured());
        obj.addProperty("sizeKb", repo.sizeKb());
        obj.addProperty("isFork", repo.isFork());
        obj.addProperty("isTemplate", repo.isTemplate());
        obj.addProperty("hasDockerCompose", repo.hasDockerCompose());
        Repo.LocalSignals signals = repo.localSignals();
        if (signals != null) {
            JsonObject local = new JsonObject();
            local.addProperty("hasDockerCompose", signals.hasDockerCompose());
            local.addProperty("hasDockerfile", signals.hasDockerfile());
            local.addProperty("hasEnvExample", signals.hasEnvExample());
            local.addProperty("hasManifest", signals.hasManifest());
            local.addProperty("hasTests", signals.hasTests());
            local.addProperty("hasReadmeSetup", signals.hasReadmeSetup());
            obj.add("localSignals", local);
        }
        obj.addProperty("deltaSource", repo.deltaSource());
        obj.addProperty("velocityScore", repo.velocityScore());
        obj.addProperty("inCatalog", repo.inCatalog());
        obj.addProperty("catalogVersion", repo.catalogVersion());
        return obj.toString();
    }
}
