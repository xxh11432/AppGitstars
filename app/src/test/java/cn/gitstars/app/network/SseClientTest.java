package cn.gitstars.app.network;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import cn.gitstars.app.AuthFixture;
import okhttp3.Cookie;
import okhttp3.mockwebserver.MockResponse;

import static org.junit.Assert.*;

public class SseClientTest implements SseClient.Listener {
    private AuthFixture fixture;
    private Api api;
    private SseClient.Stream stream;
    private final BlockingQueue<Object> received = new LinkedBlockingQueue<>();

    @Before public void setup() throws Exception {
        fixture = new AuthFixture();
        api = new Api(fixture.origin());
        var url = api.url("ai/chat/stream");
        api.cookies().saveFromResponse(url, java.util.List.of(Cookie.parse(url,
                AuthFixture.sessionCookie(fixture.session))));
    }

    @After public void close() throws IOException {
        if (stream != null) stream.cancel();
        api.close(false);
        fixture.close();
    }

    @Override public boolean event(String name, String data, String id) {
        received.add(name + "|" + id + "|" + data);
        return name.equals("done");
    }

    @Override public void failure(Problem error) { received.add(error); }

    private void start(MockResponse response, long ms) throws Exception {
        fixture.server.enqueue(response);
        stream = new SseClient(api, ms).post("ai/chat/stream", Json.body("input", "中文"),
                Set.of("delta", "done", "message"), this);
    }

    private static MockResponse sse() {
        return new MockResponse().setHeader("Content-Type", "text/event-stream; charset=UTF-8");
    }

    private Object take() throws InterruptedException {
        Object item = received.poll(4, TimeUnit.SECONDS);
        assertNotNull(item);
        return item;
    }

    private Problem http(int status, String body) throws Exception {
        start(new MockResponse().setResponseCode(status).setHeader("Content-Type", "application/json")
                .setBody(body), 3000);
        Problem error = (Problem) take();
        assertEquals(status, error.status);
        return error;
    }

    @Test public void postIsSameOriginAndUtf8FramingSurvivesByteChunks() throws Exception {
        start(sse().setChunkedBody("\ufeff: comment\r\nid: 42\r\nevent: delta\r\ndata: 中🌸\r\ndata:  文\r\n\r\n"
                + "event: future\ndata: ignore\n\nid: invalid\0id\rdata:\r\r"
                + "id:\nevent: done\ndata: {}\n\n", 1), 3000);
        assertEquals("delta|42|中🌸\n 文", take());
        assertEquals("message|42|", take());
        assertEquals("done||{}", take());
        assertEquals(1, stream.unknownCount());
        assertNull(received.poll(100, TimeUnit.MILLISECONDS));
        var request = fixture.server.takeRequest();
        assertEquals("/ai/chat/stream", request.getPath());
        assertEquals("POST", request.getMethod());
        assertEquals("text/event-stream", request.getHeader("Accept"));
        assertEquals("application/json; charset=utf-8", request.getHeader("Content-Type"));
        assertTrue(("GS_SESSION=" + fixture.session).equals(request.getHeader("Cookie")));
        assertNull(request.getHeader("X-XSRF-TOKEN"));
        assertTrue(request.getBody().readUtf8().contains("中文"));
    }

    @Test public void rejectsJsonSuccess() throws Exception {
        start(AuthFixture.json(200, Json.body()), 3000);
        assertEquals("local", ((Problem) take()).code);
    }

    @Test public void noFollowUpEvenOnRetryAfterZeroOrRedirect() throws Exception {
        start(new MockResponse().setResponseCode(503).setHeader("Retry-After", "0"), 3000);
        assertEquals(503, ((Problem) take()).status);
        start(new MockResponse().setResponseCode(307).setHeader("Location", "/ai/other"), 3000);
        assertEquals(307, ((Problem) take()).status);
        assertEquals(2, fixture.server.getRequestCount());
    }

    @Test public void authAndSpringFailuresAreDistinct() throws Exception {
        assertEquals("unauthorized", http(401, "{\"code\":\"unauthorized\"}").code);
        Problem forbidden = http(403, "{\"code\":\"forbidden\",\"message\":\"private\"}");
        assertEquals("forbidden", forbidden.code);
        assertFalse(forbidden.display().contains("private"));
    }

    @Test public void quotaIncludesUsageAndResetAndRateLimitUsesRetryAfter() throws Exception {
        Problem quota = http(429, "{\"code\":\"quota_exceeded\",\"used\":7,\"limit\":7,"
                + "\"resetAt\":\"2026-12-26T00:00:00+08:00\"}");
        assertTrue(quota.display().contains("7/7"));
        assertTrue(quota.display().contains("2026-12-26"));
        start(new MockResponse().setResponseCode(429).setHeader("Retry-After", "17"), 3000);
        assertEquals(17, ((Problem) take()).waitSeconds);
    }

    @Test public void fastApiDetailDoesNotEchoValidationInput() throws Exception {
        assertTrue(http(422, "{\"detail\":[{\"msg\":\"bad\",\"input\":\"private\"}]}")
                .display().contains("字段"));
        assertFalse(http(400, "{\"detail\":\"private\"}").display().contains("private"));
        assertEquals("invalid", http(422, "{\"detail\":{\"code\":\"invalid\"}}").code);
    }

    @Test public void largeChunkedHtmlIsDiscarded() throws Exception {
        start(new MockResponse().setResponseCode(502).setHeader("Content-Type", "text/html")
                .setChunkedBody("<html>" + "sensitive".repeat(5000) + "</html>", 1000), 3000);
        Problem error = (Problem) take();
        assertEquals(502, error.status);
        assertFalse(error.display().contains("sensitive"));
        assertFalse(error.display().contains("<"));
    }

    @Test public void eofDoesNotDispatchUnterminatedEvent() throws Exception {
        start(sse().setBody("event: delta\ndata: kept\n\nevent: done\ndata: {}\n"), 3000);
        assertEquals("delta||kept", take());
        assertEquals("eof", ((Problem) take()).code);
    }

    @Test public void cancelSuppressesTransportFailureAndAlarm() throws Exception {
        // MockWebServer also throttles the POST body. Fit the whole request into one window.
        String first = ": first event\n\ndata: part\n\n";
        start(sse().setBody(first + "event: done\ndata: {}\n\n")
                .throttleBody(first.length(), 450, TimeUnit.MILLISECONDS), 300);
        assertEquals("message||part", take());
        stream.cancel();
        assertNull(received.poll(550, TimeUnit.MILLISECONDS));
    }

    @Test public void commentTrafficCannotKeepAStalledStreamAlive() throws Exception {
        start(sse().setBody(": beat\n\n".repeat(120)).throttleBody(24, 30, TimeUnit.MILLISECONDS), 220);
        assertEquals("idle", ((Problem) take()).code);
        assertNull(received.poll(100, TimeUnit.MILLISECONDS));
    }
}
