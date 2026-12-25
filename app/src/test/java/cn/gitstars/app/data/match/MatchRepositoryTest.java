package cn.gitstars.app.data.match;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import cn.gitstars.app.AuthFixture;
import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Json;
import okhttp3.Cookie;
import okhttp3.HttpUrl;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.RecordedRequest;

import static cn.gitstars.app.data.match.MatchState.Phase.*;
import static org.junit.Assert.*;

public class MatchRepositoryTest {
    private static final String PARSED = "event: parsed\ndata: {\"requirement\":{\"goal\":\"sample\"},\"ideaId\":7}\n\n";
    private static final String CARD = "event: candidate\ndata: {\"repo\":{\"fullName\":\"sample/card\",\"id\":8},\"fit\":0.4}\n\n";
    private static final String DONE_EVENT = "event: done\ndata: {\"total\":1,\"cached\":true}\n\n";
    private static final String EMPTY = "event: done\ndata: {\"total\":0}\n\n";
    private final BlockingQueue<Runnable> main = new LinkedBlockingQueue<>();
    private AuthFixture fixture;
    private Api api, expired;
    private MatchRepository match;
    private int refreshes;

    @Before public void setup() throws IOException {
        fixture = new AuthFixture();
        api = new Api(fixture.origin());
        HttpUrl origin = HttpUrl.get(fixture.origin().toString());
        api.cookies().saveFromResponse(origin, Collections.singletonList(
                Cookie.parse(origin, AuthFixture.sessionCookie(fixture.session))));
        match = new MatchRepository(main::add, state -> {}, (snapshot, error) -> {
            assertEquals(401, error.status);
            expired = snapshot;
            match.bind(2, null);
        }, () -> refreshes++);
        match.bind(1, api);
    }

    @After public void close() throws IOException {
        match.close();
        api.close(false);
        fixture.close();
    }

    private static MockResponse stream(String events) {
        return new MockResponse().setHeader("Content-Type", "text/event-stream").setBody(events);
    }

    private void send(MockResponse response) {
        fixture.server.enqueue(response);
        match.edit("sample");
        match.send();
    }

    private RecordedRequest take(String path) throws InterruptedException {
        RecordedRequest request = fixture.server.takeRequest(5, TimeUnit.SECONDS);
        assertNotNull(request);
        assertEquals(path, request.getPath());
        assertTrue(("GS_SESSION=" + fixture.session).equals(request.getHeader("Cookie")));
        return request;
    }

    private JsonObject body() throws InterruptedException {
        RecordedRequest request = take("/ai/match");
        assertEquals("POST", request.getMethod());
        assertEquals("text/event-stream", request.getHeader("Accept"));
        assertEquals("no-store", request.getHeader("Cache-Control"));
        return JsonParser.parseString(request.getBody().readUtf8()).getAsJsonObject();
    }

    private Runnable next() throws InterruptedException {
        Runnable task = main.poll(5, TimeUnit.SECONDS);
        assertNotNull(task);
        return task;
    }

    private void finish() throws InterruptedException {
        while (match.state().busy()) next().run();
    }

    @Test public void rejectsGuestsBlankAndOverLimitCountsCodePoints() {
        assertTrue(MatchRequest.valid("🌻".repeat(4000)));
        assertFalse(MatchRequest.valid("🌻".repeat(4001)));
        for (String value : List.of("", " \n", "\u3000\u00a0", "字".repeat(4001))) {
            match.edit(value);
            match.send();
        }
        for (int n : new int[]{0, 11}) {
            assertThrows(IllegalArgumentException.class, () -> new MatchRequest("q", null, n));
        }
        assertEquals(1, new MatchRequest("q", null, 1).limit());
        assertEquals(10, new MatchRequest("q", 1L, 10).limit());
        match.bind(2, null);
        match.edit("guest");
        match.send();
        assertTrue(match.draft().isEmpty());
        assertEquals(0, fixture.server.getRequestCount());
        assertEquals(0, refreshes);
    }

    @Test public void ideaLookupIsReadOnlyUntilTapThenEditStartsANewRequest() throws Exception {
        String original = "  sample  ";
        fixture.server.enqueue(AuthFixture.json(200, Json.body("id", "12", "rawText", original)));
        match.useIdea(1, MatchRequest.load(api, 12));
        assertEquals("GET", take("/api/ideas/12").getMethod());
        assertEquals(original, match.draft());
        assertTrue(match.reusing());
        assertEquals(1, fixture.server.getRequestCount());
        fixture.server.enqueue(stream(PARSED + EMPTY));
        match.send();
        match.send();
        match.bind(1, api);
        JsonObject request = body();
        assertEquals(2, request.size());
        assertEquals(12, request.get("ideaId").getAsLong());
        assertEquals(5, request.get("limit").getAsInt());
        finish();
        assertEquals(DONE, match.state().phase());
        assertEquals(0, match.state().total());
        assertEquals("sample", match.state().requirement().goal());
        assertEquals(original, match.draft());
        assertEquals(1, refreshes);
        match.edit("edited");
        assertFalse(match.reusing());
        fixture.server.enqueue(stream(PARSED + CARD + DONE_EVENT));
        match.send();
        JsonObject edited = body();
        assertEquals(2, edited.size());
        assertEquals("edited", Json.str(edited, "rawText"));
        assertEquals(5, edited.get("limit").getAsInt());
        finish();
        assertTrue(match.state().cached());
        assertEquals(2, refreshes);
        assertEquals(3, fixture.server.getRequestCount());
    }

    @Test public void httpQuotaShowsServerNumbersAndResetWithoutBlockingCachedRequest() throws Exception {
        JsonObject data = Json.body("code", "quota_exceeded", "resetAt", "2026-12-26T00:00:00+08:00");
        data.addProperty("used", 15);
        data.addProperty("limit", 15);
        send(AuthFixture.json(429, data));
        finish();
        assertEquals(FAILED, match.state().phase());
        var error = match.state().error();
        assertEquals(429, error.status);
        assertEquals("quota_exceeded", error.code);
        assertTrue(error.display().contains("15/15"));
        assertTrue(error.display().contains("2026-12-26 00:00:00+08:00"));
        assertEquals(1, fixture.server.getRequestCount());
        assertEquals(1, refreshes);
        send(stream(PARSED + CARD + DONE_EVENT));
        finish();
        assertEquals(DONE, match.state().phase());
        assertTrue(match.state().cached());
        assertEquals(2, refreshes);
    }

    @Test public void gatewayRateLimitIsDistinctFromQuotaAndNoRedirectIsFollowed() throws Exception {
        send(AuthFixture.json(429, Json.body()).setHeader("Retry-After", "17"));
        finish();
        assertEquals(17, match.state().error().waitSeconds);
        assertFalse(match.state().error().display().contains("额度"));
        send(new MockResponse().setResponseCode(307).setHeader("Location", "/unexpected"));
        finish();
        assertEquals(307, match.state().error().status);
        assertEquals(2, fixture.server.getRequestCount());
    }

    @Test public void eofPreservesCandidatesAndNeverRetries() throws Exception {
        send(stream(PARSED + CARD));
        finish();
        assertEquals(INTERRUPTED, match.state().phase());
        assertEquals("eof", match.state().error().code);
        assertEquals("sample/card", match.state().candidates().get(0).fullName());
        assertEquals("sample", match.draft());
        assertEquals(1, refreshes);
        assertEquals(1, fixture.server.getRequestCount());
    }

    @Test public void errorAndMalformedEventsPreserveContentAndRefreshExactlyOnce() throws Exception {
        send(stream(CARD + "event: error\ndata: {\"code\":\"timeout\",\"message\":\"private\"}\n\n" + DONE_EVENT));
        finish();
        assertEquals(FAILED, match.state().phase());
        assertFalse(match.state().error().display().contains("private"));
        assertEquals(1, match.state().candidates().size());
        assertEquals(1, refreshes);
        send(stream(CARD + "event: parsed\ndata: null\n\n" + DONE_EVENT));
        finish();
        assertEquals(FAILED, match.state().phase());
        assertEquals(1, match.state().candidates().size());
        assertEquals(2, refreshes);
    }

    @Test public void stopKeepsPartialWithoutCancellationErrorOrSecondTerminal() throws Exception {
        send(stream(CARD + DONE_EVENT).throttleBody(CARD.length(), 1, TimeUnit.SECONDS));
        next().run();
        match.stop();
        match.stop();
        finish();
        assertEquals(CANCELLED, match.state().phase());
        assertNull(match.state().error());
        assertEquals(1, match.state().candidates().size());
        assertEquals(1, refreshes);
        assertTrue(main.isEmpty());
    }

    @Test public void current401ExpiresCapturedSessionAndWipesState() throws Exception {
        send(AuthFixture.json(401, Json.body()));
        finish();
        assertSame(api, expired);
        assertEquals(IDLE, match.state().phase());
        assertTrue(match.draft().isEmpty());
        assertEquals(0, refreshes);
    }

    @Test public void queued401CannotExpireTheNextAccount() throws Exception {
        send(AuthFixture.json(401, Json.body()));
        Runnable late = next();
        Api another = new Api(fixture.origin());
        try {
            match.bind(2, another);
            match.edit("next account");
            late.run();
            assertNull(expired);
            assertEquals("next account", match.draft());
            assertEquals(0, refreshes);
        } finally { another.close(false); }
    }

    @Test public void leavingBeforeQueuedCompletionWipesContentAndRefreshesOnlyOnce() throws Exception {
        send(stream(PARSED + CARD + DONE_EVENT));
        next().run();
        next().run();
        Runnable late = next();
        assertEquals(1, match.state().candidates().size());
        match.close();
        late.run();
        match.close();
        assertTrue(match.draft().isEmpty());
        assertTrue(match.state().candidates().isEmpty());
        assertEquals(1, refreshes);
    }

    @Test public void logoutCancelsInFlightAndDropsQueuedCandidateAndLateIdea() throws Exception {
        var idea = new MatchRequest("sample", 5L, 5);
        match.useIdea(1, idea);
        send(stream(PARSED + CARD + DONE_EVENT).throttleBody(PARSED.length() + CARD.length(), 500, TimeUnit.MILLISECONDS));
        next().run();
        assertNotNull(match.state().requirement());
        Runnable late = next();
        match.bind(2, null);
        late.run();
        match.useIdea(1, idea);
        assertNull(main.poll(600, TimeUnit.MILLISECONDS));
        assertEquals(2, match.state().generation());
        assertNull(match.state().requirement());
        assertNull(match.state().ideaId());
        assertTrue(match.state().candidates().isEmpty());
        assertTrue(match.draft().isEmpty());
        assertFalse(match.reusing());
        assertEquals(0, refreshes);
    }
}
