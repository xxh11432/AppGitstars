package cn.gitstars.app.data.chat;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import cn.gitstars.app.data.repo.RepoJson;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Problem;
import cn.gitstars.app.network.SseClient;

/** One attempt. The same monitor serializes IO, the trailing flush and explicit stop. */
public final class ChatStreamReducer implements SseClient.Listener {
    static final Set<String> EVENTS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "meta", "status", "tool", "repos", "delta", "done", "error")));
    private static final ScheduledExecutorService TIMER = Executors.newSingleThreadScheduledExecutor();
    interface Scheduler { void after(long ms, Runnable task); }

    public enum Phase {
        CONNECTING, RECEIVING, DONE, INTERRUPTED, FAILED, CANCELLED;
        public boolean active() { return this == CONNECTING || this == RECEIVING; }
    }
    public enum Step { UNDERSTAND, RETRIEVE, ANSWER }
    public record Repo(String fullName, String description, String descriptionZh, boolean external,
                       String language, Integer stars) {
        public String displayDescription() { return Json.or(descriptionZh, description); }
    }
    public record Answer(Phase phase, Long conversationId, String requestId, boolean resumed,
                         boolean replay, String progress, String text, List<Repo> repos,
                         long tookMs, Problem error, Step step) {
        @Override public String toString() { return phase.name(); }
    }

    private final Consumer<Answer> output;
    private final Scheduler scheduler;
    private final StringBuilder text = new StringBuilder();
    private final Map<String, Repo> repos = new LinkedHashMap<>();
    private final Answer previous;
    private Phase phase = Phase.CONNECTING;
    private Step step = Step.UNDERSTAND;
    private boolean resumed, replay, pending;
    private Long conversationId;
    private String requestId = "", progress = "正在连接";
    private long tookMs = -1;

    ChatStreamReducer(Long conversationId, Answer previous, Consumer<Answer> output) {
        this(conversationId, previous, output, (ms, task) -> TIMER.schedule(task, ms, TimeUnit.MILLISECONDS));
    }

    ChatStreamReducer(Long conversationId, Answer previous, Consumer<Answer> output, Scheduler scheduler) {
        this.conversationId = conversationId;
        this.previous = previous;
        this.output = output;
        this.scheduler = scheduler;
    }

    synchronized Answer snapshot(Problem error) {
        // A retry starts with a fresh buffer. Keep the old partial visible until replacement
        // text arrives, including when reconnecting fails before the first new delta.
        boolean fallback = previous != null && text.length() == 0 && phase != Phase.DONE;
        return new Answer(phase, conversationId, requestId, resumed, replay, progress,
                fallback ? previous.text : text.toString(),
                fallback && repos.isEmpty() ? previous.repos : Collections.unmodifiableList(new ArrayList<>(repos.values())),
                tookMs, error, step);
    }

    @Override public synchronized boolean event(String name, String data, String id) throws Problem {
        if (!phase.active()) return true;
        if (!EVENTS.contains(name)) return false;
        JsonElement parsed;
        try { parsed = JsonParser.parseString(data); }
        catch (RuntimeException ignored) { throw Problem.format(); }
        if (!parsed.isJsonObject()) throw Problem.format();
        JsonObject value = parsed.getAsJsonObject();
        phase = Phase.RECEIVING;
        switch (name) {
            case "meta" -> {
                updateConversation(value);
                String ref = Json.str(value, "requestId");
                if (ref.matches("[a-zA-Z0-9_-]{1,64}")) requestId = ref;
                resumed = flag(value, "resumed", false);
                replay = flag(value, "replay", false);
                if (replay) {
                    text.setLength(0);
                    repos.clear();
                }
                progress = replay ? "正在回放" : resumed ? "正在恢复" : "正在思考";
            }
            case "status" -> {
                step = switch (Json.str(value, "stage")) {
                    case "calling_tool" -> Step.RETRIEVE;
                    case "answering" -> Step.ANSWER;
                    default -> Step.UNDERSTAND;
                };
                progress = switch (step) {
                    case UNDERSTAND -> "正在思考";
                    case RETRIEVE -> "正在检索";
                    case ANSWER -> "正在回答";
                };
            }
            case "tool" -> {
                step = Step.RETRIEVE;
                progress = flag(value, "ok", true) ? "正在整理检索结果" : "部分检索未成功";
            }
            case "repos" -> {
                merge(value.get("items"));
                if (text.length() == 0) step = Step.RETRIEVE;
            }
            case "delta" -> {
                JsonElement chunk = value.get("text");
                if (chunk == null || !chunk.isJsonPrimitive() || !chunk.getAsJsonPrimitive().isString()) {
                    throw Problem.format();
                }
                text.append(chunk.getAsString()); // whitespace is significant
                step = Step.ANSWER;
                progress = "正在回答";
            }
            case "done" -> {
                updateConversation(value);
                tookMs = Json.number(value, "tookMs", -1);
                finish(Phase.DONE, null);
                return true;
            }
            case "error" -> {
                String code = Json.str(value, "code");
                int status = switch (code) {
                    case "quota_exceeded", "token_budget_exceeded" -> 429;
                    case "unauthorized" -> 401;
                    default -> 500;
                };
                finish(Phase.FAILED, SseClient.problem(status, value, null, requestId));
                return true;
            }
        }
        if (!pending) {
            pending = true;
            scheduler.after(50, this::flush);
        }
        return false;
    }

    private static boolean flag(JsonObject obj, String key, boolean fallback) throws Problem {
        JsonElement field = obj.get(key);
        if (field == null || field.isJsonNull()) return fallback;
        if (!field.isJsonPrimitive() || !field.getAsJsonPrimitive().isBoolean()) throw Problem.format();
        return field.getAsBoolean();
    }

    private void updateConversation(JsonObject obj) throws Problem {
        if (!obj.has("conversationId") || obj.get("conversationId").isJsonNull()) return;
        long id = Json.number(obj, "conversationId", 0);
        if (id <= 0 || conversationId != null && id != conversationId) throw Problem.format();
        conversationId = id;
    }

    private void merge(JsonElement items) throws Problem {
        if (items == null || !items.isJsonArray()) throw Problem.format();
        for (JsonElement item : items.getAsJsonArray()) {
            String name = Json.str(item, "fullName");
            if (name.isEmpty()) throw Problem.format();
            String key = name.toLowerCase(Locale.ROOT);
            Repo old = repos.get(key);
            String description = Json.or(Json.str(item, "description"), old == null ? "" : old.description);
            String descriptionZh = Json.or(RepoJson.descriptionZh(item), old == null ? "" : old.descriptionZh);
            boolean indexed = flag(item.getAsJsonObject(), "indexed", old == null || !old.external);
            JsonElement lang = item.getAsJsonObject().get("language");
            String language = lang != null && lang.isJsonPrimitive() && lang.getAsJsonPrimitive().isString()
                    ? lang.getAsString().trim() : old == null ? "" : old.language;
            Integer stars = old == null ? null : old.stars;
            JsonElement count = item.getAsJsonObject().get("stars");
            if (count != null && count.isJsonPrimitive() && count.getAsJsonPrimitive().isNumber()) {
                long n = Json.number(item, "stars", -1);
                if (n >= 0 && n <= Integer.MAX_VALUE) stars = (int) n;
            }
            repos.put(key, new Repo(name, description, descriptionZh, !indexed, language, stars));
        }
    }

    private synchronized void flush() {
        pending = false;
        if (phase.active()) output.accept(snapshot(null));
    }

    private void finish(Phase terminal, Problem error) {
        if (!phase.active()) return;
        phase = terminal;
        progress = "";
        output.accept(snapshot(error)); // force the final complete buffer, even within the first 50ms
    }

    @Override public synchronized void failure(Problem error) {
        boolean interrupted = "offline".equals(error.code) || "eof".equals(error.code) || "idle".equals(error.code);
        finish(interrupted ? Phase.INTERRUPTED : Phase.FAILED, error);
    }

    synchronized void stop() { finish(Phase.CANCELLED, null); }
}
