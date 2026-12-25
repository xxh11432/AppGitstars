package cn.gitstars.app.data.repo;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import cn.gitstars.app.network.Problem;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.mockwebserver.SocketPolicy;

import static org.junit.Assert.*;

public class RankApiTest {
    private final MockWebServer server = new MockWebServer();
    private RankApi api;

    static RankApi start(MockWebServer server) throws IOException {
        server.start(InetAddress.getByName("127.0.0.1"), 0);
        return new RankApi(URI.create("http://127.0.0.1:" + server.getPort() + "/"));
    }

    @Before public void setup() throws IOException { api = start(server); }

    @After public void close() throws IOException { server.shutdown(); }

    static MockResponse json(String data) {
        return new MockResponse().setHeader("Content-Type", "application/json; charset=utf-8").setBody(data);
    }

    @Test public void exactFivePublicRequestsEvenAfterServerSetsCookie() throws Exception {
        String[] types = {"total", "weekly", "monthly", "active", "new"};
        assertEquals(types.length, Rank.values().length);
        for (int i = 0; i < types.length; i++) {
            server.enqueue(json("[{\"id\":1,\"fullName\":\"guest/project\",\"stars\":12}]")
                    .addHeader("Set-Cookie", "GS_SESSION=" + UUID.randomUUID() + "; Path=/"));
            Repo item = api.fetch(Rank.values()[i]).get(0);
            assertEquals("guest/project", item.fullName());
            assertEquals(Integer.valueOf(12), item.stars());
            RecordedRequest request = server.takeRequest(2, TimeUnit.SECONDS);
            assertNotNull(request);
            assertEquals("GET", request.getMethod());
            assertEquals("/api/repos/rank?type=" + types[i] + "&limit=20", request.getPath());
            for (String key : new String[]{"Cookie", "Authorization", "X-XSRF-TOKEN", "X-CSRF-TOKEN", "X-User-Id"}) {
                assertNull(request.getHeader(key));
            }
        }
    }

    @Test public void redirectCannotReachInternalEndpointOrAnotherHost() throws Exception {
        for (String target : new String[]{"/api/internal/check", "https://example.org/"}) {
            server.enqueue(new MockResponse().setResponseCode(302).setHeader("Location", target));
            Problem error = assertThrows(Problem.class, () -> api.fetch(Rank.NEW));
            assertTrue(error.display().contains("重定向"));
        }
        assertEquals(2, server.getRequestCount());
    }

    @Test public void rejectsRemoteCleartextAndNonRootOriginsAndMissingConfiguration() {
        for (String invalid : new String[]{"http://example.org/", "http://localhost:1234/api/internal/",
                "http://user@localhost:1234/", "https://example.org/api/internal/"}) {
            assertThrows(IllegalArgumentException.class, () -> new RankApi(URI.create(invalid)));
        }
        assertThrows(Problem.class, () -> new RankApi(null).fetch(Rank.TOTAL));
        assertEquals(0, server.getRequestCount());
    }

    @Test public void retryAfterZeroDoesNotMultiplyAutomaticAttempts() {
        for (int i = 0; i < 4; i++) {
            server.enqueue(new MockResponse().setResponseCode(503).setHeader("Retry-After", 0));
        }
        Problem error = assertThrows(Problem.class, () -> api.fetch(Rank.WEEKLY));
        assertEquals(503, error.status);
        assertEquals(2, server.getRequestCount());
    }

    @Test public void networkFailureCanRecoverOnOneRetry() throws Exception {
        server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST));
        server.enqueue(json("[]"));
        assertTrue(api.fetch(Rank.ACTIVE).isEmpty());
        assertEquals(2, server.getRequestCount());
    }

    @Test public void noRetryOnRateLimitUnauthorizedOrMalformedResponse() {
        server.enqueue(new MockResponse().setResponseCode(429).setHeader("Retry-After", 12));
        server.enqueue(new MockResponse().setResponseCode(401));
        server.enqueue(json("{}"));
        Problem rate = assertThrows(Problem.class, () -> api.fetch(Rank.WEEKLY));
        assertEquals(12, rate.waitSeconds);
        Problem denied = assertThrows(Problem.class, () -> api.fetch(Rank.NEW));
        assertFalse(denied.display().contains("登录"));
        assertThrows(Problem.class, () -> api.fetch(Rank.MONTHLY));
        assertEquals(3, server.getRequestCount());
    }
}
