package cn.gitstars.app.network;

import org.junit.Test;

import java.util.Collections;

import cn.gitstars.app.AuthFixture.Memory;
import okhttp3.Cookie;
import okhttp3.HttpUrl;

import static cn.gitstars.app.AuthFixture.*;
import static org.junit.Assert.*;

public class SiteCookiesTest {
    private final HttpUrl base = HttpUrl.get("https://test.example.org/");
    private final SiteCookies jar = new SiteCookies(base);
    private final Memory vault = new Memory();
    private final String session = random(), token = random();

    private void receive(String header) {
        Cookie parsed = Cookie.parse(base, header);
        assertNotNull(parsed);
        jar.saveFromResponse(base, Collections.singletonList(parsed));
    }

    @Test public void apiAndAiShareSessionButRespectServletCsrfPath() {
        receive(sessionCookie(session) + "; Secure");
        receive("XSRF-TOKEN=" + token + "; Path=/api; Secure");
        assertEquals(2, jar.loadForRequest(base.resolve("api/auth/me")).size());
        var ai = jar.loadForRequest(base.resolve("ai/match"));
        assertEquals(1, ai.size());
        assertTrue(session.equals(ai.get(0).value()) && ai.get(0).secure() && ai.get(0).httpOnly());
        for (String path : new String[]{"https://sub.test.example.org/api/me", "http://test.example.org/api/me",
                "https://test.example.org:9443/api/me", "assets/icons", "api2/me"}) {
            assertTrue(jar.loadForRequest(base.resolve(path)).isEmpty());
        }
    }

    @Test public void rejectsMissingFlagsOverbroadDomainsAndWrongPaths() {
        receive(sessionCookie(session));
        receive("GS_SESSION=" + session + "; Secure; Path=/");
        receive("GS_SESSION=" + session + "; Secure; HttpOnly; Path=/api");
        receive(sessionCookie(session) + "; Secure; Domain=example.org");
        receive("XSRF-TOKEN=" + token + "; Path=/api");
        receive("unrelated=" + token + "; Path=/; Secure");
        assertTrue(jar.loadForRequest(base.resolve("api/auth/me")).isEmpty());
    }

    @Test public void onlyConfirmedSessionPersistsAndDeleteRevokesIt() {
        receive(sessionCookie(session) + "; Secure");
        receive("XSRF-TOKEN=" + token + "; Path=/api; Secure");
        assertNull(vault.data);
        jar.persistAfterConfirmation(vault);
        assertTrue(vault.data.contains(session) && !vault.data.contains(token));
        SiteCookies restored = new SiteCookies(base);
        assertTrue(restored.restore(vault));
        assertTrue(restored.session().value().equals(session));
        assertFalse(restored.hasToken(token));
        receive(sessionCookie("") + "; Secure; Max-Age=0");
        assertTrue(jar.session() == null && vault.data == null);
    }

    @Test public void disposedJarCannotOverwriteOrClearNewAccount() {
        receive(sessionCookie(session) + "; Secure");
        jar.persistAfterConfirmation(vault);
        jar.dispose(true);
        assertNull(vault.data);
        vault.data = token;
        receive(sessionCookie(session) + "; Secure");
        receive(sessionCookie("") + "; Max-Age=0");
        assertTrue(jar.session() == null && token.equals(vault.data));
    }

    @Test public void invalidOrExpiredVaultIsErased() {
        vault.data = sessionCookie(session) + "; Secure; Max-Age=0";
        assertFalse(jar.restore(vault));
        assertNull(vault.data);
        vault.data = sessionCookie(session) + "; Domain=example.org; Secure";
        assertFalse(jar.restore(vault));
        assertNull(vault.data);
    }
}
