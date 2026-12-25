package cn.gitstars.app.network;

import com.google.gson.JsonObject;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.net.URI;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import cn.gitstars.app.AuthFixture;
import cn.gitstars.app.data.LoginRepository;
import okhttp3.mockwebserver.MockResponse;

import static cn.gitstars.app.AuthFixture.*;
import static org.junit.Assert.*;

public class AuthTest {
    private AuthFixture f;
    private LoginRepository repo;
    private Api api;

    @Before public void setup() throws IOException {
        f = new AuthFixture();
        api = new Api(f.origin());
        repo = new LoginRepository(api);
        f.anonymous();
    }

    @After public void close() throws IOException {
        if (api != null) api.close(false);
        f.close();
    }

    @Test public void existingPhoneRetainsAnonymousSessionAndLeadingZeroThenRotates() throws Exception {
        f.server.enqueue(f.sent(f.challenge));
        f.authenticated(false);
        String normalized = "+86" + f.phone;
        String challenge = Json.str(repo.send(normalized), "challengeId");
        assertEquals(73, Json.number(repo.verify(challenge, f.code), "id", 0));
        f.take("csrf");
        assertTrue(normalized.equals(Json.str(f.post("phone/send"), "phoneE164")));
        JsonObject verify = f.post("phone/verify");
        assertTrue(verify.get("code").getAsJsonPrimitive().isString());
        assertTrue(f.code.equals(Json.str(verify, "code")) && f.challenge.equals(Json.str(verify, "challengeId")));
        f.confirmed();
        assertTrue(f.next.equals(api.csrf()));
        assertEquals(5, f.server.getRequestCount());
    }

    @Test public void phoneRegistrationWaitsForConsentAndUsesOnlyTicket() throws Exception {
        f.newIdentity();
        String ticket = Json.str(repo.verify(f.challenge, f.code), "registrationTicket");
        assertTrue(f.ticket.equals(ticket));
        assertEquals(2, f.server.getRequestCount());
        f.authenticated(true);
        repo.register(false, ticket);
        f.take("csrf");
        f.post("phone/verify");
        JsonObject body = f.post("phone/register");
        assertEquals(1, body.size());
        assertTrue(ticket.equals(Json.str(body, "registrationTicket")));
        f.confirmed();
    }

    @Test public void wechatRegistrationUsesMobileChannelAndRotatedSession() throws Exception {
        f.wechat(f.appId, f.state);
        f.newIdentity();
        f.authenticated(true);
        String state = Json.str(repo.startWechat(""), "state");
        String code = random();
        String ticket = Json.str(repo.exchange(state, code, false), "registrationTicket");
        repo.register(true, ticket);
        f.take("csrf");
        assertEquals(0, f.post("wechat/start").size());
        JsonObject exchange = f.post("wechat/exchange");
        assertTrue(f.state.equals(Json.str(exchange, "state")) && code.equals(Json.str(exchange, "code")));
        assertTrue(f.ticket.equals(Json.str(f.post("wechat/register"), "registrationTicket")));
        f.confirmed();
    }

    @Test public void pairEndpointsNeverCreateOrConfirmAnAccount() throws Exception {
        String input = digits(12), proof = digits(12);
        f.wechat(f.appId, f.state);
        f.server.enqueue(json(200, Json.body("pairingCode", proof, "expiresIn", "20")));
        repo.startWechat(input);
        assertTrue(proof.equals(Json.str(repo.exchange(f.state, random(), true), "pairingCode")));
        f.take("csrf");
        assertTrue(input.equals(Json.str(f.post("wechat/pair/start"), "pairingCode")));
        assertTrue(f.state.equals(Json.str(f.post("wechat/pair/exchange"), "state")));
        assertEquals(3, f.server.getRequestCount());
    }

    @Test public void badOrExpiredCodeIsNeverRetried() {
        f.server.enqueue(json(400, Json.body("code", "invalid_input", "message", f.code)));
        Problem p = assertThrows(Problem.class, () -> repo.verify(f.challenge, f.code));
        assertEquals(400, p.status);
        assertTrue(p.display().contains("过期") && !p.display().contains(f.code));
        assertEquals(2, f.server.getRequestCount());
    }

    @Test public void rateLimitRespectsHeaderAndSmsFailureRespectsBody() {
        f.server.enqueue(json(429, Json.body("code", "rate_limited")).setHeader("Retry-After", "31"));
        f.server.enqueue(json(503, Json.body("code", "sms_unavailable", "retryAfter", "46"))
                .setHeader("Retry-After", "0"));
        f.server.enqueue(f.sent(f.challenge));
        Problem limited = assertThrows(Problem.class, () -> repo.send(f.phone));
        assertEquals(31, limited.waitSeconds);
        Problem unavailable = assertThrows(Problem.class, () -> repo.send(f.phone));
        assertEquals(46, unavailable.waitSeconds);
        assertTrue(unavailable.display().contains("短信"));
        assertEquals(3, f.server.getRequestCount());
    }

    @Test public void conflictsDoNotMergeOrFetchMe() {
        for (boolean wx : new boolean[]{false, true}) {
            f.server.enqueue(json(409, Json.body("code", "identity_conflict")));
            Problem error = assertThrows(Problem.class, () -> repo.register(wx, f.ticket));
            assertTrue(error.display().contains("原账号"));
        }
        assertEquals(3, f.server.getRequestCount());
    }

    @Test public void forbiddenOnlyRefreshesOnNextExplicitAction() throws Exception {
        f.server.enqueue(json(403, Json.body("code", "forbidden")));
        f.server.enqueue(csrf(f.next));
        f.server.enqueue(f.sent(f.challenge));
        assertEquals(403, assertThrows(Problem.class, () -> repo.send(f.phone)).status);
        assertEquals(2, f.server.getRequestCount());
        repo.send(f.phone);
        f.take("csrf");
        f.post("phone/send");
        f.take("csrf");
        assertTrue(f.next.equals(f.take("phone/send").getHeader("X-XSRF-TOKEN")));
    }

    @Test public void concurrentTokenFetchIsCoalesced() throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(api::csrf);
            var second = pool.submit(api::csrf);
            assertTrue(f.token.equals(first.get(4, TimeUnit.SECONDS)));
            assertTrue(f.token.equals(second.get(4, TimeUnit.SECONDS)));
            assertEquals(1, f.server.getRequestCount());
        } finally { pool.shutdownNow(); }
    }

    @Test public void missingCsrfCookiePreventsPost() throws Exception {
        api.csrf();
        api.invalidateToken();
        f.server.enqueue(json(200, Json.body("token", f.next)));
        assertThrows(Problem.class, () -> repo.send(f.phone));
        assertEquals(2, f.server.getRequestCount());
    }

    @Test public void rejectsUnrotatedSessionEvenWithValidMe() throws Exception {
        api.csrf();
        f.server.enqueue(json(200, Json.body("status", "authenticated")));
        f.server.enqueue(csrf(f.next));
        f.server.enqueue(json(200, Json.body("id", "73")));
        assertThrows(Problem.class, () -> repo.verify(f.challenge, f.code));
    }

    @Test public void unauthorizedMeCannotConfirmLogin() {
        f.server.enqueue(json(200, Json.body("status", "authenticated"))
                .addHeader("Set-Cookie", sessionCookie(f.rotated)));
        f.server.enqueue(csrf(f.next));
        f.server.enqueue(json(401, Json.body("code", "unauthorized")));
        assertEquals(401, assertThrows(Problem.class, () -> repo.exchange(f.state, random(), false)).status);
    }

    @Test public void rejectsInvalidPathsOriginsAndRedirects() {
        assertThrows(IllegalArgumentException.class, () -> new Api(URI.create("http://example.org/")));
        for (String path : new String[]{"api/internal/check", "api/../ai/", "api/%69nternal/x", "//example.org/"}) {
            assertThrows(Problem.class, () -> api.url(path));
        }
        f.server.enqueue(new MockResponse().setResponseCode(307).setHeader("Location", "/api/auth/phone/send"));
        assertEquals(307, assertThrows(Problem.class, () -> repo.send(f.phone)).status);
        assertEquals(2, f.server.getRequestCount());
    }

    @Test public void servletCanCreateAnonymousSessionOnlyOnFirstPost() throws Exception {
        try (AuthFixture isolated = new AuthFixture()) {
            Api client = new Api(isolated.origin());
            try {
                LoginRepository login = new LoginRepository(client);
                isolated.server.enqueue(csrf(isolated.token));
                isolated.server.enqueue(isolated.sent(isolated.challenge)
                        .addHeader("Set-Cookie", sessionCookie(isolated.session)));
                isolated.server.enqueue(csrf(isolated.token));
                isolated.authenticated(false);
                login.send(isolated.phone);
                login.verify(isolated.challenge, isolated.code);
                isolated.take("csrf");
                isolated.take("phone/send");
                assertTrue(isolated.take("csrf").getHeader("Cookie").contains(isolated.session));
                isolated.post("phone/verify");
                isolated.confirmed();
            } finally { client.close(false); }
        }
    }

    @Test public void malformedChallengesAndWrongSuccessStatusAreRejected() {
        f.server.enqueue(json(202, Json.body("challengeId", f.challenge)));
        f.server.enqueue(json(200, Json.body("status", "authenticated")));
        assertThrows(Problem.class, () -> repo.send(f.phone));
        assertThrows(Problem.class, () -> repo.register(false, f.ticket));
        assertEquals(3, f.server.getRequestCount());
    }
}
