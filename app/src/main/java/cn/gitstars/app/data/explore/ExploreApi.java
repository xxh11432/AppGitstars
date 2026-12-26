package cn.gitstars.app.data.explore;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import cn.gitstars.app.BuildConfig;
import cn.gitstars.app.network.Gateway;
import cn.gitstars.app.network.Problem;
import okhttp3.Call;
import okhttp3.CookieJar;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** One cancellable public GET, independent of account clients and disk caches. */
final class ExploreApi {
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES)
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .connectTimeout(8, TimeUnit.SECONDS).callTimeout(15, TimeUnit.SECONDS)
            .addNetworkInterceptor(chain -> {
                Response response = chain.proceed(chain.request());
                // Keep Retry-After: 0 from triggering an additional OkHttp 503 replay.
                return response.code() == 503
                        ? response.newBuilder().removeHeader("Retry-After").build() : response;
            }).build();

    private final HttpUrl root;
    private volatile boolean cancelled;
    private volatile Call active;

    ExploreApi(URI origin) {
        if (origin != null && !origin.equals(Gateway.configured())
                && !(BuildConfig.DEBUG && origin.getPort() > 0 && origin.getPort() <= 65535
                && origin.toString().equals("http://127.0.0.1:" + origin.getPort() + "/"))) {
            throw new IllegalArgumentException("Unexpected public gateway");
        }
        root = origin == null ? null : HttpUrl.get(origin.toString());
    }

    void cancel() {
        cancelled = true;
        Call call = active;
        if (call != null) call.cancel();
    }

    Meta meta() throws Problem {
        return Meta.parse(get(base().addPathSegment("meta").build()));
    }

    ExplorePage page(ExploreQuery query, int page) throws Problem {
        HttpUrl.Builder url = base().addPathSegment("repos");
        if (!query.keyword().isEmpty()) url.addQueryParameter("q", query.keyword());
        // ExploreQuery removes blank values. Use only the enum's wire key (poolType is response-only).
        query.filters().forEach((filter, value) -> url.addQueryParameter(filter.key, value));
        url.addQueryParameter("sort", query.sort().key)
                .addQueryParameter("order", query.ascending() ? "asc" : "desc")
                .addQueryParameter("page", Integer.toString(page))
                .addQueryParameter("size", Integer.toString(ExplorePage.SIZE));
        return ExplorePage.parse(get(url.build()), page);
    }

    private HttpUrl.Builder base() throws Problem {
        if (root == null) throw Problem.local("尚未配置公开服务地址，暂时无法搜索");
        return root.newBuilder().addPathSegment("api");
    }

    private JsonElement get(HttpUrl url) throws Problem {
        Request request = new Request.Builder().url(url).header("Accept", "application/json")
                .header("Cache-Control", "no-store").build();
        for (int attempt = 0; ; attempt++) {
            if (attempt > 0) {
                try {
                    Thread.sleep(ThreadLocalRandom.current().nextInt(200, 451));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw Problem.offline();
                }
            }
            Call call = HTTP.newCall(request);
            active = call;
            try {
                if (cancelled || Thread.currentThread().isInterrupted()) throw Problem.offline();
                try (Response response = call.execute()) {
                    int status = response.code();
                    if (status == 200) return parse(response.body());
                    if (attempt == 0 && status >= 500 && status < 600) continue;
                    if (status >= 200 && status < 300) throw Problem.format();
                    if (status >= 300 && status < 400) throw Problem.local("已拒绝搜索服务重定向");
                    if (status == 401 || status == 403) throw Problem.local("公开搜索暂时无法访问");
                    throw Problem.from(status, null, response.header("Retry-After"),
                            response.header("X-Request-Id"));
                }
            } catch (IOException failure) {
                if (attempt > 0 || cancelled) throw Problem.offline();
            } finally {
                active = null;
            }
        }
    }

    private static JsonElement parse(ResponseBody body) throws Problem, IOException {
        if (body == null || body.contentType() == null || !body.contentType().subtype().endsWith("json")
                || body.contentLength() > MAX_BYTES || body.source().request(MAX_BYTES + 1L)) {
            throw Problem.format();
        }
        try {
            return JsonParser.parseString(body.string());
        } catch (RuntimeException malformed) {
            throw Problem.format();
        }
    }
}
