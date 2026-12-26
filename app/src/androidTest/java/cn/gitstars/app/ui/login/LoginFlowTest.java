package cn.gitstars.app.ui.login;

import android.app.Application;
import android.os.SystemClock;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import cn.gitstars.app.AuthFixture;
import cn.gitstars.app.data.Accounts;
import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Problem;

import static cn.gitstars.app.AuthFixture.*;
import static cn.gitstars.app.ui.login.LoginViewModel.Mode.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class LoginFlowTest {
    private final Application app = ApplicationProvider.getApplicationContext();
    private final Memory vault = new Memory();
    private AuthFixture f;
    private Accounts accounts;
    private LoginViewModel vm;
    private long now = 100;

    private static void ui(Runnable action) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(action);
    }

    private static void await(BooleanSupplier condition) {
        long deadline = SystemClock.elapsedRealtime() + 8000;
        AtomicBoolean done = new AtomicBoolean();
        do {
            ui(() -> done.set(condition.getAsBoolean()));
            if (done.get()) return;
            SystemClock.sleep(20);
        } while (SystemClock.elapsedRealtime() < deadline);
        fail("Timed out waiting for login state");
    }

    private void act(Runnable action) {
        ui(action);
        await(() -> !vm.busy);
    }

    private void attempt() {
        ui(() -> {
            if (vm != null) vm.abandon();
            vm = new LoginViewModel(app, accounts, () -> now);
            vm.consent(true);
            vm.changeEmail(f.email);
        });
    }

    @Before public void setup() throws IOException {
        f = new AuthFixture();
        accounts = new Accounts(f.origin(), vault);
        attempt();
        f.anonymous();
    }

    @After public void close() throws IOException {
        ui(() -> { vm.abandon(); accounts.clear(""); });
        f.close();
    }

    private void send() {
        f.server.enqueue(f.sent(f.challenge));
        act(() -> { vm.send(); vm.send(); });
        assertEquals(17, vm.remaining());
        assertEquals(79, vm.lifetime());
    }

    private void verify() {
        act(() -> { vm.changeCode(f.code); vm.verify(); vm.verify(); });
    }

    @Test public void wrongCodeCooldownResendExpiryAndAddressChange() throws Exception {
        send();
        f.server.enqueue(json(400, Json.body("code", "invalid_input")));
        verify();
        assertTrue(vm.code.isEmpty() && vm.message.contains("验证"));
        act(() -> { vm.changeCode(f.code); vm.send(); });
        assertEquals(3, f.server.getRequestCount());
        assertTrue(vm.canVerify());
        String replacement = random();
        f.server.enqueue(f.sent(replacement));
        act(() -> { now += 17000; vm.send(); });
        assertTrue(vm.code.isEmpty() && !vm.canVerify());
        f.server.enqueue(json(400, Json.body("code", "invalid_input")));
        verify();
        f.take("csrf");
        f.post("email/send");
        f.post("email/verify");
        f.post("email/send");
        assertTrue(replacement.equals(Json.str(f.post("email/verify"), "challengeId")));
        act(() -> { vm.changeCode(f.code); now += 79000; vm.tick(); vm.verify(); });
        assertTrue(vm.code.isEmpty() && !vm.canVerify() && vm.message.contains("过期"));
        send();
        act(() -> { vm.changeCode(f.code); vm.changeEmail("other@example.org"); });
        assertTrue(vm.code.isEmpty() && !vm.canVerify() && vm.remaining() == 0);
        assertEquals(6, f.server.getRequestCount());
    }

    @Test public void delayedSendCannotRestoreOldChallenge() throws Exception {
        f.server.enqueue(f.sent(f.challenge).setBodyDelay(250, TimeUnit.MILLISECONDS));
        ui(vm::send);
        f.take("csrf");
        f.take("email/send");
        ui(() -> vm.changeEmail(""));
        SystemClock.sleep(400);
        ui(() -> assertTrue(!vm.busy && vm.remaining() == 0 && vm.lifetime() == 0));
    }

    @Test public void emailUnavailableAndRateLimitDelayManualRetry() {
        f.server.enqueue(json(503, Json.body("code", "email_unavailable", "retryAfter", "13")));
        act(vm::send);
        assertEquals(13, vm.remaining());
        act(vm::send);
        assertEquals(2, f.server.getRequestCount());
        f.server.enqueue(json(429, Json.body("code", "rate_limited")).setHeader("Retry-After", "49"));
        act(() -> { now += 13000; vm.send(); });
        assertEquals(49, vm.remaining());
        assertTrue(vm.message.contains("频繁"));
    }

    @Test public void emailCancelDropsTicketAndExplicitConfirmationPostsOnce() throws Exception {
        send();
        f.newIdentity();
        verify();
        assertEquals(REGISTER, vm.mode);
        act(() -> { vm.reset(); vm.register(); });
        assertEquals(3, f.server.getRequestCount());
        assertFalse(accounts.state().signedIn());
        f.anonymous();
        ui(() -> now += 18000);
        send();
        f.newIdentity();
        verify();
        f.authenticated(true);
        act(() -> { vm.register(); vm.register(); });
        assertEquals(73, accounts.state().id());
        for (int i = 0; i < 2; i++) {
            f.take("csrf");
            f.post("email/send");
            f.post("email/verify");
        }
        f.post("email/register");
        f.confirmed();
        assertEquals(9, f.server.getRequestCount());
    }

    @Test public void ambiguousRegistrationOnlyChecksSession() throws Exception {
        send();
        f.newIdentity();
        verify();
        f.server.enqueue(json(503, Json.body("code", "auth_unavailable")));
        act(vm::register);
        assertEquals(CHECK, vm.mode);
        f.server.enqueue(csrf(f.next));
        f.server.enqueue(json(401, Json.body("code", "unauthorized")));
        act(() -> { vm.register(); vm.confirm(); });
        assertEquals(LOGIN, vm.mode);
        assertFalse(accounts.state().signedIn());
        assertEquals(6, f.server.getRequestCount());
        f.take("csrf");
        f.post("email/send");
        f.post("email/verify");
        f.post("email/register");
        f.take("csrf");
        f.take("me");
    }

    private void start(String state) {
        f.github(GithubCallbackActivity.REDIRECT, state);
        act(vm::github);
        assertTrue(vm.waitingGithub());
        ui(() -> {
            android.net.Uri url = android.net.Uri.parse(vm.takeAuthorizationUrl());
            assertEquals("https", url.getScheme());
            assertEquals("github.com", url.getAuthority());
            assertEquals("/login/oauth/authorize", url.getPath());
            assertEquals("S256", url.getQueryParameter("code_challenge_method"));
            assertTrue(f.pkce.equals(url.getQueryParameter("code_challenge")));
            assertTrue(state.equals(url.getQueryParameter("state")));
            assertEquals(GithubCallbackActivity.REDIRECT, url.getQueryParameter("redirect_uri"));
            assertTrue(vm.takeAuthorizationUrl().isEmpty());
            GithubCallbackActivity.expect(vm);
        });
    }

    private boolean callback(String url) {
        return GithubCallbackActivity.deliver(new android.content.Intent(
                android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)));
    }

    @Test public void consentAndRedirectAreRequiredForBothMethods() {
        act(() -> { vm.consent(false); vm.github(); vm.send(); });
        assertEquals(0, f.server.getRequestCount());
        f.github("https://example.org/", f.state);
        act(() -> { vm.consent(true); vm.github(); });
        assertTrue(!vm.waitingGithub() && vm.takeAuthorizationUrl().isEmpty());
        assertEquals(2, f.server.getRequestCount());
    }

    @Test public void unauthorizedGithubStartShowsErrorAndAllowsManualRetry() {
        f.server.enqueue(json(401, Json.body("code", "unauthorized")));
        act(vm::github);
        assertEquals(LOGIN, vm.mode);
        assertTrue(vm.message.contains("无法发起 GitHub 登录"));
        assertFalse(vm.waitingGithub());
        assertTrue(vm.takeAuthorizationUrl().isEmpty());
        assertFalse(accounts.state().signedIn());
        assertEquals(2, f.server.getRequestCount());
        f.anonymous();
        start(f.state);
        assertEquals(4, f.server.getRequestCount());
    }

    @Test public void cancelMismatchAndExpiredStateNeverExchange() {
        start(f.state);
        String base = GithubCallbackActivity.REDIRECT + "?state=" + f.state;
        act(() -> {
            assertFalse(callback(base + "&code=a&code=b"));
            assertFalse(callback(base + "&code=a&error=access_denied"));
            assertFalse(callback(base + "&state=b&code=a"));
            assertFalse(callback(base + "&code=a#fragment"));
            assertFalse(callback("https://example.org/?state=" + f.state + "&code=a"));
            assertFalse(vm.response(random(), random(), false));
            assertTrue(vm.waitingGithub());
            assertTrue(callback(base + "&error=access_denied"));
        });
        assertTrue(vm.mode == LOGIN && vm.message.contains("取消"));
        start(f.state);
        act(() -> { now += 120000; assertFalse(callback(base + "&code=a")); vm.tick(); });
        assertFalse(vm.waitingGithub());
        assertEquals(3, f.server.getRequestCount());
    }

    @Test public void duplicateCallbackRejectedAndFreshStateReplayRefusedByServer() {
        String code = random();
        start(f.state);
        f.server.enqueue(json(409, Json.body("code", "identity_conflict")));
        act(() -> { String url = GithubCallbackActivity.REDIRECT + "?state=" + f.state + "&code=" + code;
            assertTrue(callback(url));
            assertFalse(callback(url)); });
        assertTrue(vm.mode == LOGIN && vm.message.contains("原账号"));
        assertEquals(3, f.server.getRequestCount());
        f.anonymous();
        String second = random();
        start(second);
        f.server.enqueue(json(400, Json.body("code", "invalid_input")));
        act(() -> vm.response(second, code, false));
        assertTrue(!accounts.state().signedIn() && vm.mode == LOGIN && !vm.waitingGithub());
        assertEquals(6, f.server.getRequestCount());
    }

    @Test public void githubCancelThenConfirmOnce() throws Exception {
        start(f.state);
        f.newIdentity();
        act(() -> vm.response(f.state, random(), false));
        assertEquals(REGISTER, vm.mode);
        act(() -> { vm.reset(); vm.register(); });
        assertEquals(3, f.server.getRequestCount());
        String second = random();
        f.anonymous();
        start(second);
        f.newIdentity();
        act(() -> vm.response(second, random(), false));
        f.authenticated(true);
        act(() -> { vm.register(); vm.register(); });
        assertEquals(73, accounts.state().id());
        for (int i = 0; i < 2; i++) {
            f.take("csrf");
            assertEquals(Json.body("redirectUri", GithubCallbackActivity.REDIRECT), f.post("github/start"));
            f.post("github/exchange");
        }
        f.post("github/register");
        f.confirmed();
        assertEquals(9, f.server.getRequestCount());
    }

    @Test public void logoutAndLateUnauthorizedCannotAffectNextAccount() throws Exception {
        send();
        f.authenticated(false);
        verify();
        await(() -> vault.data != null);
        Api old = accounts.api();
        long generation = accounts.state().generation();
        f.server.enqueue(csrf(random()));
        f.server.enqueue(json(200, Json.body("code", "ok")).setBodyDelay(700, TimeUnit.MILLISECONDS)
                .addHeader("Set-Cookie", sessionCookie("") + "; Max-Age=0"));
        ui(accounts::logout);
        assertTrue(vault.data == null && accounts.state().me() == null && old.cookies().session() == null);
        f.take("csrf");
        f.take("email/send");
        f.take("email/verify");
        f.confirmed();
        f.take("csrf");
        assertTrue(f.take("logout").getHeader("Cookie").contains(f.rotated));
        attempt();
        f.anonymous();
        start(f.state);
        String second = random();
        f.server.enqueue(json(200, Json.body("status", "authenticated")).addHeader("Set-Cookie", sessionCookie(second)));
        f.server.enqueue(csrf(random()));
        f.server.enqueue(json(200, Json.body("id", "82")));
        act(() -> vm.response(f.state, random(), false));
        await(() -> vault.data != null);
        Problem expired = Problem.from(401, null, null, null);
        ui(() -> {
            accounts.expired(old, expired);
            assertFalse(accounts.accept(generation, old, Json.body("id", "73")));
        });
        SystemClock.sleep(800);
        assertTrue(accounts.state().id() == 82 && vault.data.contains(second));
        ui(() -> accounts.expired(accounts.api(), expired));
        assertTrue(accounts.state().me() == null && vault.data == null);
    }

    @Test public void restoredSessionIsHiddenUntilConfirmedAndUnauthorizedErasesIt() throws Exception {
        vault.data = sessionCookie(f.session);
        f.server.enqueue(json(401, Json.body("code", "unauthorized")));
        ui(() -> {
            accounts.restore();
            assertTrue(accounts.state().restoring() && !accounts.state().signedIn());
        });
        await(() -> !accounts.state().restoring());
        assertTrue(f.take("csrf").getHeader("Cookie").contains(f.session));
        f.take("me");
        assertTrue(vault.data == null && !accounts.state().signedIn() && !accounts.state().retryRestore());
        assertTrue(accounts.state().notice().contains("过期"));
    }

    @Test public void transientFailureAllowsManualRestoreFromOriginalVault() {
        vault.data = sessionCookie(f.session);
        f.server.enqueue(json(503, Json.body("code", "auth_unavailable")));
        ui(accounts::restore);
        await(() -> !accounts.state().restoring());
        assertTrue(accounts.state().retryRestore() && !accounts.state().signedIn() && vault.data != null);
        f.server.enqueue(csrf(f.next));
        f.server.enqueue(json(200, Json.body("id", "73")));
        ui(accounts::restore);
        await(() -> !accounts.state().restoring());
        assertEquals(73, accounts.state().id());
        assertEquals(4, f.server.getRequestCount());
    }

    @Test public void cancelledRestoreCannotResurrectSession() throws Exception {
        vault.data = sessionCookie(f.session);
        f.server.enqueue(json(200, Json.body("id", "73")).setBodyDelay(300, TimeUnit.MILLISECONDS));
        ui(accounts::restore);
        f.take("csrf");
        f.take("me");
        ui(() -> accounts.clear(""));
        SystemClock.sleep(450);
        ui(() -> assertTrue(accounts.state().me() == null && accounts.api() == null && vault.data == null));
    }
}
