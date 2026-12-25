package cn.gitstars.app.data.compare;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Problem;
import cn.gitstars.app.network.SseClient;

/** Main-thread owner. A request uses an immutable selection and a single account snapshot. */
public final class CompareRepository {
    public static final int MAX_CHARS = 4000;
    private final CompareBasket basket;
    private final Executor main;
    private final Consumer<CompareState> changed;
    private final BiConsumer<Api, Problem> expired;
    private final Runnable refreshQuota;
    private Api api;
    private SseClient client;
    private SseClient.Stream stream;
    private CompareStreamReducer reducer;
    private CompareState state = CompareState.idle(-1);
    private String draft = "";
    private Long ideaId;
    private long attempt;

    public CompareRepository(CompareBasket basket, Executor main, Consumer<CompareState> changed,
                             BiConsumer<Api, Problem> expired, Runnable refreshQuota) {
        this.basket = basket;
        this.main = main;
        this.changed = changed;
        this.expired = expired;
        this.refreshQuota = refreshQuota;
    }

    public CompareState state() { return state; }
    public String draft() { return draft; }
    public boolean reusing() { return ideaId != null; }
    public int length() { return draft.codePointCount(0, draft.length()); }
    public boolean hasRequirement() {
        return reusing() || draft.codePoints().anyMatch(c -> !Character.isWhitespace(c) && !Character.isSpaceChar(c));
    }
    public boolean ready() {
        return !state.busy() && basket.ready() && hasRequirement() && length() <= MAX_CHARS;
    }

    public void bind(long generation, Api snapshot) {
        if (generation == state.generation() && api == snapshot) return;
        attempt++;
        if (stream != null) stream.cancel();
        if (client != null) client.close();
        stream = null;
        reducer = null;
        client = null;
        draft = "";
        ideaId = null;
        api = snapshot;
        state = CompareState.idle(generation);
        changed.accept(state);
    }

    public void useIdea(long generation, String original, Long id) {
        if (generation != state.generation() || api == null || state.busy()
                || original == null || id != null && id <= 0) return;
        draft = original;
        ideaId = id;
        changed.accept(state);
    }

    public void edit(String value) {
        if (state.busy() || draft.equals(value)) return;
        draft = value;
        ideaId = null;
    }

    public void send() {
        if (api == null || !ready()) return;
        Api snapshot = api;
        long sequence = ++attempt;
        List<String> names = basket.snapshot();
        JsonArray keys = new JsonArray();
        for (String key : names) keys.add(key);
        JsonObject body = new JsonObject();
        body.add("repoKeys", keys);
        body.addProperty("force", false);
        if (ideaId == null) body.addProperty("rawText", draft);
        else body.addProperty("ideaId", ideaId);
        reducer = new CompareStreamReducer(state.generation(), names, next -> main.execute(() -> {
            if (attempt != sequence || snapshot != api || next.generation() != state.generation()) return;
            if (next.error() != null && next.error().status == 401) {
                expired.accept(snapshot, next.error());
                return;
            }
            state = next;
            if (!next.busy()) {
                stream = null;
                reducer = null;
                refreshQuota.run();
            }
            changed.accept(next);
        }));
        state = reducer.initial();
        changed.accept(state);
        if (attempt != sequence) return;
        try {
            if (client == null) client = new SseClient(snapshot);
            stream = client.post("ai/compare", body, CompareStreamReducer.EVENTS, reducer);
        } catch (Problem error) {
            reducer.failure(error);
        }
    }

    public void stop() {
        if (stream != null) stream.cancel();
        if (reducer != null) reducer.stop();
    }

    public void close() {
        boolean cancelled = state.busy();
        bind(-1, null);
        if (cancelled) refreshQuota.run();
    }
}
