package cn.gitstars.app.data.match;

import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Problem;
import cn.gitstars.app.network.SseClient;

/** One screen, one current account. All public operations run on the main thread. */
public final class MatchRepository {
    private final Executor main;
    private final Consumer<MatchState> changed;
    private final BiConsumer<Api, Problem> expired;
    private final Runnable refreshQuota;
    private MatchState state = MatchState.idle(-1);
    private Api api;
    private SseClient client;
    private SseClient.Stream stream;
    private MatchStreamReducer reducer;
    private long attempt;
    private String draft = "";
    private Long savedId;
    private MatchRequest submitted;

    public MatchRepository(Executor main, Consumer<MatchState> changed,
                           BiConsumer<Api, Problem> expired, Runnable refreshQuota) {
        this.main = main;
        this.changed = changed;
        this.expired = expired;
        this.refreshQuota = refreshQuota;
    }

    public void bind(long generation, Api snapshot) {
        if (state.generation() == generation && api == snapshot) return;
        attempt++;
        if (stream != null) stream.cancel();
        if (client != null) client.close();
        stream = null;
        reducer = null;
        draft = "";
        submitted = null;
        savedId = null;
        api = snapshot;
        client = snapshot == null ? null : new SseClient(snapshot);
        state = MatchState.idle(generation);
        changed.accept(state);
    }

    public MatchState state() { return state; }
    public String draft() { return draft; }
    public boolean reusing() { return savedId != null; }
    public MatchRequest submitted() {
        if (submitted == null || state.ideaId() == null) return submitted;
        return new MatchRequest(submitted.rawText(), state.ideaId(), submitted.limit());
    }

    public void useIdea(long generation, MatchRequest original) {
        if (api == null || generation != state.generation() || state.phase() != MatchState.Phase.IDLE) return;
        savedId = original.ideaId();
        draft = original.rawText();
        changed.accept(state);
    }

    public void edit(String text) {
        if (api == null || state.busy() || draft.equals(text)) return;
        draft = text;
        savedId = null;
    }

    public void send() {
        if (api == null || state.busy() || !MatchRequest.valid(draft)) return;
        MatchRequest request = new MatchRequest(draft, savedId, MatchRequest.DEFAULT_LIMIT);
        submitted = request;
        Api snapshot = api;
        long sequence = ++attempt;
        reducer = new MatchStreamReducer(state.generation(), next -> main.execute(() -> {
            if (sequence != attempt || next.generation() != state.generation() || api != snapshot) return;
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
        if (sequence != attempt) return;
        try {
            stream = client.post("ai/match", request.body(), MatchStreamReducer.EVENTS, reducer);
        } catch (Problem error) {
            reducer.failure(error);
        }
    }

    public void stop() {
        if (stream != null) stream.cancel();
        if (reducer != null) reducer.stop();
    }

    /** An explicit screen exit still settles the current account's quota. Rotation retains the owner. */
    public void close() {
        boolean cancelled = state.busy();
        bind(-1, null);
        if (cancelled) refreshQuota.run();
    }
}
