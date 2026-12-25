package cn.gitstars.app.data.chat;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import cn.gitstars.app.AuthFixture;
import cn.gitstars.app.data.chat.ChatRepository.Turn;
import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Problem;
import okhttp3.mockwebserver.MockResponse;

import static cn.gitstars.app.data.chat.ChatStreamReducer.Phase.*;
import static org.junit.Assert.*;

public class ChatRepositoryTest {
    private static final String META = "event: meta\ndata: {\"conversationId\":13}\n\n";
    private static final String PART = "event: delta\ndata: {\"text\":\"part\"}\n\n";
    private static final String DONE_EVENT = "event: done\ndata: {}\n\n";
    private final BlockingQueue<Runnable> main = new LinkedBlockingQueue<>();
    private final List<ChatRepository.State> states = new ArrayList<>();
    private AuthFixture f;
    private Api api, expired;
    private ChatRepository chat;

    @Before public void setup() throws IOException {
        f = new AuthFixture();
        api = new Api(f.origin());
        chat = new ChatRepository(main::add, states::add, (snapshot, error) -> {
            assertEquals(401, error.status);
            expired = snapshot;
            chat.bind(2, null);
        });
        chat.bind(1, api);
    }

    @After public void close() throws IOException {
        chat.bind(-1, null);
        api.close(false);
        f.close();
    }

    private static MockResponse stream(String events) {
        return new MockResponse().setHeader("Content-Type", "text/event-stream").setBody(events);
    }

    private void send(String input, MockResponse response) {
        f.server.enqueue(response);
        chat.edit(input);
        chat.send();
    }

    private JsonObject body() throws Exception {
        var recorded = f.server.takeRequest(4, TimeUnit.SECONDS);
        assertNotNull(recorded);
        assertEquals("/ai/chat/stream", recorded.getPath());
        return JsonParser.parseString(recorded.getBody().readUtf8()).getAsJsonObject();
    }

    private Runnable next() throws InterruptedException {
        Runnable action = main.poll(4, TimeUnit.SECONDS);
        assertNotNull(action);
        return action;
    }

    private void finish() throws Exception {
        while (chat.state().busy()) next().run();
    }

    @Test public void guestAndInvalidQuestionsAreBlocked() {
        assertTrue(ChatRepository.valid("🌸".repeat(8000)));
        assertFalse(ChatRepository.valid("\u3000\u00a0"));
        assertFalse(ChatRepository.valid("🌸".repeat(8001)));
        for (String text : List.of("   \n", "", "x".repeat(8001))) {
            chat.edit(text);
            chat.send();
        }
        chat.bind(2, null);
        chat.edit("guest");
        chat.send();
        assertTrue(chat.draft().isEmpty());
        assertTrue(chat.state().turns().isEmpty());
        assertEquals(0, f.server.getRequestCount());
    }

    @Test public void rebindAndDuplicateTapKeepOneTurnAndManualConfirmedRetryUsesOriginalPayload() throws Exception {
        send("question", stream(META + PART));
        chat.bind(1, api);
        chat.edit("draft");
        chat.send();
        JsonObject first = body();
        finish();
        assertEquals(INTERRUPTED, chat.state().last().answer().phase());
        assertEquals("part", chat.state().last().answer().text());
        assertEquals("draft", chat.draft());
        assertEquals(1, f.server.getRequestCount());
        assertTrue(first.get("persistUser").getAsBoolean());
        assertFalse(first.has("conversationId"));
        assertEquals(36, UUID.fromString(Json.str(first, "turnId")).toString().length());
        var expected = chat.state();
        f.server.enqueue(stream("event: meta\ndata: {\"replay\":true,\"resumed\":true}\n\n" + PART + DONE_EVENT));
        chat.retry(expected, true);
        chat.retry(expected, true);
        JsonObject retry = body();
        finish();
        assertEquals(first.get("turnId"), retry.get("turnId"));
        assertEquals(first.get("messages"), retry.get("messages"));
        assertEquals(13, retry.get("conversationId").getAsLong());
        assertFalse(retry.get("persistUser").getAsBoolean());
        assertEquals(DONE, chat.state().last().answer().phase());
        assertEquals("part", chat.state().last().answer().text());
        assertEquals(1, chat.state().turns().size());
        assertEquals(2, f.server.getRequestCount());
    }

    @Test public void beforeFirstEventNoAutomaticRetryOrFalsePersistenceClaim() throws Exception {
        send("question", stream(""));
        JsonObject original = body();
        finish();
        chat.retry(chat.state(), true);
        assertEquals(1, f.server.getRequestCount());
        f.server.enqueue(stream(META + PART));
        chat.retry(chat.state(), false);
        assertEquals(original, body());
        finish();
        f.server.enqueue(stream(META + PART + DONE_EVENT));
        chat.retry(chat.state(), false);
        JsonObject same = body();
        finish();
        assertTrue(same.get("persistUser").getAsBoolean());
        assertEquals(13, same.get("conversationId").getAsInt());
        assertEquals(original.get("turnId"), same.get("turnId"));
    }

    @Test public void savedConfirmationSurvivesAnotherDisconnectButDoesNotCarryIntoNewTurn() throws Exception {
        send("question", stream(META + PART));
        body();
        finish();
        f.server.enqueue(stream(""));
        chat.retry(chat.state(), true);
        assertFalse(body().get("persistUser").getAsBoolean());
        finish();
        assertTrue(chat.userSaved());
        f.server.enqueue(stream(META + PART + DONE_EVENT));
        chat.retry(chat.state(), false);
        assertFalse(body().get("persistUser").getAsBoolean());
        finish();
        send("new", stream(PART + DONE_EVENT));
        assertTrue(body().get("persistUser").getAsBoolean());
        finish();
        assertFalse(chat.userSaved());
    }

    @Test public void followUpOmitsIncompleteTurnsAndEditedQuestionHasNewKey() throws Exception {
        send("first", stream(META + PART + DONE_EVENT));
        body();
        finish();
        send("second", stream(PART + "event: error\ndata: {\"code\":\"chat_failed\"}\n\n"));
        JsonObject failed = body();
        finish();
        send("edited", stream(PART + DONE_EVENT));
        JsonObject fresh = body();
        finish();
        assertEquals(13, fresh.get("conversationId").getAsLong());
        assertNotEquals(failed.get("turnId"), fresh.get("turnId"));
        var messages = fresh.getAsJsonArray("messages");
        assertEquals(3, messages.size());
        assertEquals("first", Json.str(messages.get(0), "content"));
        assertEquals("assistant", Json.str(messages.get(1), "role"));
        assertEquals("edited", Json.str(messages.get(2), "content"));
    }

    @Test public void historyContainsOnlyWholeRecentPairs() throws Problem {
        var completed = new ArrayList<ChatStreamReducer.Answer>();
        var reducer = new ChatStreamReducer(null, null, completed::add, (ms, runnable) -> {});
        reducer.event("delta", "{\"text\":\"answer\"}", "");
        reducer.event("done", "{}", "");
        List<Turn> turns = new ArrayList<>();
        for (int i = 0; i < 30; i++) turns.add(new Turn("q" + i, completed.get(0)));
        var messages = ChatRequest.create(turns, "new").messages();
        assertEquals(39, messages.size());
        assertEquals("q11", messages.get(0).content());
        assertEquals("new", messages.get(38).content());
    }

    @Test public void oldQueuedFailureCannotExpireOrPublishIntoAnotherAccount() throws Exception {
        send("private", AuthFixture.json(401, Json.body()));
        Runnable late = next();
        chat.edit("draft");
        Api another = new Api(f.origin());
        try {
            chat.bind(2, another);
            late.run();
            assertNull(expired);
            assertEquals("", chat.draft());
            assertTrue(chat.state().turns().isEmpty());
            assertEquals(2, chat.state().generation());
        } finally { another.close(false); }
    }

    @Test public void current401ExpiresTheCapturedSession() throws Exception {
        send("private", AuthFixture.json(401, Json.body()));
        finish();
        assertSame(api, expired);
        assertTrue(chat.state().turns().isEmpty());
    }

    @Test public void logoutCancelsActiveStreamAndDropsAlreadyQueuedContent() throws Exception {
        send("private", stream(PART + DONE_EVENT).throttleBody(PART.length(), 450, TimeUnit.MILLISECONDS));
        Runnable late = next();
        chat.edit("draft");
        chat.bind(2, null);
        late.run();
        assertNull(main.poll(550, TimeUnit.MILLISECONDS));
        assertEquals("", chat.draft());
        assertTrue(chat.state().turns().isEmpty());
    }

    @Test public void explicitStopPreservesPartialAndDoesNotReportCancelException() throws Exception {
        send("private", stream(PART + DONE_EVENT).throttleBody(PART.length(), 450, TimeUnit.MILLISECONDS));
        next().run();
        chat.stop();
        finish();
        assertEquals(CANCELLED, chat.state().last().answer().phase());
        assertEquals("part", chat.state().last().answer().text());
        assertNull(chat.state().last().answer().error());
    }

    @Test public void invalidDeltaFailsWithoutLosingPriorText() throws Exception {
        send("private", stream(PART + "event: delta\ndata: null\n\n" + DONE_EVENT));
        finish();
        assertEquals(FAILED, chat.state().last().answer().phase());
        assertEquals("part", chat.state().last().answer().text());
    }
}
