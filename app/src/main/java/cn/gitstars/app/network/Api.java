package cn.gitstars.app.network;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import cn.gitstars.app.BuildConfig;
import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSink;

/** Blocking calls run on the bounded IO pool. Each instance has its own cookie jar and CSRF lock. */
public final class Api {
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    private static final Executor CLEANUP = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "GitStars-HTTP-cleanup");
        thread.setDaemon(true);
        return thread;
    });
    private final HttpUrl origin;
    private final SiteCookies cookies;
    private final OkHttpClient http;
    private final Object lock = new Object();
    private volatile String token = "";
    private long revision = -1;
    private volatile boolean closed;

    public Api(URI base) {
        origin = base == null ? null : HttpUrl.get(Gateway.parse(base.toString(), BuildConfig.DEBUG).toString());
        cookies = origin == null ? null : new SiteCookies(origin);
        OkHttpClient.Builder builder = new OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS).writeTimeout(15, TimeUnit.SECONDS)
                .callTimeout(40, TimeUnit.SECONDS).retryOnConnectionFailure(false)
                .followRedirects(false).followSslRedirects(false);
        if (cookies != null) builder.cookieJar(cookies);
        http = builder.build();
    }

    public boolean configured() { return origin != null; }
    public SiteCookies cookies() { return cookies; }

    public HttpUrl url(String path) throws Problem {
        if (!configured()) throw Problem.local("尚未配置登录服务，可选择暂不登录");
        if (!path.matches("(api|ai)/[a-zA-Z0-9/_-]+")
                && !(path.matches("api/me/skills/bookmarks/[a-zA-Z0-9-]{1,39}/[a-zA-Z0-9_.-]{1,100}")
                && !path.endsWith("/.") && !path.endsWith("/.."))) throw Problem.format();
        HttpUrl url = origin.resolve(path);
        if (url == null || !url.scheme().equals(origin.scheme()) || !url.host().equals(origin.host())
                || url.port() != origin.port() || !url.encodedPath().startsWith("/" + path.split("/")[0] + "/")
                || url.encodedPath().matches("/api/+internal(/.*)?") || url.fragment() != null) {
            throw Problem.format();
        }
        return url;
    }

    public JsonElement get(String path) throws Problem {
        return execute(new Request.Builder().url(url("api/" + path)).get(), 200);
    }

    public JsonElement get(String path, String... query) throws Problem {
        HttpUrl.Builder target = url("api/" + path).newBuilder();
        for (int i = 0; i < query.length; i += 2) target.addQueryParameter(query[i], query[i + 1]);
        return execute(new Request.Builder().url(target.build()).get(), 200);
    }

    public JsonElement post(String path, JsonObject body) throws Problem {
        return post(path, body, 200);
    }

    public JsonElement post(String path, JsonObject body, int expected) throws Problem {
        return write("POST", path, body, expected);
    }

    public JsonElement put(String path, JsonObject body) throws Problem {
        return write("PUT", path, body, 200);
    }

    public void requireSession() throws Problem {
        if (closed || cookies == null || cookies.session() == null) throw Problem.offline();
    }

    public JsonElement patch(String path, JsonObject body) throws Problem {
        return write("PATCH", path, body, 200);
    }

    public JsonElement delete(String path) throws Problem {
        return write("DELETE", path, null, 200);
    }

    private JsonElement write(String method, String path, JsonObject body, int expected) throws Problem {
        HttpUrl target = url("api/" + path);
        String csrf = csrf();
        // Even a 503 with Retry-After: 0 must never replay a one-time operation.
        byte[] bytes = body == null ? new byte[0] : body.toString().getBytes(StandardCharsets.UTF_8);
        RequestBody input = new RequestBody() {
            @Override public MediaType contentType() { return JSON; }
            @Override public long contentLength() { return bytes.length; }
            @Override public boolean isOneShot() { return true; }
            @Override public void writeTo(BufferedSink sink) throws IOException { sink.write(bytes); }
        };
        try {
            return execute(new Request.Builder().url(target).method(method, input)
                    .header("X-XSRF-TOKEN", csrf), expected);
        } catch (Problem error) {
            // Spring maps both permission and CSRF failures to forbidden. Only refresh on
            // the next explicit action, since we cannot prove this operation never ran.
            if (error.status == 403) invalidateToken();
            throw error;
        }
    }

    public String csrf() throws Problem {
        synchronized (lock) {
            if (closed) throw Problem.offline();
            if (!token.isEmpty() && revision == cookies.revision() && cookies.hasToken(token)) return token;
            String next = Json.str(get("auth/csrf"), "token");
            if (!next.matches("[A-Za-z0-9_-]{1,1024}") || !cookies.hasToken(next)) {
                throw Problem.format();
            }
            token = next;
            revision = cookies.revision();
            return next;
        }
    }

    public void invalidateToken() {
        synchronized (lock) { token = ""; }
    }

    private JsonElement execute(Request.Builder request, int expected) throws Problem {
        if (closed || Thread.currentThread().isInterrupted()) throw Problem.offline();
        Call call = http.newCall(request.header("Accept", "application/json")
                .header("Cache-Control", "no-store").build());
        Work.attach(call);
        try (Response response = call.execute()) {
            if (closed) throw Problem.offline();
            if (!response.isSuccessful()) throw problem(response);
            if (response.code() != expected) throw Problem.format();
            return read(response.body(), 2 * 1024 * 1024);
        } catch (IOException ignored) {
            throw Problem.offline();
        } finally {
            Work.detach();
        }
    }

    public static Problem problem(Response response) {
        JsonElement data = JsonNull.INSTANCE;
        try { data = read(response.body(), 16 * 1024); } catch (Problem | IOException ignored) {}
        return Problem.from(response.code(), data, response.header("Retry-After"), response.header("X-Request-Id"));
    }

    static JsonElement read(ResponseBody body, int limit) throws IOException, Problem {
        if (body == null || body.contentType() == null || !body.contentType().subtype().endsWith("json")
                || body.contentLength() > limit || body.source().request(limit + 1L)) throw Problem.format();
        try {
            JsonElement value = JsonParser.parseString(body.string());
            if (value == null || value.isJsonNull()) throw Problem.format();
            return value;
        } catch (RuntimeException ignored) {
            throw Problem.format();
        }
    }

    public void close(boolean erase) {
        closed = true;
        if (cookies != null) cookies.dispose(erase);
        token = "";
        // Closing a TLS socket can write a close_notify record. Keep that off the UI thread.
        CLEANUP.execute(() -> {
            http.dispatcher().cancelAll();
            http.connectionPool().evictAll();
        });
    }
}
