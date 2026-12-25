package cn.gitstars.app.network;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;

import cn.gitstars.app.BuildConfig;
import okhttp3.Cookie;
import okhttp3.CookieJar;
import okhttp3.HttpUrl;

/** Each login attempt and authenticated account owns a separate jar. */
public final class SiteCookies implements CookieJar {
    private static final String SESSION = "GS_SESSION";
    private static final String CSRF = "XSRF-TOKEN";
    private static final long SESSION_WINDOW = 7 * 24 * 60 * 60 * 1000L;
    private final HttpUrl origin;
    private final List<Cookie> values = new ArrayList<>();
    private SessionVault vault;
    private boolean disposed;
    private long revision;

    public SiteCookies(HttpUrl origin) {
        Gateway.parse(origin.toString(), BuildConfig.DEBUG);
        this.origin = origin;
    }

    public synchronized boolean restore(SessionVault store) {
        if (disposed) return false;
        String raw = store.load();
        if (raw == null) return false;
        Cookie parsed = Cookie.parse(origin, raw);
        if (parsed == null || !validSession(parsed) || parsed.expiresAt() <= System.currentTimeMillis()) {
            store.clear();
            return false;
        }
        values.add(parsed);
        return true;
    }

    public synchronized void persistAfterConfirmation(SessionVault store) {
        if (disposed) return;
        vault = store;
        Cookie cookie = session();
        if (cookie != null) save(cookie); else store.clear();
    }

    private void save(Cookie cookie) {
        if (vault == null || !validSession(cookie)) return;
        Cookie.Builder out = new Cookie.Builder().name(SESSION).value(cookie.value())
                .hostOnlyDomain(origin.host()).path("/").httpOnly()
                .expiresAt(Math.min(cookie.expiresAt(), System.currentTimeMillis() + SESSION_WINDOW));
        if (cookie.secure()) out.secure();
        vault.save(out.build().toString());
    }

    private boolean validSession(Cookie cookie) {
        return cookie.name().equals(SESSION) && cookie.httpOnly() && cookie.path().equals("/")
                && cookie.hostOnly() && cookie.domain().equals(origin.host())
                && (!origin.isHttps() || cookie.secure()) && cookie.matches(origin) && !cookie.value().isEmpty();
    }

    private boolean sameOrigin(HttpUrl url) {
        return origin.host().equals(url.host()) && origin.port() == url.port()
                && origin.scheme().equals(url.scheme());
    }

    public synchronized Cookie session() {
        for (Cookie cookie : values) {
            if (validSession(cookie) && cookie.expiresAt() > System.currentTimeMillis()) return cookie;
        }
        return null;
    }

    public synchronized long revision() { return revision; }

    public synchronized boolean hasToken(String token) {
        for (Cookie cookie : loadForRequest(origin.resolve("api/auth/csrf"))) {
            if (CSRF.equals(cookie.name()) && token.equals(cookie.value())) return true;
        }
        return false;
    }

    @Override public synchronized void saveFromResponse(HttpUrl url, List<Cookie> incoming) {
        if (disposed || !sameOrigin(url)) return;
        for (Cookie cookie : incoming) {
            if (!cookie.hostOnly() || !origin.host().equals(cookie.domain())) continue;
            boolean isSession = cookie.name().equals(SESSION);
            if (!isSession && !cookie.name().equals(CSRF)) continue;
            boolean removed = cookie.expiresAt() <= System.currentTimeMillis() || cookie.value().isEmpty();
            if (isSession && (!cookie.path().equals("/") || !removed && !validSession(cookie))) continue;
            if (!isSession && (!cookie.path().matches("/(?:api/?)?")
                    || !removed && (origin.isHttps() != cookie.secure()))) continue;
            Cookie old = session();
            // Spring uses a single CSRF cookie at the servlet context path (/api).
            values.removeIf(c -> c.name().equals(cookie.name()));
            if (!removed) values.add(cookie);
            if (isSession) {
                if (!Objects.equals(old, session())) revision++;
                if (removed && vault != null) vault.clear();
                else if (!removed) save(cookie);
            }
        }
    }

    @Override public synchronized List<Cookie> loadForRequest(HttpUrl url) {
        List<Cookie> result = new ArrayList<>();
        // OkHttp 4 drops SameSite metadata. Enforce a stricter same-origin boundary
        // for every request, including restored Lax sessions. No browser redirects.
        if (disposed || !sameOrigin(url) || !(url.encodedPath().startsWith("/api/")
                || url.encodedPath().startsWith("/ai/"))) return result;
        Iterator<Cookie> it = values.iterator();
        while (it.hasNext()) {
            Cookie cookie = it.next();
            if (cookie.expiresAt() <= System.currentTimeMillis()) it.remove();
            else if (cookie.matches(url)) result.add(cookie);
        }
        return result;
    }

    public synchronized void dispose(boolean clear) {
        disposed = true;
        values.clear();
        if (clear && vault != null) vault.clear();
        vault = null;
        revision++;
    }
}
