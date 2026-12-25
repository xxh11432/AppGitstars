package cn.gitstars.app.data.chat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import cn.gitstars.app.data.chat.ChatStreamReducer.Answer;
import cn.gitstars.app.data.chat.ChatStreamReducer.Phase;
import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Problem;
import cn.gitstars.app.network.SseClient;

/** Main-thread owner of one in-memory conversation. No view owns a stream. */
public final class ChatRepository {
    public record Turn(String question, Answer answer) {
        @Override public String toString() { return answer.toString(); }
    }
    public record State(long generation, List<Turn> turns) {
        public Turn last() { return turns.isEmpty() ? null : turns.get(turns.size() - 1); }
        public boolean busy() { return last() != null && last().answer.phase().active(); }
        public boolean retryable() { return last() != null && !busy() && last().answer.phase() != Phase.DONE; }
    }

    private final Executor main;
    private final Consumer<State> changed;
    private final BiConsumer<Api, Problem> expired;
    private State state = new State(-1, Collections.emptyList());
    private Api api;
    private SseClient client;
    private SseClient.Stream stream;
    private ChatStreamReducer reducer;
    private ChatRequest request;
    private boolean userSaved;
    private long attempt;
    private String draft = "";

    public ChatRepository(Executor main, Consumer<State> changed, BiConsumer<Api, Problem> expired) {
        this.main = main;
        this.changed = changed;
        this.expired = expired;
    }

    public void bind(long generation, Api snapshot) {
        if (state.generation == generation && snapshot == api) return;
        attempt++;
        if (stream != null) stream.cancel();
        if (client != null) client.close();
        stream = null;
        reducer = null;
        draft = "";
        request = null;
        userSaved = false;
        api = snapshot;
        client = api == null ? null : new SseClient(api);
        state = new State(generation, Collections.emptyList());
        changed.accept(state);
    }

    public State state() { return state; }
    public String draft() { return draft; }
    public boolean userSaved() { return userSaved; }
    public void edit(String value) { if (api != null) draft = value; }
    public static boolean valid(String value) { return ChatRequest.valid(value); }

    public void send() {
        if (api == null || state.busy() || !valid(draft)) return;
        String question = draft;
        draft = "";
        request = ChatRequest.create(state.turns, question);
        userSaved = false;
        start(question, false, true);
    }

    /** Only explicit confirmation can suppress the user write. Meta precedes that write. */
    public void retry(State expected, boolean confirmedSaved) {
        if (api == null || state != expected || !state.retryable()) return;
        if (confirmedSaved && state.last().answer.conversationId() == null) return;
        userSaved |= confirmedSaved;
        if (draft.equals(state.last().question)) draft = "";
        start(state.last().question, true, !userSaved);
    }

    private void start(String question, boolean replace, boolean persistUser) {
        long sequence = ++attempt;
        long generation = state.generation;
        Api snapshot = api;
        Answer last = state.last() == null ? null : state.last().answer;
        Long conversationId = last == null ? null : last.conversationId();
        reducer = new ChatStreamReducer(conversationId, replace ? last : null, answer -> main.execute(() -> {
            if (sequence != attempt || generation != state.generation || snapshot != api) return;
            if (answer.error() != null && answer.error().status == 401) {
                expired.accept(snapshot, answer.error());
                return;
            }
            if (!answer.phase().active()) {
                stream = null;
                reducer = null;
            }
            publish(question, answer, true);
        }));
        publish(question, reducer.snapshot(null), replace);
        if (sequence != attempt) return;
        try {
            stream = client.post("ai/chat/stream", request.body(conversationId, persistUser),
                    ChatStreamReducer.EVENTS, reducer);
        } catch (Problem error) {
            reducer.failure(error);
        }
    }

    private void publish(String question, Answer answer, boolean replace) {
        List<Turn> turns = new ArrayList<>(state.turns);
        Turn row = new Turn(question, answer);
        if (replace) turns.set(turns.size() - 1, row);
        else turns.add(row);
        state = new State(state.generation, Collections.unmodifiableList(turns));
        changed.accept(state);
    }

    public void stop() {
        if (stream != null) stream.cancel();
        if (reducer != null) reducer.stop();
    }
}
