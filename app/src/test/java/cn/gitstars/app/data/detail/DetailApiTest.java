package cn.gitstars.app.data.detail;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import cn.gitstars.app.data.repo.Repo;
import cn.gitstars.app.network.Problem;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.mockwebserver.SocketPolicy;

import static org.junit.Assert.*;

public class DetailApiTest {
    static final String NAME = "guest/project";
    static final String DETAIL = """
            {"id":9876543210,"fullName":"guest/project","stars":0,"forks":null,"platform":"Android",
             "latestReleaseTag":"v1","latestReleaseAt":"2026-01-01T12:00:00"}
            """;
    private final MockWebServer server = new MockWebServer();
    private DetailApi api;

    static URI start(MockWebServer server) throws IOException {
        server.start(InetAddress.getByName("127.0.0.1"), 0);
        return URI.create("http://127.0.0.1:" + server.getPort() + "/");
    }

    @Before public void setup() throws IOException { api = new DetailApi(start(server), NAME); }

    @After public void close() throws IOException { server.shutdown(); }

    static MockResponse json(String body) {
        return new MockResponse().setHeader("Content-Type", "application/json; charset=utf-8").setBody(body);
    }

    @Test public void routesEncodeEachSegmentAndNeverCarryCookiesOrCredentials() throws Exception {
        String name = "用+户/p#?%:;~";
        String path = "%E7%94%A8%2B%E6%88%B7/p%23%3F%25%3A%3B~";
        DetailApi encoded = new DetailApi(URI.create("http://127.0.0.1:" + server.getPort() + "/"), name);
        server.enqueue(json(DETAIL.replace(NAME, name)).addHeader("Set-Cookie", "test=" + UUID.randomUUID() + "; Path=/"));
        server.enqueue(json("{\"fullName\":\"" + name + "\",\"sourceUrl\":\"javascript:void(0)\"}"));
        server.enqueue(json("[" + DETAIL + "," + DETAIL + "]"));
        Repo repo = encoded.detail().repo();
        assertEquals(9876543210L, repo.id());
        assertNull(repo.forks());
        assertEquals(Integer.valueOf(0), repo.stars());
        assertEquals("Android", repo.displayPlatforms().get(0));
        assertEquals("2026-01-01T12:00:00", repo.latestReleaseAt());
        assertEquals("https://github.com/" + path + "#readme", encoded.readme().sourceUrl());
        assertEquals(1, encoded.similar().size());
        for (String expected : new String[]{"/api/repos/" + path, "/api/repos/" + path + "/readme",
                "/api/repos/similar/" + path + "?limit=6"}) {
            RecordedRequest request = server.takeRequest(2, TimeUnit.SECONDS);
            assertNotNull(request);
            assertEquals("GET", request.getMethod());
            assertEquals(expected, request.getPath());
            for (String key : new String[]{"Cookie", "Authorization", "X-XSRF-TOKEN", "X-CSRF-TOKEN", "X-User-Id"}) {
                assertNull(request.getHeader(key));
            }
        }
    }

    @Test public void historyValidatesRangeDatesAndReturnsOnlyActualSamples() throws Exception {
        String body = """
                {"fullName":"guest/project","days":7,"points":[
                 {"date":"2026-12-06","stars":14,"forks":1,"openIssues":1},
                 {"date":"2026-12-02","stars":11,"forks":0,"openIssues":2}]}
                """;
        server.enqueue(json(body));
        var result = api.history(7);
        assertEquals(2, result.points().size());
        assertEquals(11, result.points().get(0).stars());
        assertEquals(1, result.points().get(1).forks());
        var request = server.takeRequest();
        assertEquals("/api/repos/guest/project/history?days=7", request.getPath());
        assertNull(request.getHeader("Cookie"));
        assertThrows(Problem.class, () -> api.history(10));
        for (String invalid : new String[]{body.replace(NAME, "wrong/name"), body.replace("12-06", "12-35"),
                body.replace("12-02", "11-02"), body.replace("14", "-2")}) {
            server.enqueue(json(invalid));
            assertThrows(Problem.class, () -> api.history(7));
        }
        server.enqueue(json(body));
        assertThrows(Problem.class, () -> api.history(30));
        server.enqueue(json(body.replace("12-06", "12-02")));
        assertEquals(1, api.history(7).points().size());
        server.enqueue(new MockResponse().setResponseCode(404));
        assertEquals(404, assertThrows(Problem.class, () -> api.history(90)).status);
        assertEquals(8, server.getRequestCount());
    }

    @Test public void similarChecksRawNamesBeforeWhitespaceCanBeTrimmedAndBoundsCardCount() throws Problem {
        server.enqueue(json("[" + DETAIL.replace(NAME, " " + NAME) + "]"));
        assertThrows(Problem.class, api::similar);
        server.enqueue(json("[" + java.util.stream.IntStream.range(0, 10)
                .mapToObj(i -> DETAIL.replace(NAME, NAME + i))
                .collect(java.util.stream.Collectors.joining(",")) + "]"));
        assertEquals(6, api.similar().size());
    }

    @Test public void rejectsNonGatewayOriginsAndMissingConfiguration() {
        for (String root : new String[]{"http://example.org/", "http://127.0.0.1:9876/api/internal/",
                "https://example.org/api/internal/", "http://user@127.0.0.1:9876/",
                "http://127.0.0.1:9876/?x", "http://127.0.0.1:9876/#bad", "http://127.0.0.1:0/"}) {
            assertThrows(IllegalArgumentException.class, () -> new DetailApi(URI.create(root), NAME));
        }
        assertThrows(Problem.class, () -> new DetailApi(null, NAME).detail());
        assertEquals(0, server.getRequestCount());
    }

    @Test public void rejectsRedirectsIncludingInternalTargets() {
        for (String target : new String[]{"/api/internal/check", "https://example.org/"}) {
            server.enqueue(new MockResponse().setResponseCode(302).setHeader("Location", target));
            assertTrue(assertThrows(Problem.class, api::detail).display().contains("重定向"));
        }
        assertEquals(2, server.getRequestCount());
    }

    @Test public void serverErrorsRetryOnlyOnceEvenWithImmediateRetryAfter() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(500));
        server.enqueue(json(DETAIL));
        assertEquals(NAME, api.detail().repo().fullName());
        for (int i = 0; i < 4; i++) {
            server.enqueue(new MockResponse().setResponseCode(503).setHeader("Retry-After", 0));
        }
        assertEquals(503, assertThrows(Problem.class, api::readme).status);
        assertEquals(4, server.getRequestCount());
    }

    @Test public void networkFailureAndSubsequentServerFailureShareOneRetryBudget() {
        server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST));
        server.enqueue(new MockResponse().setResponseCode(502));
        server.enqueue(json("[]"));
        assertEquals(502, assertThrows(Problem.class, api::similar).status);
        assertEquals(2, server.getRequestCount());
    }

    @Test public void noRetryForClientErrorsOrMalformedAndMismatchedData() {
        server.enqueue(new MockResponse().setResponseCode(404).setBody("private error"));
        Problem missing = assertThrows(Problem.class, api::detail);
        assertEquals(404, missing.status);
        assertFalse(missing.display().contains("private error"));
        server.enqueue(new MockResponse().setResponseCode(429).setHeader("Retry-After", 30));
        assertEquals(30, assertThrows(Problem.class, api::similar).waitSeconds);
        server.enqueue(json(DETAIL.replace(NAME, "someone/else")));
        assertThrows(Problem.class, api::detail);
        server.enqueue(json("{\"fullName\":\"someone/else\",\"summary\":\"wrong\"}"));
        assertThrows(Problem.class, api::readme);
        server.enqueue(json("{\"fullName\":\"guest/project\",\"summary\":{}}"));
        assertThrows(Problem.class, api::readme);
        server.enqueue(json("{}"));
        assertThrows(Problem.class, api::similar);
        assertEquals(6, server.getRequestCount());
    }

    @Test public void keepsValidatedReadmeFileEvenWithoutASummary() throws Problem {
        server.enqueue(json("""
                {"fullName":"guest/project","sourceUrl":"https://github.com/guest/project/blob/main/README.md"}
                """));
        assertEquals("https://github.com/guest/project/blob/main/README.md", api.readme().sourceUrl());
    }

    @Test public void missingNullAndBlankSummariesAreEmptyAndMarkupStaysLiteral() throws Problem {
        for (String field : new String[]{"", ",\"summary\":null", ",\"summary\":\"　  \""}) {
            server.enqueue(json("{\"fullName\":\"guest/project\"" + field + "}"));
            assertEquals("", api.readme().summary());
        }
        server.enqueue(json("""
                {"fullName":"guest/project","summary":"<script>code()</script> ![](https://example.org/img)"}
                """));
        assertEquals("<script>code()</script> ![](https://example.org/img)", api.readme().summary());
        assertEquals(4, server.getRequestCount());
    }
}
