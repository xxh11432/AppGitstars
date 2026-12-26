package cn.gitstars.app.data.explore;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import cn.gitstars.app.data.explore.ExploreQuery.Filter;
import cn.gitstars.app.data.explore.ExploreQuery.Sort;
import cn.gitstars.app.network.Problem;
import okhttp3.HttpUrl;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.mockwebserver.SocketPolicy;

import static cn.gitstars.app.data.explore.ExploreQuery.DEFAULT;
import static org.junit.Assert.*;

public class ExploreApiTest {
    private static final String META = """
            {"categories":[{"name":"开发工具","slug":"tools","count":10}],
             "languages":[{"name":"C++","slug":"c","count":9}],
             "topics":[{"name":"Machine Learning","slug":"machine-learning","count":8}],
             "platforms":[{"name":"浏览器扩展","slug":"extension","count":7}]}
            """;
    private static final String PAGE = """
            {"items":[{"id":1,"fullName":"sample/fixture","createdAt":"2026-01-02T03:04:05"}],
             "total":1,"page":1,"size":20}
            """;

    private final MockWebServer server = new MockWebServer();
    private URI base;

    @Before public void setup() throws IOException {
        server.start(InetAddress.getByName("127.0.0.1"), 0);
        base = URI.create("http://127.0.0.1:" + server.getPort() + "/");
    }

    @After public void close() throws IOException { server.shutdown(); }

    private static MockResponse json(String body) {
        return new MockResponse().setHeader("Content-Type", "application/json").setBody(body);
    }

    private HttpUrl request() throws InterruptedException {
        RecordedRequest request = server.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(request);
        assertEquals("GET", request.getMethod());
        assertEquals("no-store", request.getHeader("Cache-Control"));
        for (String name : new String[]{"Cookie", "Authorization", "X-CSRF-TOKEN", "X-XSRF-TOKEN", "X-User-Id"}) {
            assertNull(request.getHeader(name));
        }
        return request.getRequestUrl();
    }

    @Test public void metaToRequestUsesNamesAndSlugsAndNeverReturnsCookies() throws Exception {
        server.enqueue(json(META).setHeader("Set-Cookie", "GS_SESSION=" + UUID.randomUUID() + "; Path=/"));
        server.enqueue(json(PAGE));
        Meta meta = new ExploreApi(base).meta();
        assertEquals("/api/meta", request().encodedPath());
        assertEquals(7, meta.options(Filter.PLATFORM).get(0).count());
        assertEquals("浏览器扩展", meta.label(Filter.PLATFORM, "extension"));
        ExploreQuery query = DEFAULT.search("   中文 + &/?  ").change(Filter.LICENSE, " MIT ");
        for (Filter key : new Filter[]{Filter.CATEGORY, Filter.LANGUAGE, Filter.TOPIC, Filter.PLATFORM}) {
            query = query.change(key, meta.options(key).get(0).value(key));
        }
        ExplorePage page = new ExploreApi(base).page(query.sorted(Sort.CREATED, true), 1);
        assertEquals("2026-01-02T03:04:05", page.items().get(0).createdAt());
        HttpUrl url = request();
        assertEquals("/api/repos", url.encodedPath());
        assertEquals(10, url.querySize());
        assertEquals("中文 + &/?", url.queryParameter("q"));
        assertEquals("开发工具", url.queryParameter("category"));
        assertEquals("C++", url.queryParameter("language"));
        assertEquals("machine-learning", url.queryParameter("topic"));
        assertEquals("extension", url.queryParameter("platform"));
        assertEquals("MIT", url.queryParameter("license"));
        assertEquals("created", url.queryParameter("sort"));
        assertEquals("asc", url.queryParameter("order"));
        assertEquals("1", url.queryParameter("page"));
        assertEquals("20", url.queryParameter("size"));
    }

    @Test public void catalogMetaUsesDisplayNamesForCategoriesAndSlugsForPools() throws Exception {
        server.enqueue(json("""
                {"categories":[{"name":"Agent Skill","slug":"agent-skill","count":400}],
                 "languages":[{"name":"C++","slug":"cpp","count":30}],"platforms":[],"topics":[],
                 "pools":[{"name":"Agent Skill","slug":"skill","count":400}],
                 "tracks":[{"name":"后端开发","slug":"backend","count":750}],
                 "difficulties":[{"name":"入门","slug":"beginner","count":75}],
                 "deployModes":[{"name":"Docker Compose","slug":"docker-compose","count":855}]}
                """));
        Meta meta = new ExploreApi(base).meta();
        assertEquals("Agent Skill", meta.options(Filter.CATEGORY).get(0).value(Filter.CATEGORY));
        assertEquals("C++", meta.options(Filter.LANGUAGE).get(0).value(Filter.LANGUAGE));
        assertEquals("skill", meta.options(Filter.POOL).get(0).value(Filter.POOL));
        assertEquals(400, meta.options(Filter.POOL).get(0).count());
        assertEquals("backend", meta.options(Filter.TRACK).get(0).value(Filter.TRACK));
        assertEquals("beginner", meta.options(Filter.DIFFICULTY).get(0).value(Filter.DIFFICULTY));
        assertEquals("docker-compose", meta.options(Filter.DEPLOY_MODE).get(0).value(Filter.DEPLOY_MODE));
        server.enqueue(json(META.replace("\"topics\":", "\"tracks\":[null],\"topics\":")));
        Meta older = new ExploreApi(base).meta();
        assertTrue(older.options(Filter.TRACK).isEmpty());
        assertTrue(older.options(Filter.POOL).isEmpty());
        assertEquals("开发工具", older.options(Filter.CATEGORY).get(0).value(Filter.CATEGORY));
    }

    @Test public void catalogFiltersUseWireKeysAndOmitClearedValues() throws Exception {
        ExploreApi api = new ExploreApi(base);
        ExploreQuery skills = DEFAULT.change(Filter.POOL, " skill ").change(Filter.TRACK, "　 ");
        server.enqueue(json(PAGE));
        api.page(skills, 1);
        HttpUrl url = request();
        assertEquals(5, url.querySize());
        assertEquals("skill", url.queryParameter("pool"));
        assertNull(url.queryParameter("poolType"));
        assertNull(url.queryParameter("track"));

        ExploreQuery learning = skills.change(Filter.POOL, "learnable").change(Filter.TRACK, "agent")
                .change(Filter.DIFFICULTY, "beginner").change(Filter.DEPLOY_MODE, "docker-compose")
                .change(Filter.HAS_DOCKER_COMPOSE, "false");
        server.enqueue(json(PAGE));
        api.page(learning, 1);
        url = request();
        assertEquals(9, url.querySize());
        assertEquals("learnable", url.queryParameter("pool"));
        assertEquals("agent", url.queryParameter("track"));
        assertEquals("beginner", url.queryParameter("difficulty"));
        assertEquals("docker-compose", url.queryParameter("deployMode"));
        assertEquals("false", url.queryParameter("hasDockerCompose"));
        assertEquals("stars", url.queryParameter("sort"));
        assertEquals("desc", url.queryParameter("order"));
        assertEquals("1", url.queryParameter("page"));
        assertEquals("20", url.queryParameter("size"));
        assertEquals(DEFAULT, learning.change(Filter.POOL, null).change(Filter.TRACK, "")
                .change(Filter.DIFFICULTY, " ").change(Filter.DEPLOY_MODE, "　")
                .change(Filter.HAS_DOCKER_COMPOSE, ""));
    }

    @Test public void exactSortKeysOmitBlankFiltersAndSupportLaterPages() throws Exception {
        String[] keys = {"stars", "forks", "pushedAt", "created", "active"};
        assertEquals(keys.length, Sort.values().length);
        for (Sort sort : Sort.values()) {
            server.enqueue(json(PAGE.replace("\"page\":1", "\"page\":2").replace("\"total\":1", "\"total\":21")));
            ExploreQuery query = DEFAULT.search("  ").change(Filter.LICENSE, " ").sorted(sort, false);
            new ExploreApi(base).page(query, 2);
            HttpUrl url = request();
            assertEquals(4, url.querySize());
            assertEquals(keys[sort.ordinal()], url.queryParameter("sort"));
            assertEquals("desc", url.queryParameter("order"));
            assertEquals("2", url.queryParameter("page"));
        }
    }

    @Test public void missingConfigInvalidRootsAndRemoteHttpAreRejected() {
        assertThrows(Problem.class, () -> new ExploreApi(null).page(DEFAULT, 1));
        for (String url : new String[]{"http://example.org/", "https://example.org/api/internal/",
                "http://127.0.0.1:2000/api/", "http://user@127.0.0.1:2000/", "http://127.0.0.1:65536/"}) {
            assertThrows(IllegalArgumentException.class, () -> new ExploreApi(URI.create(url)));
        }
        assertEquals(0, server.getRequestCount());
    }

    @Test public void blocksRedirectsBothInternalAndCrossOrigin() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(302).setHeader("Location", "/api/internal/check"));
        server.enqueue(new MockResponse().setResponseCode(307).setHeader("Location", "https://example.org/"));
        assertThrows(Problem.class, () -> new ExploreApi(base).meta());
        assertThrows(Problem.class, () -> new ExploreApi(base).page(DEFAULT, 1));
        assertEquals("/api/meta", request().encodedPath());
        assertEquals("/api/repos", request().encodedPath());
        assertEquals(2, server.getRequestCount());
    }

    @Test public void retriesOnlyOnceEvenWithImmediateRetryAfter() {
        for (int i = 0; i < 4; i++) server.enqueue(new MockResponse().setResponseCode(503).setHeader("Retry-After", 0));
        Problem failure = assertThrows(Problem.class, () -> new ExploreApi(base).page(DEFAULT, 1));
        assertEquals(503, failure.status);
        assertEquals(2, server.getRequestCount());
    }

    @Test public void networkDisconnectRetriesTheSamePublicGetOnce() throws Exception {
        server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST));
        server.enqueue(json(META));
        assertNotNull(new ExploreApi(base).meta());
        assertEquals(2, server.getRequestCount());
        assertEquals(request(), request());
    }

    @Test public void cancelStopsTheInFlightCallWithoutRetry() throws Exception {
        server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE));
        ExploreApi api = new ExploreApi(base);
        FutureTask<ExplorePage> task = new FutureTask<>(() -> api.page(DEFAULT, 1));
        new Thread(task).start();
        try {
            request();
        } finally {
            api.cancel();
        }
        ExecutionException error = assertThrows(ExecutionException.class, () -> task.get(2, TimeUnit.SECONDS));
        assertTrue(error.getCause() instanceof Problem);
        assertEquals(1, server.getRequestCount());
    }

    @Test public void rejectsMalformedPagesBadMetadataAndClientErrorsWithoutRetry() {
        server.enqueue(json("{}"));
        assertThrows(Problem.class, () -> new ExploreApi(base).meta());
        for (MockResponse response : new MockResponse[]{json("{}"), json(PAGE.replace("fixture", "..")),
                json(PAGE.replace("20}", "40}")), json(PAGE.replace("\"page\":1", "\"page\":2")),
                new MockResponse().setResponseCode(401), new MockResponse().setResponseCode(429)}) {
            server.enqueue(response);
            assertThrows(Problem.class, () -> new ExploreApi(base).page(DEFAULT, 1));
        }
        assertEquals(7, server.getRequestCount());
    }
}
