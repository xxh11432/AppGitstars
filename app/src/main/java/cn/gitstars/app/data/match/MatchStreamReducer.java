package cn.gitstars.app.data.match;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.annotations.SerializedName;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import cn.gitstars.app.data.detail.SafeLinks;
import cn.gitstars.app.data.match.MatchState.Breakdown;
import cn.gitstars.app.data.match.MatchState.Candidate;
import cn.gitstars.app.data.match.MatchState.Check;
import cn.gitstars.app.data.match.MatchState.Condition;
import cn.gitstars.app.data.match.MatchState.Evidence;
import cn.gitstars.app.data.match.MatchState.Phase;
import cn.gitstars.app.data.match.MatchState.Requirement;
import cn.gitstars.app.data.match.MatchState.Stage;
import cn.gitstars.app.data.match.MatchState.Status;
import cn.gitstars.app.data.repo.Repo;
import cn.gitstars.app.data.repo.RepoJson;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Problem;
import cn.gitstars.app.network.SseClient;

/** Serial per attempt. There are at most ten whole candidate events, no token deltas. */
public final class MatchStreamReducer implements SseClient.Listener {
    static final Set<String> EVENTS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "status", "parsed", "candidate", "done", "error")));
    private static final Gson GSON = new Gson();

    private static final class QueryFields {
        @SerializedName(value = "searchQuery", alternate = "search_query") String query;
        @SerializedName(value = "subQuestions", alternate = "sub_questions") JsonElement questions;
        @SerializedName(value = "normalizedTerms", alternate = "normalized_terms") JsonElement terms;
    }

    private final long generation;
    private final Consumer<MatchState> output;
    private final List<Candidate> candidates = new ArrayList<>();
    private Phase phase = Phase.RUNNING;
    private Stage stage = Stage.CONNECTING;
    private Requirement requirement;
    private Long ideaId;
    private int total = -1;
    private long tookMs = -1;
    private boolean cached;

    MatchStreamReducer(long generation, Consumer<MatchState> output) {
        this.generation = generation;
        this.output = output;
    }

    private MatchState snapshot(Problem error) {
        return new MatchState(generation, phase, stage, requirement, candidates, ideaId, total, tookMs, cached, error);
    }

    synchronized MatchState initial() { return snapshot(null); }

    @Override public synchronized boolean event(String name, String data, String id) throws Problem {
        if (phase != Phase.RUNNING) return true;
        if (!EVENTS.contains(name)) return false;
        try {
            JsonObject obj = JsonParser.parseString(data).getAsJsonObject();
            switch (name) {
                case "status" -> stage = switch (Json.str(obj, "stage")) {
                    case "filtering" -> Stage.FILTERING;
                    case "retrieving" -> Stage.RETRIEVING;
                    case "reranking" -> Stage.RERANKING;
                    default -> stage;
                };
                case "parsed" -> {
                    Requirement parsed = requirement(obj.getAsJsonObject("requirement"));
                    readId(obj);
                    requirement = parsed;
                }
                case "candidate" -> {
                    if (candidates.size() >= 10) throw Problem.format();
                    candidates.add(candidate(obj));
                }
                case "done" -> {
                    if (Json.number(obj, "total", -1) != candidates.size()) throw Problem.format();
                    boolean replay = flag(obj, "cached", false);
                    readId(obj);
                    cached = replay;
                    total = candidates.size();
                    tookMs = Json.number(obj, "tookMs", -1);
                    finish(Phase.DONE, null);
                    return true;
                }
                case "error" -> {
                    int status = switch (Json.str(obj, "code")) {
                        case "quota_exceeded", "token_budget_exceeded" -> 429;
                        case "unauthorized" -> 401;
                        case "idea_not_found" -> 404;
                        case "empty_requirement" -> 400;
                        default -> 500;
                    };
                    finish(Phase.FAILED, SseClient.problem(status, obj, null, Json.str(obj, "requestId")));
                    return true;
                }
            }
        } catch (RuntimeException invalid) {
            throw Problem.format();
        }
        output.accept(snapshot(null));
        return false;
    }

    private void readId(JsonObject obj) throws Problem {
        if (!obj.has("ideaId") || obj.get("ideaId").isJsonNull()) return;
        long next = Json.number(obj, "ideaId", 0);
        if (next <= 0) throw Problem.format();
        ideaId = next;
    }

    private static Requirement requirement(JsonObject obj) throws Problem {
        if (obj == null) throw Problem.format();
        QueryFields fields = GSON.fromJson(obj, QueryFields.class);
        List<Condition> must = new ArrayList<>(), should = new ArrayList<>();
        for (JsonElement item : array(obj.get("must"))) must.add(condition(item));
        for (JsonElement item : array(obj.get("should"))) should.add(condition(item));
        return new Requirement(Json.str(obj, "goal"), Json.or(fields.query, ""), strings(fields.questions),
                strings(fields.terms), must, should, strings(obj.get("exclude")), flag(obj, "degraded", false));
    }

    private static Condition condition(JsonElement item) throws Problem {
        String key = Json.str(item, "key");
        JsonElement value = Json.object(item).get("value");
        if (key.isEmpty() || value == null || value.isJsonNull() || value.isJsonObject()) throw Problem.format();
        if (value.isJsonArray()) {
            for (JsonElement entry : value.getAsJsonArray()) {
                if (!entry.isJsonPrimitive() || !entry.getAsJsonPrimitive().isString()) throw Problem.format();
            }
        }
        return new Condition(key, value, Json.str(item, "note"));
    }

    private static Candidate candidate(JsonObject obj) throws Problem {
        JsonObject wire = Json.child(obj, "repo");
        String name = Json.str(wire, "fullName");
        if (!SafeLinks.validName(name)) throw Problem.format();
        boolean indexed = flag(wire, "indexed", true) && flag(obj, "indexed", true)
                && Json.number(wire, "id", 0) > 0;
        Repo repo = indexed ? RepoJson.parse(wire) : null;
        String description = indexed ? repo.summary() : Json.or(RepoJson.descriptionZh(wire), Json.str(wire, "description"));
        JsonObject parts = Json.child(obj, "breakdown");
        Breakdown breakdown = parts.size() == 0 ? null : new Breakdown(score(parts, "semantic"),
                score(parts, "coverage"), score(parts, "maintenance"),
                parts.has("volume") ? score(parts, "volume") : 0);
        List<Check> checks = new ArrayList<>();
        for (JsonElement item : array(obj.get("conditions"))) {
            Status status = switch (Json.str(item, "status")) {
                case "hit" -> Status.HIT;
                case "miss" -> Status.MISS;
                default -> Status.UNKNOWN;
            };
            checks.add(new Check(condition(item), status));
        }
        List<Evidence> evidence = new ArrayList<>();
        for (JsonElement item : array(obj.get("evidence"))) {
            JsonElement snippet = Json.object(item).get("snippet");
            if (snippet == null || !snippet.isJsonPrimitive() || !snippet.getAsJsonPrimitive().isString()
                    || Json.text(snippet).isEmpty()) continue;
            String url = Json.or(Json.str(item, "sourceUrl"), Json.str(item, "source_url"));
            evidence.add(new Evidence(Json.str(item, "section"), snippet.getAsString(),
                    SafeLinks.isHttps(url) ? url : ""));
        }
        Double fit = obj.has("fit") && !obj.get("fit").isJsonNull() ? score(obj, "fit") : null;
        return new Candidate(name, repo, description, fit, breakdown, strings(obj.get("reasons")),
                strings(obj.get("risks")), checks, evidence);
    }

    private static double score(JsonObject obj, String key) throws Problem {
        JsonElement value = obj.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) throw Problem.format();
        double score = value.getAsDouble();
        if (!Double.isFinite(score) || score < 0 || score > 1) throw Problem.format();
        return score;
    }

    private static boolean flag(JsonObject obj, String key, boolean fallback) throws Problem {
        JsonElement value = obj.get(key);
        if (value == null) return fallback;
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) throw Problem.format();
        return value.getAsBoolean();
    }

    private static Iterable<JsonElement> array(JsonElement value) throws Problem {
        if (value == null || value.isJsonNull()) return Collections.emptyList();
        if (!value.isJsonArray()) throw Problem.format();
        return value.getAsJsonArray();
    }

    private static List<String> strings(JsonElement value) throws Problem {
        List<String> result = new ArrayList<>();
        for (JsonElement item : array(value)) {
            if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) throw Problem.format();
            if (!Json.text(item).isEmpty()) result.add(Json.text(item));
        }
        return result;
    }

    private void finish(Phase terminal, Problem error) {
        if (phase != Phase.RUNNING) return;
        phase = terminal;
        output.accept(snapshot(error));
    }

    @Override public synchronized void failure(Problem error) {
        boolean interrupted = "offline".equals(error.code) || "eof".equals(error.code) || "idle".equals(error.code);
        finish(interrupted ? Phase.INTERRUPTED : Phase.FAILED, error);
    }

    synchronized void stop() { finish(Phase.CANCELLED, null); }
}
