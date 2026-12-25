package cn.gitstars.app.data.compare;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.Collections;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import cn.gitstars.app.AuthFixture;
import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Problem;
import okhttp3.Cookie;
import okhttp3.HttpUrl;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.RecordedRequest;

import static cn.gitstars.app.data.compare.CompareState.Phase.*;
import static cn.gitstars.app.data.compare.CompareStreamReducerTest.*;
import static org.junit.Assert.*;

public class CompareRepositoryTest {
    private static final String PARTIAL = event("plan", PLAN) + event("cell", CELL);
    private static final String DONE_EVENT = event("done", "{\"comparisonId\":null,\"cached\":true}");
    private final BlockingQueue<Runnable> main = new LinkedBlockingQueue<>();
    private final CompareBasket basket = new CompareBasket(names -> {});
    private CompareRepository compare;
    private AuthFixture fixture;
    private Api api;
    private Api expired;
    private int refreshes;

    @Before public void setup() throws IOException {
        fixture = new AuthFixture();
        api = new Api(fixture.origin());
        var origin = HttpUrl.get(fixture.origin().toString());
        api.cookies().saveFromResponse(origin, Collections.singletonList(
                Cookie.parse(origin, AuthFixture.sessionCookie(fixture.session))));
        basket.add(1, REPOS.get(0));
        basket.add(2, REPOS.get(1));
        compare = new CompareRepository(basket, main::add, state -> {}, (snapshot, error) -> {
            assertEquals(401, error.status);
            expired = snapshot;
            compare.bind(2, null);
        }, () -> refreshes++);
        compare.bind(1, api);
        compare.edit("sample");
    }

    @After public void close() throws IOException {
        compare.close();
        api.close(false);
        fixture.close();
    }

    private static String event(String name, String json) {
        return "event: " + name + "\ndata: " + json.replace("\n", "") + "\n\n";
    }

    private static MockResponse stream(String events) {
        return new MockResponse().setHeader("Content-Type", "text/event-stream").setBody(events);
    }

    private Runnable next() throws InterruptedException {
        var task = main.poll(5, TimeUnit.SECONDS);
        assertNotNull(task);
        return task;
    }

    private void finish() throws InterruptedException {
        while (compare.state().busy()) next().run();
    }

    private JsonObject body() throws InterruptedException {
        RecordedRequest request = fixture.server.takeRequest(5, TimeUnit.SECONDS);
        assertNotNull(request);
        assertEquals("POST", request.getMethod());
        assertEquals("/ai/compare", request.getPath());
        assertEquals("text/event-stream", request.getHeader("Accept"));
        assertTrue(("GS_SESSION=" + fixture.session).equals(request.getHeader("Cookie")));
        var body = JsonParser.parseString(request.getBody().readUtf8()).getAsJsonObject();
        assertFalse(body.get("force").getAsBoolean());
        assertEquals(3, body.size());
        return body;
    }

    @Test public void onlyValidAuthenticatedInputsInitiateRequests() {
        compare.edit("🌻".repeat(4001));
        compare.send();
        compare.edit(" ");
        compare.send();
        compare.edit("sample");
        basket.remove("One/a");
        compare.send();
        basket.clear();
        compare.send();
        compare.bind(2, null);
        basket.add(1, "One/a");
        basket.add(2, "two/B");
        compare.edit("guest");
        assertTrue(compare.ready());
        compare.send();
        compare.bind(3, api);
        assertEquals("", compare.draft());
        assertTrue(basket.ready());
        assertEquals(0, fixture.server.getRequestCount());
        assertEquals(0, refreshes);
    }

    @Test public void requestUsesOriginalSelectionAnd4000CodePointsWithoutDoubleSend() throws Exception {
        fixture.server.enqueue(stream(PARTIAL + DONE_EVENT));
        String boundary = "🌻".repeat(4000);
        compare.edit(boundary);
        compare.send();
        compare.send();
        basket.clear();
        compare.edit("ignored");
        JsonObject posted = body();
        assertEquals("[\"One/a\",\"two/B\"]", posted.get("repoKeys").toString());
        assertTrue(boundary.equals(posted.get("rawText").getAsString()));
        finish();
        assertTrue(boundary.equals(compare.draft()));
        assertEquals(DONE, compare.state().phase());
        assertTrue(compare.state().cached());
        assertFalse(compare.state().saved());
        assertEquals(1, fixture.server.getRequestCount());
        assertEquals(1, refreshes);
    }

    @Test public void ideaIsAccountBoundAndEditingSwitchesToText() throws Exception {
        compare.useIdea(1, "", -1L);
        compare.useIdea(0, "", 5L);
        assertFalse(compare.reusing());
        compare.useIdea(1, "original", 7L);
        fixture.server.enqueue(stream(PARTIAL + DONE_EVENT));
        compare.send();
        var posted = body();
        assertFalse(posted.has("rawText"));
        assertEquals(7, posted.get("ideaId").getAsLong());
        finish();
        compare.edit("changed");
        fixture.server.enqueue(stream(PARTIAL + DONE_EVENT));
        compare.send();
        posted = body();
        assertFalse(posted.has("ideaId"));
        assertEquals("changed", posted.get("rawText").getAsString());
        finish();
        assertEquals(2, refreshes);
    }

    @Test public void quotaAndRateLimitsAreDistinctAndCacheReplayRequiresManualRetry() throws Exception {
        fixture.server.enqueue(AuthFixture.json(429, Json.body("code", "quota_exceeded",
                "used", "3", "limit", "3", "resetAt", "2026-12-25T00:00:00+08:00")));
        compare.send();
        body();
        finish();
        assertEquals(FAILED, compare.state().phase());
        assertEquals("quota_exceeded", compare.state().error().code);
        assertTrue(compare.state().error().display().contains("3/3"));
        assertTrue(compare.state().error().display().contains("2026-12-25 00:00:00+08:00"));
        assertEquals(1, refreshes);
        fixture.server.enqueue(stream(PARTIAL + DONE_EVENT));
        compare.send();
        body();
        finish();
        assertEquals(DONE, compare.state().phase());
        assertTrue(compare.state().cached());
        fixture.server.enqueue(new MockResponse().setResponseCode(429).setHeader("Retry-After", "9"));
        compare.send();
        body();
        finish();
        assertEquals(9, compare.state().error().waitSeconds);
        assertTrue(compare.state().error().display().contains("频繁"));
        assertEquals(3, refreshes);
    }

    @Test public void eofKeepsCellsAndVerdictAndManualRetryStartsEmpty() throws Exception {
        fixture.server.enqueue(stream(PARTIAL + event("verdict", "{\"caveats\":[\"sample\"]}")));
        compare.send();
        body();
        finish();
        assertEquals(INTERRUPTED, compare.state().phase());
        assertEquals(1, compare.state().cells().size());
        assertNotNull(compare.state().verdict());
        assertEquals(1, fixture.server.getRequestCount());
        assertEquals(1, refreshes);
        fixture.server.enqueue(stream(PARTIAL + DONE_EVENT));
        compare.send();
        assertTrue(compare.state().cells().isEmpty());
        assertNull(compare.state().verdict());
        body();
        finish();
        assertEquals(DONE, compare.state().phase());
        assertEquals(2, refreshes);
    }

    @Test public void errorIsTerminalAndPreservesCells() throws Exception {
        fixture.server.enqueue(stream(PARTIAL + event("error", "{\"code\":\"timeout\"}") + DONE_EVENT));
        compare.send();
        finish();
        assertEquals(FAILED, compare.state().phase());
        assertEquals("timeout", compare.state().error().code);
        assertEquals(1, compare.state().cells().size());
        assertEquals(1, refreshes);
    }

    @Test public void userStopKeepsCellsWithoutFailureOrSecondTerminal() throws Exception {
        fixture.server.enqueue(stream(PARTIAL + DONE_EVENT).throttleBody(
                PARTIAL.getBytes(java.nio.charset.StandardCharsets.UTF_8).length, 2, TimeUnit.SECONDS));
        compare.send();
        body();
        next().run();
        next().run();
        compare.stop();
        compare.stop();
        finish();
        assertEquals(CANCELLED, compare.state().phase());
        assertNull(compare.state().error());
        assertEquals(1, compare.state().cells().size());
        assertEquals(1, refreshes);
    }

    @Test public void unauthorizedClearsSessionAndDraftInsteadOfRefreshingExpiredQuota() throws Exception {
        fixture.server.enqueue(new MockResponse().setResponseCode(401));
        compare.send();
        finish();
        assertSame(api, expired);
        assertEquals(IDLE, compare.state().phase());
        assertEquals("", compare.draft());
        assertEquals(0, refreshes);
    }

    @Test public void old401CannotExpireNewSnapshotEvenAtSameGeneration() throws Exception {
        fixture.server.enqueue(new MockResponse().setResponseCode(401));
        compare.send();
        Runnable late = next();
        Api other = new Api(fixture.origin());
        try {
            compare.bind(1, other);
            compare.edit("next");
            late.run();
            assertNull(expired);
            assertEquals("next", compare.draft());
            assertEquals(IDLE, compare.state().phase());
        } finally { other.close(false); }
    }

    @Test public void logoutCancelsActiveStreamAndDropsQueuedCells() throws Exception {
        fixture.server.enqueue(stream(PARTIAL + DONE_EVENT).throttleBody(
                PARTIAL.getBytes(java.nio.charset.StandardCharsets.UTF_8).length, 2, TimeUnit.SECONDS));
        compare.useIdea(1, "sample", 5L);
        compare.send();
        next().run();
        assertNotNull(compare.state().plan());
        Runnable stale = next();
        compare.bind(2, null);
        compare.bind(3, api);
        stale.run();
        assertEquals(3, compare.state().generation());
        assertFalse(compare.reusing());
        assertEquals("", compare.draft());
        assertTrue(compare.state().cells().isEmpty());
        assertNull(compare.state().plan());
        assertEquals(0, refreshes);
    }

    @Test public void noRedirectOrAutomaticServerRetry() throws Exception {
        fixture.server.enqueue(new MockResponse().setResponseCode(307).setHeader("Location", "/ai/compare"));
        fixture.server.enqueue(new MockResponse().setResponseCode(503).setHeader("Retry-After", "0"));
        for (int status : new int[]{307, 503}) {
            compare.send();
            body();
            finish();
            assertEquals(status, compare.state().error().status);
        }
        assertEquals(2, fixture.server.getRequestCount());
        assertEquals(2, refreshes);
    }

    @Test public void quotaCallbackCanReadSameSessionOnTerminal() throws Exception {
        CompareRepository subject = new CompareRepository(basket, main::add, state -> {}, (a, p) -> fail(), () -> {
            try { api.get("quota"); }
            catch (Problem error) { throw new AssertionError(error); }
        });
        try {
            subject.bind(1, api);
            subject.edit("sample");
            fixture.server.enqueue(stream(PARTIAL + DONE_EVENT));
            fixture.server.enqueue(AuthFixture.json(200, Json.body()));
            subject.send();
            body();
            while (subject.state().busy()) next().run();
            var request = fixture.server.takeRequest(5, TimeUnit.SECONDS);
            assertNotNull(request);
            assertEquals("GET", request.getMethod());
            assertEquals("/api/quota", request.getPath());
            assertTrue(("GS_SESSION=" + fixture.session).equals(request.getHeader("Cookie")));
        } finally { subject.close(); }
    }
}
