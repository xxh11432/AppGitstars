package cn.gitstars.app.network;

import com.google.gson.JsonElement;

import java.io.IOException;
import java.net.URI;
import java.util.concurrent.TimeUnit;

import cn.gitstars.app.BuildConfig;
import cn.gitstars.app.data.detail.SafeLinks;
import okhttp3.Call;
import okhttp3.CookieJar;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/** An in-memory capability. Never use the authenticated client to follow it. */
public final class ComparisonLink {
    private static final OkHttpClient PUBLIC = new OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES).followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).callTimeout(20, TimeUnit.SECONDS).build();

    private final HttpUrl root;
    private final String token;

    public ComparisonLink(Api api, String token) throws Problem {
        this(api, Gateway.configured(), token);
    }

    private static HttpUrl checkedRoot(Api api, URI configured) throws Problem {
        HttpUrl root = api.url("api/comparisons").resolve("/");
        // The isolated test runner injects a loopback server instead of a build gateway.
        if (BuildConfig.DEBUG && configured == null && "127.0.0.1".equals(root.host())
                && !root.isHttps() && root.port() != 80) return root;
        if (configured == null || !SafeLinks.isHttps(configured.toString())
                || !root.equals(HttpUrl.get(configured.toString()))) {
            throw Problem.local("分享需要同站 HTTPS 网关");
        }
        return root;
    }

    public static void checkGateway(Api api) throws Problem { checkedRoot(api, Gateway.configured()); }

    ComparisonLink(Api api, URI configured, String token) throws Problem {
        if (token == null || !token.matches("[0-9a-f]{32}")) throw Problem.format();
        this.root = checkedRoot(api, configured);
        this.token = token;
    }

    public String text() {
        if (!root.isHttps()) return null;
        return root.newBuilder().addPathSegments("compare/s").addPathSegment(token).build().toString();
    }

    public JsonElement read() throws Problem {
        HttpUrl target = root.newBuilder().addPathSegments("api/comparisons/share").addPathSegment(token).build();
        Call call = PUBLIC.newCall(new Request.Builder().url(target)
                .header("Accept", "application/json").header("Cache-Control", "no-store").build());
        Work.attach(call);
        try (Response response = call.execute()) {
            // Do not retain any server error text, request ID or exception containing the URL.
            if (response.code() == 404) {
                throw new Problem(404, "expired", "分享链接已失效或不存在", 0, "");
            }
            if (response.code() != 200) throw Problem.local("无法读取分享，请稍后重试");
            return Api.read(response.body(), 2 * 1024 * 1024);
        } catch (IOException ignored) {
            throw Problem.offline();
        } finally {
            Work.detach();
        }
    }

    @Override public String toString() { return "ComparisonLink"; }
}
