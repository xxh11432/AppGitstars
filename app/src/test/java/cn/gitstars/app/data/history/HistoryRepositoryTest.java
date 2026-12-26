package cn.gitstars.app.data.history;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import cn.gitstars.app.AuthFixture;
import cn.gitstars.app.data.history.AccountDeletion.Phase;
import cn.gitstars.app.data.history.HistoryApi.Kind;
import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Problem;
import cn.gitstars.app.network.Work;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.mockwebserver.SocketPolicy;

import static org.junit.Assert.*;

public class HistoryRepositoryTest {
    private static final String IDEA = """
            {"id":11,"title":"计划","rawText":"  原文  ","revision":3,"createdAt":"2026-12-21T11:10:04",
             "structured":{"must":[{"key":"license","value":["MIT","Apache"]}]}}
            """;
    private static final String CHAT = """
            {"id":12,"title":"会话","messageCount":2,"mode":"chat","updatedAt":"2026-12-21T02:10:55"}
            """;
    private static final String COMPARE = """
            {"id":13,"repoKeys":["org/a","org/b"],"schemaVersion":"v1","shared":true}
            """;
    private static final String RESULT = """
            {"id":13,"repoKeys":["org/a","org/b"],"schemaVersion":"v1","shareToken":"excluded",
             "result":{"schemaVersion":"v1","verdict":{"recommended":["org/a"],"caveats":["限制"]},
             "dimensions":[{"key":"activity","label":"活跃度"}],
             "cells":[{"dimensionKey":"activity","repoKey":"org/a","value":"正常","evidence":[{"snippet":"证据片段"}]},
             {"dimensionKey":"activity","repoKey":"org/b","value":"不可推断","evidence":[]}]}}
            """;
    private final Queue<Runnable> callbacks = new ArrayDeque<>();
    private AuthFixture f;
    private Api api;
    private HistoryRepository store;
    private boolean expired;
    private String cleared;
    private final AuthFixture.Memory vault = new AuthFixture.Memory();

    // Run real HTTP, then deliberately delay main-thread delivery, including stale callbacks.
    private final HistoryRepository.Runner runner = new HistoryRepository.Runner() {
        @Override public <T> Work run(Work.Source<T> source, Consumer<T> success, Consumer<Problem> failure) {
            try {
                T value = source.run();
                callbacks.add(() -> success.accept(value));
            } catch (Problem error) {
                callbacks.add(() -> failure.accept(error));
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
        api.cookies().persistAfterConfirmation(vault);
        store = new HistoryRepository(runner, new HistoryRepository.Session() {
            @Override public void expired(Api snapshot, Problem error) {
                assertEquals(401, error.status);
                expired = true;
                clear(snapshot, "expired");
            }

            @Override public void clear(Api snapshot, String notice) {
                assertSame(api, snapshot);
                cleared = notice;
                snapshot.close(true);
                store.bind(store.generation() + 1, 0, null);
            }
        }, () -> {});
        store.bind(1, 73, api);
    }

    @After public void close() throws Exception {
        api.close(false);
        f.close();
    }

    private static MockResponse response(String text) {
        return AuthFixture.json(200, JsonParser.parseString(text).getAsJsonObject());
    }

    private static MockResponse page(int number, int total, String row) {
        return response("{\"page\":" + number + ",\"total\":" + total + ",\"size\":20,\"items\":[" + row + "]}");
    }

    private void deliver() { callbacks.remove().run(); }

    private RecordedRequest request(String method, String path) throws Exception {
        RecordedRequest req = f.server.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(req);
        assertEquals(method, req.getMethod());
        assertEquals("/api/" + path, req.getPath());
        assertEquals("no-store", req.getHeader("Cache-Control"));
        assertTrue(req.getHeader("Cookie").contains("GS_SESSION=" + f.session));
        if (method.equals("DELETE") || method.equals("POST")) {
            assertTrue(f.token.equals(req.getHeader("X-XSRF-TOKEN")));
            assertEquals(0, req.getBodySize());
        }
        return req;
    }

    private void select(Kind kind, String row) throws Exception {
        f.server.enqueue(page(1, 21, row));
        store.select(kind);
        deliver();
        request("GET", kind.path + "?page=1&size=20");
        assertEquals(1, store.page().items().size());
    }

    private void open(String result) throws Exception {
        long id = store.page().items().get(0).id();
        f.server.enqueue(response(result));
        store.open(store.page().items().get(0));
        deliver();
        request("GET", store.kind().path + "/" + id);
    }

    private String token() { return f.ticket.substring(0, 32); }

    private String comparison(boolean shared) {
        JsonObject data = JsonParser.parseString(RESULT).getAsJsonObject();
        data.addProperty("shareToken", shared ? token() : null);
        data.addProperty("account", f.session);
        data.addProperty("note", f.next);
        data.addProperty("createdAt", "2026-12-25T08:00:00");
        data.addProperty("ideaId", 97213);
        data.getAsJsonObject("result").addProperty("rawText", f.challenge);
        data.getAsJsonObject("result").getAsJsonObject("verdict").addProperty("privateNote", f.next);
        return data.toString();
    }

    private void direct(boolean shared) throws Exception {
        f.server.enqueue(response(comparison(shared)));
        store.openComparison(13);
        deliver();
        request("GET", "comparisons/13");
        assertTrue(store.shareable());
        assertEquals(shared, store.shared());
    }

    private void anonymousRequest() throws Exception {
        var req = f.server.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(req);
        assertEquals("GET", req.getMethod());
        assertTrue(("/api/comparisons/share/" + token()).equals(req.getPath()));
        assertEquals("no-store", req.getHeader("Cache-Control"));
        assertNull(req.getHeader("Cookie"));
        assertNull(req.getHeader("X-XSRF-TOKEN"));
        assertNull(req.getHeader("Authorization"));
    }

    @Test public void unsavedGuestAndWrongKindHaveNoShareAction() throws Exception {
        store.openComparison(0);
        store.openComparison(-1);
        store.confirmShare(null);
        assertFalse(store.shareable());
        assertNull(store.preview());
        assertEquals(1, f.server.getRequestCount());
        select(Kind.IDEAS, IDEA);
        open(IDEA);
        store.confirmShare(store.detail());
        store.confirmRevoke(store.detail());
        assertFalse(store.shareable());
        store.bind(2, 0, null);
        store.openComparison(13);
        assertEquals(3, f.server.getRequestCount());
    }

    @Test public void localPreviewAndCancelledOrStaleDialogsNeverWrite() throws Exception {
        direct(false);
        var cancelled = store.detail();
        assertEquals(0, store.preview().run().id());
        store.confirmShare(null);
        assertEquals(2, f.server.getRequestCount());
        store.releasePage();
        direct(true);
        store.confirmShare(cancelled);
        store.confirmRevoke(cancelled);
        store.confirmRevoke(null);
        assertTrue(store.shared());
        assertNull(store.takeShareText());
        assertEquals(3, f.server.getRequestCount());
    }

    @Test public void copyRequiresCurrentOwnedHttpsLinkAndNeverCreatesOne() throws Exception {
        direct(false);
        var old = store.detail();
        store.confirmCopy(old, value -> fail());
        store.releasePage();
        direct(true);
        store.confirmCopy(old, value -> fail());
        assertEquals(3, f.server.getRequestCount());
        for (boolean shared : new boolean[]{true, false}) {
            f.server.enqueue(response(comparison(shared)));
            store.confirmCopy(store.detail(), value -> fail()); // Loopback HTTP is never exportable.
            deliver();
            request("GET", "comparisons/13");
            assertFalse(store.notice().contains(token()));
            assertEquals(shared, store.shared());
        }
        assertEquals(5, f.server.getRequestCount());
    }

    @Test public void explicitShareRechecksBeforeOneCsrfPostAndReusesExistingLink() throws Exception {
        String persisted = vault.data;
        select(Kind.COMPARISONS, COMPARE);
        open(comparison(false));
        for (boolean shared : new boolean[] { false, true }) {
            var target = store.detail();
            f.server.enqueue(response(comparison(shared)));
            f.server.enqueue(AuthFixture.json(200, Json.body("token", token(), "url", "https://other.invalid/")));
            store.confirmShare(target);
            store.confirmShare(target);
            request("GET", "comparisons/13");
            deliver();
            store.confirmShare(target);
            request("POST", "comparisons/13/share");
            deliver();
            assertTrue(store.shared());
            assertEquals("已分享", store.page().items().get(0).summary());
            assertNull(store.takeShareText()); // A debug HTTP fixture must never reach the chooser.
            assertFalse(store.notice().contains(token()));
            assertTrue(persisted.equals(vault.data) && !vault.data.contains(token()));
        }
        assertEquals(7, f.server.getRequestCount());
    }

    @Test public void expiredOrUnknownOrChangedPreflightSuppressesWrite() throws Exception {
        for (String current : new String[] { comparison(true).replaceFirst("v1", "v2"),
                comparison(true).replace("活跃度", "变更"), comparison(true).replace("\"id\":13", "\"id\":14") }) {
            direct(true);
            f.server.enqueue(response(current));
            store.confirmShare(store.detail());
            deliver();
            request("GET", "comparisons/13");
            assertFalse(store.busy());
            assertNull(store.takeShareText());
            if (store.detail().upgradeRequired()) {
                assertFalse(store.shared());
                assertFalse(store.shareable());
                store.confirmShare(store.detail());
            }
            store.releasePage();
        }
        direct(true);
        f.server.enqueue(AuthFixture.json(404, new JsonObject()));
        f.server.enqueue(page(1, 0, ""));
        store.confirmShare(store.detail());
        deliver();
        deliver();
        request("GET", "comparisons/13");
        request("GET", "comparisons?page=1&size=20");
        assertNull(store.detail());
        assertFalse(store.shared());
        assertTrue(store.notice().contains("记录不可用"));
        assertEquals(10, f.server.getRequestCount());
    }

    @Test public void malformedTokenForbiddenAndUnavailableDoNotReplayOrExposeSecrets() throws Exception {
        direct(false);
        for (MockResponse reply : new MockResponse[] {
                AuthFixture.json(200, Json.body("token", token() + " ")),
                AuthFixture.json(503, Json.body("detail", token())).setHeader("Retry-After", "0"),
                AuthFixture.json(403, Json.body("message", token())) }) {
            f.server.enqueue(response(comparison(false)));
            f.server.enqueue(reply);
            store.confirmShare(store.detail());
            deliver();
            deliver();
            request("GET", "comparisons/13");
            request("POST", "comparisons/13/share");
            assertFalse(store.shared());
            assertFalse(store.notice().contains(token()));
            assertNull(store.takeShareText());
        }
        assertEquals(8, f.server.getRequestCount());
    }

    @Test public void anonymousProjectionDropsNestedAndTopLevelSecretsAndNeverAcceptsCookies() throws Exception {
        direct(true);
        for (int i = 0; i < 2; i++) {
            f.server.enqueue(response(comparison(true)).addHeader("Set-Cookie", AuthFixture.sessionCookie(f.next)));
            var view = store.preview().run();
            anonymousRequest();
            assertEquals(0, view.id());
            assertEquals("org/a、org/b", view.title());
            assertTrue(view.body().contains("v1 · 2026-12-25 08:00"));
            assertTrue(view.body().contains("证据片段"));
            for (String secret : new String[]{token(), f.challenge, f.session, f.next, "97213"}) {
                assertFalse((view.title() + view.body() + view).contains(secret));
            }
            assertTrue(f.session.equals(api.cookies().session().value()));
        }
    }

    @Test public void anonymousUnknownSchemaRedirectAndRevokedLinkFailClosed() throws Exception {
        direct(true);
        for (String version : new String[] {comparison(true).replaceFirst("v1", "v2"),
                comparison(true).replace("\"result\":{\"schemaVersion\":\"v1\"", "\"result\":{\"schemaVersion\":\"v3\"")}) {
            f.server.enqueue(response(version));
            var view = store.preview().run();
            anonymousRequest();
            assertTrue(view.upgradeRequired());
            assertEquals("", view.body());
        }
        f.server.enqueue(new MockResponse().setResponseCode(302).setHeader("Location", "/api/auth/me"));
        assertThrows(Problem.class, () -> store.preview().run());
        anonymousRequest();
        f.server.enqueue(AuthFixture.json(404, Json.body("message", token())));
        assertEquals("分享链接已失效或不存在", assertThrows(Problem.class, () -> store.preview().run()).display());
        anonymousRequest();
        store.linkExpired(store.detail());
        assertFalse(store.shared());
        assertEquals(6, f.server.getRequestCount());
    }

    @Test public void confirmedRevokeClearsBeforeAnonymous404AndUpdatesList() throws Exception {
        select(Kind.COMPARISONS, COMPARE);
        open(comparison(true));
        f.server.enqueue(response("{\"ok\":true}"));
        f.server.enqueue(AuthFixture.json(404, Json.body("detail", token())));
        store.confirmRevoke(store.detail());
        store.confirmRevoke(store.detail());
        request("POST", "comparisons/13/share/revoke");
        deliver();
        assertFalse(store.shared());
        assertNull(store.takeShareText());
        assertEquals("私人对比", store.page().items().get(0).summary());
        anonymousRequest();
        deliver();
        assertEquals(HistoryRepository.Revocation.VERIFIED, store.revocation());
        assertTrue(store.notice().contains("旧链接已失效"));
        assertEquals(5, f.server.getRequestCount());
    }

    @Test public void failedRevokeRetainsShareForManualRetryAndReadableOldLinkIsFlagged() throws Exception {
        direct(true);
        for (MockResponse reply : new MockResponse[] {response("{\"ok\":\"true\"}"),
                AuthFixture.json(503, new JsonObject()).setHeader("Retry-After", "0")}) {
            f.server.enqueue(reply);
            store.confirmRevoke(store.detail());
            deliver();
            request("POST", "comparisons/13/share/revoke");
            assertTrue(store.shared());
            assertTrue(store.notice().contains("重试"));
        }
        f.server.enqueue(response("{\"ok\":true}"));
        f.server.enqueue(response(comparison(true)));
        store.confirmRevoke(store.detail());
        deliver();
        deliver();
        request("POST", "comparisons/13/share/revoke");
        anonymousRequest();
        assertEquals(HistoryRepository.Revocation.STILL_READABLE, store.revocation());
        assertTrue(store.notice().contains("仍可访问"));
        assertFalse(store.shared());
        assertEquals(6, f.server.getRequestCount());
    }

    @Test public void current401ClearsCapabilityAndDetail() throws Exception {
        direct(true);
        f.server.enqueue(AuthFixture.json(401, new JsonObject()));
        store.confirmRevoke(store.detail());
        deliver();
        assertTrue(expired);
        assertFalse(store.shared());
        assertNull(store.detail());
        assertNull(store.preview());
        assertNull(store.takeShareText());
    }

    @Test public void switchDiscardsLateShareSuccessAnd401AndStopsPendingPreflight() throws Exception {
        for (int status : new int[]{0, 200, 401}) {
            direct(true);
            f.server.enqueue(response(comparison(true)));
            store.confirmShare(store.detail());
            request("GET", "comparisons/13");
            if (status != 0) {
                f.server.enqueue(AuthFixture.json(status, Json.body("token", token())));
                deliver();
                request("POST", "comparisons/13/share");
            }
            store.bind(store.generation() + 1, 74, api);
            deliver();
            assertFalse(expired);
            assertFalse(store.shared());
            assertNull(store.detail());
            assertNull(store.takeShareText());
        }
        assertEquals(9, f.server.getRequestCount());
    }

    @Test public void guestCannotLoadOrMutate() {
        store.bind(2, 0, null);
        for (Kind kind : Kind.values()) store.select(kind);
        store.refresh();
        store.move(1);
        store.submitAccount(2, "删除");
        store.verifyAccount();
        assertEquals(1, f.server.getRequestCount());
        assertNull(store.page());
        assertNull(store.detail());
    }

    @Test public void pageForwardAndBackForEachKindAndRejectMalformedPaging() throws Exception {
        for (Kind kind : Kind.values()) {
            String row = switch (kind) {
                case IDEAS -> IDEA;
                case CONVERSATIONS -> CHAT;
                case COMPARISONS -> COMPARE;
            };
            select(kind, row);
            assertTrue(store.page().hasNext());
            f.server.enqueue(page(2, 21, row));
            store.move(1);
            store.move(1);
            deliver();
            request("GET", kind.path + "?page=2&size=20");
            assertEquals(2, store.page().page());
            assertFalse(store.page().hasNext());
            f.server.enqueue(page(1, 21, row));
            store.move(-1);
            deliver();
            request("GET", kind.path + "?page=1&size=20");
            assertEquals(1, store.page().page());
        }
        var previous = store.page();
        f.server.enqueue(page(3, 21, COMPARE));
        store.move(1);
        deliver();
        assertSame(previous, store.page());
        assertFalse(store.notice().isEmpty());
    }

    @Test public void ideaShowsOriginalRevisionAndConditionsAndCannotDelete() throws Exception {
        select(Kind.IDEAS, IDEA);
        var row = store.page().items().get(0);
        assertEquals("原文", row.summary());
        assertEquals("2026-12-21 11:10", row.time());
        open(IDEA);
        assertTrue(store.detail().body().contains("  原文  "));
        assertTrue(store.detail().body().contains("修订版 3"));
        assertTrue(store.detail().body().contains("MIT、Apache"));
        store.confirmRemoval(store.detail());
        assertEquals(3, f.server.getRequestCount());
        store.closeDetail();
        open(IDEA.replace("\"id\":11", "\"id\":99"));
        assertNull(store.detail());
        assertFalse(store.notice().isEmpty());
    }

    private String chat() {
        return "{\"conversation\":" + CHAT + ",\"messages\":[{\"role\":\"user\",\"content\":\""
                + f.ticket + "\"},{\"role\":\"assistant\",\"content\":\"回答\"}]}";
    }

    @Test public void conversationMessagesStayInOrderAndSecretsDoNotEnterDiagnosticsOrStorage() throws Exception {
        String savedSession = vault.data;
        select(Kind.CONVERSATIONS, CHAT);
        open(chat());
        String body = store.detail().body();
        assertTrue(body.contains(f.ticket) && body.indexOf(f.ticket) < body.indexOf("回答"));
        assertEquals("2 条消息", store.page().items().get(0).summary());
        assertEquals("HistoryEntry", store.page().items().get(0).toString());
        assertEquals("HistoryPage", store.page().toString());
        assertEquals("HistoryDetail", store.detail().toString());
        assertTrue(vault.data.equals(savedSession) && !vault.data.contains(f.ticket) && !vault.data.contains(f.token));
        f.server.enqueue(AuthFixture.json(500, Json.body("message", f.ticket, "detail", f.session, "code", f.token)));
        store.confirmRemoval(store.detail());
        deliver();
        assertFalse(store.notice().contains(f.ticket));
        assertFalse(store.notice().contains(f.session));
        assertFalse(store.notice().contains(f.token));
        assertTrue(vault.data.equals(savedSession));
    }

    @Test public void comparisonV1EvidenceButUnknownOrConflictingSchemaNeverInterpreted() throws Exception {
        select(Kind.COMPARISONS, COMPARE);
        open(RESULT);
        assertFalse(store.detail().upgradeRequired());
        assertTrue(store.detail().body().contains("活跃度"));
        assertTrue(store.detail().body().contains("证据片段"));
        assertTrue(store.detail().body().contains("信息不足"));
        assertFalse(store.detail().body().contains("不可推断"));
        assertFalse(store.detail().body().contains("excluded"));
        for (String invalid : new String[] {
                "{\"id\":13,\"schemaVersion\":\"v2\",\"result\":false}",
                "{\"id\":13,\"result\":{\"verdict\":{\"recommended\":[\"old\"]}}}",
                RESULT.replaceFirst("v1", "v1 "),
                RESULT.replace("\"result\":{\"schemaVersion\":\"v1\"", "\"result\":{\"schemaVersion\":\"future\"")
        }) {
            store.closeDetail();
            open(invalid);
            assertTrue(store.detail().upgradeRequired());
            assertEquals("", store.detail().body());
        }
    }

    @Test public void onlyConfirmedCurrentConversationOrComparisonDeletesOnceAndRefreshes() throws Exception {
        for (Kind kind : new Kind[]{ Kind.CONVERSATIONS, Kind.COMPARISONS }) {
            select(kind, kind == Kind.CONVERSATIONS ? CHAT : COMPARE);
            String detail = kind == Kind.CONVERSATIONS ? chat() : RESULT;
            open(detail);
            var cancelled = store.detail();
            int count = f.server.getRequestCount();
            store.closeDetail();
            store.confirmRemoval(cancelled);
            assertEquals(count, f.server.getRequestCount());
            open(detail);
            store.confirmRemoval(cancelled);
            assertEquals(count + 1, f.server.getRequestCount());
            var current = store.detail();
            f.server.enqueue(response("{\"ok\":true}"));
            f.server.enqueue(page(1, 0, ""));
            store.confirmRemoval(current);
            store.confirmRemoval(current);
            deliver();
            assertNull(store.detail());
            assertTrue(store.page().items().isEmpty());
            deliver();
            request("DELETE", kind.path + "/" + current.id());
            request("GET", kind.path + "?page=1&size=20");
            assertEquals(count + 3, f.server.getRequestCount());
        }
    }

    @Test public void missingOnReadOrDeleteRemovesRecordEvenWhenRefreshFails() throws Exception {
        for (boolean deleting : new boolean[]{false, true}) {
            select(Kind.CONVERSATIONS, CHAT);
            if (deleting) open(chat());
            f.server.enqueue(AuthFixture.json(404, Json.body("detail", f.ticket)));
            f.server.enqueue(AuthFixture.json(500, new JsonObject()));
            if (deleting) store.confirmRemoval(store.detail());
            else store.open(store.page().items().get(0));
            deliver();
            assertNull(store.detail());
            assertTrue(store.page().items().isEmpty());
            deliver();
            assertTrue(store.notice().startsWith("记录不可用"));
            assertFalse(store.notice().contains(f.ticket));
            request(deleting ? "DELETE" : "GET", "conversations/12");
            request("GET", "conversations?page=1&size=20");
        }
    }

    @Test public void accountRequiresExactTextAndCurrentGenerationThenClearsSessionOnce() throws Exception {
        select(Kind.IDEAS, IDEA);
        for (String wrong : new String[]{null, "", "删", " 删除", "删除 ", "删除\n", "确认删除"}) {
            assertFalse(store.deletion().canSubmit(wrong));
            store.submitAccount(1, wrong);
        }
        assertTrue(store.deletion().canSubmit("删除"));
        store.submitAccount(0, "删除");
        assertEquals(2, f.server.getRequestCount());
        f.server.enqueue(response("{\"ok\":true}"));
        store.submitAccount(1, "删除");
        store.submitAccount(1, "删除");
        assertEquals(Phase.SUBMITTING, store.deletion().phase());
        assertNotNull(store.page());
        assertNull(cleared);
        deliver();
        request("DELETE", "account");
        assertTrue(cleared.contains("账号已删除"));
        assertNull(vault.data);
        assertNull(api.cookies().session());
        assertNull(store.page());
        store.refresh();
        assertEquals(3, f.server.getRequestCount());
    }

    @Test public void readTimeoutLocksDeletionUntilManualOldSessionCheck() throws Exception {
        f.server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE));
        store.submitAccount(1, "删除");
        deliver();
        request("DELETE", "account");
        assertEquals(Phase.PENDING, store.deletion().phase());
        store.releasePage();
        store.bind(1, 73, api);
        store.submitAccount(1, "删除");
        store.refresh();
        assertEquals(2, f.server.getRequestCount());
        for (int status : new int[]{200, 503, 401}) {
            f.server.enqueue(AuthFixture.json(status, Json.body("id", "73")));
            store.verifyAccount();
            store.verifyAccount();
            assertEquals(Phase.CHECKING, store.deletion().phase());
            deliver();
            request("GET", "auth/me");
            if (status != 401) {
                assertEquals(Phase.PENDING, store.deletion().phase());
                assertTrue(store.deletion().notice().contains("状态待核实"));
                assertFalse(store.deletion().canSubmit("删除"));
                assertNull(cleared);
                assertNotNull(vault.data);
            }
        }
        assertEquals(5, f.server.getRequestCount());
        assertTrue(cleared.contains("旧会话已失效"));
        assertFalse(cleared.contains("账号已删除"));
        assertNull(vault.data);
    }

    @Test public void ambiguousResponseDoesNotReplayAndChecksOriginalCookieDespiteSetCookie() throws Exception {
        f.server.enqueue(AuthFixture.json(503, new JsonObject()).setHeader("Retry-After", "0")
                .addHeader("Set-Cookie", "GS_SESSION=; HttpOnly; Path=/; Max-Age=0"));
        store.submitAccount(1, "删除");
        deliver();
        request("DELETE", "account");
        assertNull(api.cookies().session());
        assertEquals(Phase.PENDING, store.deletion().phase());
        f.server.enqueue(AuthFixture.json(401, new JsonObject()));
        store.verifyAccount();
        deliver();
        request("GET", "auth/me");
        assertEquals(3, f.server.getRequestCount());
        assertNotNull(cleared);
    }

    @Test public void nonBooleanOkIsUncertainAndCannotBeRetried() {
        f.server.enqueue(response("{\"ok\":\"true\"}"));
        store.submitAccount(1, "删除");
        deliver();
        store.submitAccount(1, "删除");
        assertEquals(Phase.PENDING, store.deletion().phase());
        assertNull(cleared);
        assertEquals(2, f.server.getRequestCount());
    }

    @Test public void locallyExpiredSessionNeverSendsAccountDelete() {
        api.cookies().dispose(false);
        store.submitAccount(1, "删除");
        assertTrue(store.notice().contains("未提交"));
        assertEquals(Phase.IDLE, store.deletion().phase());
        assertEquals(1, f.server.getRequestCount());
        assertNull(cleared);
    }

    @Test public void lateVerification401CannotInvalidateNewGenerationEvenWithSameApi() throws Exception {
        f.server.enqueue(AuthFixture.json(500, new JsonObject()));
        store.submitAccount(1, "删除");
        deliver();
        request("DELETE", "account");
        f.server.enqueue(AuthFixture.json(401, new JsonObject()));
        store.verifyAccount();
        request("GET", "auth/me");
        store.bind(2, 0, null);
        store.bind(3, 73, api);
        f.server.enqueue(page(1, 1, IDEA));
        store.refresh();
        deliver();
        assertTrue(store.busy());
        assertNull(cleared);
        assertFalse(expired);
        deliver();
        assertEquals(1, store.page().items().size());
        assertEquals(Phase.IDLE, store.deletion().phase());
    }

    @Test public void unauthorizedClearsHistoryAndPreventsFurtherReads() throws Exception {
        select(Kind.CONVERSATIONS, CHAT);
        f.server.enqueue(AuthFixture.json(401, new JsonObject()));
        store.open(store.page().items().get(0));
        deliver();
        assertTrue(expired);
        assertNull(store.page());
        assertNull(store.detail());
        store.refresh();
        assertEquals(3, f.server.getRequestCount());
    }

    @Test public void staleRowsDetailsDeleteAnd401CannotTouchNextGeneration() throws Exception {
        select(Kind.CONVERSATIONS, CHAT);
        var old = store.page().items().get(0);
        f.server.enqueue(response(chat()));
        store.open(old);
        store.bind(2, 0, null);
        assertNull(store.page());
        store.bind(3, 73, api);
        f.server.enqueue(AuthFixture.json(401, new JsonObject()));
        store.refresh();
        store.bind(4, 0, null);
        store.bind(5, 73, api);
        f.server.enqueue(response("{\"ok\":true}"));
        store.submitAccount(5, "删除");
        store.bind(6, 0, null);
        Api other = new Api(f.origin());
        try {
            store.bind(7, 74, other);
            f.server.enqueue(page(1, 1, IDEA));
            store.refresh();
            deliver();
            deliver();
            deliver();
            assertTrue(store.busy());
            assertNull(store.page());
            assertNull(store.detail());
            assertNull(cleared);
            assertFalse(expired);
            assertEquals(Phase.IDLE, store.deletion().phase());
            deliver();
            store.open(old);
            assertFalse(store.busy());
            assertEquals(11, store.page().items().get(0).id());
        } finally {
            other.close(false);
        }
    }
}
