package cn.gitstars.app.data.favorites;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import cn.gitstars.app.AuthFixture;
import cn.gitstars.app.data.detail.DetailRepository;
import cn.gitstars.app.data.detail.RepoDetail;
import cn.gitstars.app.data.repo.RepoJson;
import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Problem;
import cn.gitstars.app.network.Work;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.mockwebserver.SocketPolicy;

import static cn.gitstars.app.AuthFixture.json;
import static org.junit.Assert.*;

public class FavoritesTest {
    private static final String NAME = "org/project";
    private static final String RESET = "2026-12-26T00:00:00+08:00";
    private AuthFixture f;
    private Api api;
    private Favorites store;
    private final List<Runnable> deliveries = new ArrayList<>();
    private Api expired;

    // Run real blocking HTTP now, independently control when the main thread receives each result.
    private final Favorites.Runner runner = new Favorites.Runner() {
        @Override public <T> Work run(Work.Source<T> source, Consumer<T> success, Consumer<Problem> failure) {
            try {
                T result = source.run();
                deliveries.add(() -> success.accept(result));
            } catch (Problem error) {
                deliveries.add(() -> failure.accept(error));
            }
            return null;
        }
    };

    @Before public void setup() throws Exception {
        f = new AuthFixture();
        api = new Api(f.origin());
        f.anonymous();
        api.csrf();
        f.take("csrf");
        store = new Favorites(runner, (snapshot, failure) -> {
            assertEquals(401, failure.status);
            expired = snapshot;
            store.bind(store.generation() + 1, null, null);
        }, () -> {});
        store.bind(1, api, me());
    }

    @After public void close() throws IOException {
        api.close(false);
        f.close();
    }

    private void deliver() { deliveries.remove(0).run(); }

    private static JsonObject quota(int used) {
        JsonObject quota = Json.body("resetAt", RESET);
        quota.add("chat", Json.body("used", Integer.toString(used), "limit", "30"));
        quota.add("compare", Json.body("used", "2", "limit", "3"));
        return quota;
    }

    private static JsonObject me() {
        JsonObject me = Json.body("id", "73", "nickname", "fixture", "avatarUrl", "https://example.org/a");
        me.add("quota", quota(4));
        return me;
    }

    private static JsonObject status(boolean saved, String note) {
        JsonObject data = Json.body("note", note);
        data.addProperty("favorited", saved);
        if (saved) data.addProperty("id", 91);
        return data;
    }

    private static JsonObject item(String note) {
        JsonObject data = Json.body("note", note, "createdAt", "2026-12-24T01:00:00",
                "updatedAt", "2026-12-25T01:00:00");
        data.addProperty("id", 91);
        data.add("repo", Json.body("id", "7", "fullName", NAME));
        return data;
    }

    private static JsonObject page(int number, int total, String note) {
        JsonArray items = new JsonArray();
        if (total > 0) items.add(item(note));
        JsonObject data = new JsonObject();
        data.add("items", items);
        data.addProperty("page", number);
        data.addProperty("size", 20);
        data.addProperty("total", total);
        return data;
    }

    private RecordedRequest take(String method, String path) throws Exception {
        var request = f.server.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(request);
        assertEquals(method, request.getMethod());
        assertEquals("/api/" + path, request.getRequestUrl().encodedPath());
        assertEquals("no-store", request.getHeader("Cache-Control"));
        assertTrue(request.getHeader("Cookie").contains("GS_SESSION=" + f.session));
        if (!method.equals("GET")) assertTrue(f.token.equals(request.getHeader("X-XSRF-TOKEN")));
        return request;
    }

    private void check(boolean saved) throws Exception {
        f.server.enqueue(json(200, status(saved, saved ? "before" : null)));
        store.check(NAME);
        deliver();
        assertEquals(NAME, take("GET", "favorites/status").getRequestUrl().queryParameter("fullName"));
        assertEquals(saved, store.entry(NAME).saved());
    }

    @Test public void meAndQuotaUseServerValuesEvenOverLimitAndKeepPriorValuesOnFailure() throws Exception {
        f.server.enqueue(json(200, me()));
        store.bind(2, api, api.get("auth/me"));
        take("GET", "auth/me");
        var profile = store.profile();
        assertEquals(73, profile.id());
        assertEquals("fixture", profile.nickname());
        assertEquals("https://example.org/a", profile.avatarUrl());
        assertEquals(4, profile.quota().chat().used());
        assertEquals(30, profile.quota().chat().limit());
        assertEquals(2, profile.quota().compare().used());
        assertEquals(3, profile.quota().compare().limit());
        assertEquals(28800, profile.quota().resetAt().getOffset().getTotalSeconds());
        f.server.enqueue(json(200, quota(32)));
        store.refreshQuota();
        store.refreshQuota();
        assertTrue(store.refreshingQuota());
        deliver();
        take("GET", "quota");
        assertEquals(32, store.profile().quota().chat().used());
        f.server.enqueue(json(200, Json.body()));
        store.refreshQuota();
        deliver();
        assertFalse(store.quotaError().isEmpty());
        assertEquals(32, store.profile().quota().chat().used());
    }

    @Test public void pagingUsesRecordIdAndRefreshReadsWebEditsAndEmptyState() throws Exception {
        JsonObject first = page(2, 21, "first");
        JsonObject repo = first.getAsJsonArray("items").get(0).getAsJsonObject().getAsJsonObject("repo");
        repo.addProperty("description", "intro");
        repo.addProperty("descriptionZh", "收藏简介");
        repo.addProperty("language", "Kotlin");
        f.server.enqueue(json(200, first));
        store.loadPage(2);
        assertTrue(store.loadingPage());
        deliver();
        var url = take("GET", "favorites").getRequestUrl();
        assertEquals("2", url.queryParameter("page"));
        assertEquals("20", url.queryParameter("size"));
        assertEquals(2, store.page());
        assertEquals(2, store.pages());
        assertEquals(List.of(NAME), store.names());
        assertEquals(7, store.repoId(NAME));
        assertEquals("收藏简介", store.summary(NAME));
        assertEquals("Kotlin", store.language(NAME));
        assertEquals(91, store.entry(NAME).status().favoriteId());
        f.server.enqueue(json(500, Json.body()));
        store.loadPage(1);
        deliver();
        assertEquals(2, store.page());
        assertFalse(store.pageError().isEmpty());
        f.server.enqueue(json(200, page(1, 1, "web")));
        store.loadPage(store.requested());
        deliver();
        assertEquals("web", store.entry(NAME).status().note());
        assertEquals("", store.summary(NAME));
        assertEquals("", store.language(NAME));
        assertTrue(store.pageError().isEmpty());
        f.server.enqueue(json(200, page(1, 0, null)));
        store.loadPage(1);
        deliver();
        assertTrue(store.names().isEmpty());
        assertFalse(store.entry(NAME).saved());
    }

    @Test public void additionDuringOlderPageReloadsOnceAtTheNewOffset() throws Exception {
        check(false);
        f.server.enqueue(json(200, page(1, 0, null)));
        f.server.enqueue(json(200, item(null)));
        f.server.enqueue(json(200, page(1, 1, null)));
        store.loadPage(1);
        store.toggle(NAME, store.entry(NAME));
        deliveries.remove(1).run();
        deliver();
        assertTrue(store.loadingPage());
        deliver();
        assertTrue(store.entry(NAME).saved());
        assertEquals(List.of(NAME), store.names());
        assertEquals(5, f.server.getRequestCount());
    }

    @Test public void statusesSplitAtFiftyAndEscapeQueryNames() throws Exception {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < 101; i++) names.add("org/name&+" + i);
        for (int start = 0; start < names.size(); start += 50) {
            JsonObject data = new JsonObject();
            for (int i = start; i < Math.min(start + 50, names.size()); i++) {
                data.add(names.get(i), status(i % 2 == 0, null));
            }
            f.server.enqueue(json(200, data));
        }
        store.checkCards(names);
        assertEquals(3, deliveries.size());
        for (int start = 0; start < names.size(); start += 50) {
            String sent = take("GET", "favorites/statuses").getRequestUrl().queryParameter("fullNames");
            assertEquals(String.join(",", names.subList(start, Math.min(start + 50, names.size()))), sent);
            deliver();
        }
        for (int i = 0; i < names.size(); i++) assertEquals(i % 2 == 0, store.entry(names.get(i)).saved());
    }

    @Test public void addEditClearDeleteUseOnlyFavoriteIdAndOneShotCsrf() throws Exception {
        check(false);
        f.server.enqueue(json(200, item(null)));
        var first = store.entry(NAME);
        store.toggle(NAME, first);
        store.toggle(NAME, first);
        store.toggle(NAME, store.entry(NAME));
        assertTrue(store.entry(NAME).writing());
        assertEquals(1, deliveries.size());
        deliver();
        JsonObject add = JsonParser.parseString(take("POST", "favorites").getBody().readUtf8()).getAsJsonObject();
        assertEquals(NAME, Json.str(add, "fullName"));
        assertTrue(add.get("note").isJsonNull());
        assertEquals(91, store.entry(NAME).status().favoriteId());
        String boundary = "😀".repeat(250);
        for (String note : List.of(boundary, "")) {
            f.server.enqueue(json(200, item(note.isEmpty() ? null : note)));
            store.edit(NAME, store.entry(NAME), note);
            deliver();
            var body = take("PATCH", "favorites/91").getBody().readUtf8();
            JsonObject edit = JsonParser.parseString(body).getAsJsonObject();
            assertEquals(1, edit.size());
            assertTrue(note.equals(edit.get("note").getAsString()));
            assertTrue(note.equals(store.entry(NAME).status().note()));
        }
        f.server.enqueue(json(200, JsonParser.parseString("{\"ok\":true}").getAsJsonObject()));
        store.toggle(NAME, store.entry(NAME));
        deliver();
        assertEquals(0, take("DELETE", "favorites/91").getBodySize());
        assertFalse(store.entry(NAME).saved());
    }

    @Test public void length501RejectedBeforeTrimWithoutNetwork() throws Exception {
        check(true);
        int count = f.server.getRequestCount();
        String tooLong = "😀".repeat(250) + " ";
        store.edit(NAME, store.entry(NAME), tooLong);
        assertTrue(store.entry(NAME).error().contains("500"));
        assertEquals("before", store.entry(NAME).status().note());
        assertThrows(Problem.class, () -> new FavoriteApi(api).add(NAME, tooLong));
        assertEquals(count, f.server.getRequestCount());
        assertTrue(deliveries.isEmpty());
    }

    @Test public void staleBatchAndPageCannotOverwriteNewerEdit() throws Exception {
        check(true);
        JsonObject batch = new JsonObject();
        batch.add(NAME, status(false, null));
        f.server.enqueue(json(200, batch));
        f.server.enqueue(json(200, page(1, 1, "old")));
        f.server.enqueue(json(200, item("new")));
        store.checkCards(List.of(NAME));
        store.loadPage(1);
        store.edit(NAME, store.entry(NAME), "new");
        deliveries.remove(2).run();
        deliver();
        deliver();
        assertEquals("new", store.entry(NAME).status().note());
        assertFalse(store.entry(NAME).busy());
    }

    @Test public void writeFailureRestoresBeforeAndNeverReplays503() throws Exception {
        check(true);
        f.server.enqueue(json(503, Json.body()).setHeader("Retry-After", "0"));
        f.server.enqueue(json(200, item("unexpected")));
        store.edit(NAME, store.entry(NAME), "attempt");
        deliver();
        take("PATCH", "favorites/91");
        assertEquals("before", store.entry(NAME).status().note());
        assertFalse(store.entry(NAME).error().isEmpty());
        assertFalse(store.entry(NAME).busy());
        assertEquals(3, f.server.getRequestCount());
    }

    @Test public void gatewayTimeoutChecksStatusBeforeUnlockAndNeverReposts() throws Exception {
        check(false);
        f.server.enqueue(json(504, Json.body()));
        f.server.enqueue(json(200, status(true, null)));
        store.toggle(NAME, store.entry(NAME));
        deliver();
        assertTrue(store.entry(NAME).writing());
        store.toggle(NAME, store.entry(NAME));
        deliver();
        take("POST", "favorites");
        take("GET", "favorites/status");
        assertEquals(4, f.server.getRequestCount());
        assertTrue(store.entry(NAME).saved());
        assertTrue(store.entry(NAME).error().isEmpty());
    }

    @Test public void droppedDeleteAndFailedCheckRequireManualReadFirst() throws Exception {
        check(true);
        f.server.enqueue(json(200, Json.body()).setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST));
        f.server.enqueue(json(503, Json.body()));
        store.toggle(NAME, store.entry(NAME));
        deliver();
        deliver();
        take("DELETE", "favorites/91");
        take("GET", "favorites/status");
        assertNull(store.entry(NAME).status());
        store.toggle(NAME, store.entry(NAME));
        assertEquals(4, f.server.getRequestCount());
        check(false);
    }

    @Test public void unauthorizedExpiresOnlyItsOwnSession() throws Exception {
        check(true);
        f.server.enqueue(json(401, Json.body("code", "unauthorized")));
        store.refreshQuota();
        deliver();
        assertSame(api, expired);
        assertNull(store.entry(NAME));
        assertNull(store.profile());
    }

    @Test public void logoutAndSwitchDropOldPageNoteQuotaWriteAndUnauthorized() throws Exception {
        check(true);
        var old = store.entry(NAME);
        f.server.enqueue(json(200, page(1, 1, "private")));
        f.server.enqueue(json(200, quota(29)));
        f.server.enqueue(json(200, item("late")));
        f.server.enqueue(json(401, Json.body()));
        store.loadPage(1);
        store.refreshQuota();
        store.edit(NAME, old, "late");
        store.check("org/another");
        store.bind(2, null, null);
        assertNull(store.profile());
        assertNull(store.entry(NAME));
        assertTrue(store.names().isEmpty());
        assertFalse(store.refreshingQuota());
        assertFalse(store.loadingPage());
        Api next = new Api(f.origin());
        try {
            store.bind(3, next, Json.body("id", "74"));
            f.server.enqueue(json(200, status(false, null)));
            store.check(NAME);
            deliveries.remove(4).run();
            int count = f.server.getRequestCount();
            store.edit(NAME, old, "stale");
            store.toggle(NAME, old);
            while (!deliveries.isEmpty()) deliver();
            assertEquals(count, f.server.getRequestCount());
            assertNull(expired);
            assertEquals(74, store.profile().id());
            assertNull(store.profile().quota());
            assertTrue(store.names().isEmpty());
            assertFalse(store.entry(NAME).saved());
            assertNull(store.entry("org/another"));
        } finally { next.close(false); }
    }

    @Test public void missingDetailNeverUsesEvenACachedFavoriteOrGuestIntent() throws Exception {
        check(true);
        var detail = new RepoDetail(RepoJson.parse(item(null).get("repo")));
        assertEquals(NAME, Favorites.detailName(new DetailRepository.State<>(detail, null)));
        int count = f.server.getRequestCount();
        String missing = Favorites.detailName(new DetailRepository.State<>(null, Problem.from(404, null, null, null)));
        assertNull(missing);
        store.check(missing);
        store.toggle(missing, store.entry(NAME));
        store.edit(missing, store.entry(NAME), "blocked");
        store.bind(2, null, null);
        store.check(NAME);
        store.toggle(NAME, store.entry(NAME));
        assertEquals(count, f.server.getRequestCount());
    }
}
