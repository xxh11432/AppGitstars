package cn.gitstars.app.data.compare;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import cn.gitstars.app.data.compare.CompareState.Cell;
import cn.gitstars.app.data.compare.CompareState.Dimension;
import cn.gitstars.app.data.compare.CompareState.Evidence;
import cn.gitstars.app.data.compare.CompareState.Key;
import cn.gitstars.app.data.compare.CompareState.Phase;
import cn.gitstars.app.data.compare.CompareState.Plan;
import cn.gitstars.app.data.compare.CompareState.Verdict;
import cn.gitstars.app.data.detail.SafeLinks;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Problem;
import cn.gitstars.app.network.SseClient;

/** One reducer per POST. Synchronization serializes a user stop with network delivery. */
public final class CompareStreamReducer implements SseClient.Listener {
    static final Set<String> EVENTS = Collections.unmodifiableSet(new HashSet<>(
            Arrays.asList("plan", "cell", "verdict", "done", "error")));
    private final long generation;
    private final List<String> requested;
    private final Consumer<CompareState> output;
    private final Map<Key, Cell> cells = new HashMap<>();
    private Phase phase = Phase.RUNNING;
    private Plan plan;
    private Verdict verdict;
    private Long comparisonId;
    private String generatedAt = "";
    private boolean cached;
    private long tookMs = -1;

    CompareStreamReducer(long generation, List<String> requested, Consumer<CompareState> output) {
        this.generation = generation;
        this.requested = requested;
        this.output = output;
    }

    private CompareState snapshot(Problem error) {
        return new CompareState(generation, phase, plan, cells, verdict, comparisonId, generatedAt,
                cached, tookMs, error);
    }

    CompareState initial() { return snapshot(null); }

    @Override public synchronized boolean event(String name, String data, String id) {
        if (phase != Phase.RUNNING) return true;
        if (!EVENTS.contains(name)) return false;
        try {
            JsonObject obj = JsonParser.parseString(data).getAsJsonObject();
            if (plan == null && !name.equals("plan") && !name.equals("error")) throw Problem.format();
            switch (name) {
                case "plan" -> {
                    if (plan != null) throw Problem.format();
                    plan = parsePlan(obj);
                    cached = plan.cached();
                }
                case "cell" -> readCell(obj);
                case "verdict" -> {
                    List<String> recommended = strings(obj, "recommended");
                    if (!plan.repos().containsAll(recommended)) throw Problem.format();
                    verdict = new Verdict(recommended, strings(obj, "reasons"), strings(obj, "caveats"));
                }
                case "done" -> {
                    cached = flag(obj, "cached", cached);
                    generatedAt = text(obj.get("generatedAt"));
                    tookMs = Json.number(obj, "tookMs", -1);
                    JsonElement field = obj.get("comparisonId");
                    long number = Json.number(obj, "comparisonId", -1);
                    if (number > 0 && field.isJsonPrimitive() && field.getAsJsonPrimitive().isNumber()) {
                        comparisonId = number;
                    }
                    phase = Phase.DONE;
                }
                case "error" -> {
                    int status = switch (Json.str(obj, "code")) {
                        case "unauthorized" -> 401;
                        case "quota_exceeded" -> 429;
                        case "repo_not_found", "idea_not_found" -> 404;
                        case "invalid_repos", "empty_requirement" -> 400;
                        default -> 500;
                    };
                    throw SseClient.problem(status, obj, null, Json.str(obj, "requestId"));
                }
            }
        } catch (Problem problem) {
            failure(problem);
            return true;
        } catch (RuntimeException malformed) {
            failure(Problem.format());
            return true;
        }
        output.accept(snapshot(null));
        return phase != Phase.RUNNING;
    }

    private Plan parsePlan(JsonObject obj) throws Problem {
        String version = required(obj, "schemaVersion");
        if (!version.equals("v1")) throw Problem.local("暂不支持此对比版本，请升级应用后重试");
        List<Dimension> dimensions = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        for (JsonElement item : obj.getAsJsonArray("dimensions")) {
            String key = required(item, "key");
            if (!keys.add(key) || dimensions.size() >= 8) throw Problem.format();
            dimensions.add(new Dimension(key, required(item, "label")));
        }
        List<String> repos = new ArrayList<>();
        for (JsonElement item : obj.getAsJsonArray("repos")) {
            String repo = required(item, "fullName");
            if (!requested.contains(repo) || repos.contains(repo)) throw Problem.format();
            repos.add(repo);
        }
        if (dimensions.isEmpty() || repos.size() != requested.size()) throw Problem.format();
        return new Plan(version, dimensions, repos, flag(obj, "cached", false));
    }

    private void readCell(JsonObject obj) throws Problem {
        Key key = new Key(required(obj, "dimensionKey"), required(obj, "repoKey"));
        if (!plan.repos().contains(key.repoKey()) || plan.dimensions().stream()
                .noneMatch(d -> d.key().equals(key.dimensionKey()))) throw Problem.format();
        List<Evidence> evidence = new ArrayList<>();
        if (obj.has("evidence") && !obj.get("evidence").isJsonNull()) {
            for (JsonElement row : obj.getAsJsonArray("evidence")) {
                String snippet = text(Json.object(row).get("snippet"));
                if (snippet.isEmpty() || snippet.equals("信息不足")) continue;
                String url = Json.str(row, "sourceUrl");
                evidence.add(new Evidence(Json.str(row, "section"), snippet,
                        SafeLinks.isHttps(url) ? url : "", Json.str(row, "chunkType")));
            }
        }
        JsonElement score = obj.get("confidence");
        if (score != null && (!score.isJsonPrimitive() || !score.getAsJsonPrimitive().isNumber())) {
            throw Problem.format();
        }
        double confidence = score == null ? 0 : score.getAsDouble();
        if (!Double.isFinite(confidence) || confidence < 0 || confidence > 1) throw Problem.format();
        cells.put(key, new Cell(text(obj.get("value")), confidence, evidence));
    }

    private static boolean flag(JsonObject obj, String key, boolean fallback) throws Problem {
        if (!obj.has(key)) return fallback;
        if (!obj.getAsJsonPrimitive(key).isBoolean()) throw Problem.format();
        return obj.get(key).getAsBoolean();
    }

    private static String text(JsonElement item) {
        if (item == null || !item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) return "";
        String value = item.getAsString().trim();
        return value.codePoints().anyMatch(c -> !Character.isWhitespace(c) && !Character.isSpaceChar(c))
                ? value : "";
    }

    private static String required(JsonElement obj, String field) throws Problem {
        String value = text(Json.object(obj).get(field));
        if (value.isEmpty()) throw Problem.format();
        return value;
    }

    private static List<String> strings(JsonObject obj, String field) {
        List<String> result = new ArrayList<>();
        if (obj.has(field)) for (JsonElement item : obj.getAsJsonArray(field)) {
            String value = text(item);
            if (!value.isEmpty()) result.add(value);
        }
        return result;
    }

    @Override public synchronized void failure(Problem error) {
        if (phase != Phase.RUNNING) return;
        phase = switch (error.code) {
            case "eof", "offline", "idle" -> Phase.INTERRUPTED;
            default -> Phase.FAILED;
        };
        output.accept(snapshot(error));
    }

    synchronized void stop() {
        if (phase != Phase.RUNNING) return;
        phase = Phase.CANCELLED;
        output.accept(snapshot(null));
    }
}
