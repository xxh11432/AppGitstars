package cn.gitstars.app.data.repo;

import java.io.IOException;
import java.net.URI;
import java.util.List;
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

/** Single public endpoint. Never shares an account client, cookies, credentials or interceptors. */
final class RankApi {
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES)
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .connectTimeout(8, TimeUnit.SECONDS).callTimeout(15, TimeUnit.SECONDS)
            .addNetworkInterceptor(chain -> {
                Response response = chain.proceed(chain.request());
                // Otherwise OkHttp silently replays a 503 with Retry-After: 0 before our backoff.
                return response.code() == 503
                        ? response.newBuilder().removeHeader("Retry-After").build() : response;
            }).build();

    private final HttpUrl origin;
    private volatile Call active;

    RankApi(URI root) {
        // Production receives only the validated build origin. Allow a local test server in debug.
        if (root != null && !root.equals(Gateway.configured())
                && !(BuildConfig.DEBUG && root.getPort() > 0 && root.getPort() <= 65535
                && root.toString().equals("http://127.0.0.1:" + root.getPort() + "/"))) {
            throw new IllegalArgumentException("Unexpected public gateway");
        }
        origin = root == null ? null : HttpUrl.get(root.toString());
    }

    void cancel() {
        Call call = active;
        if (call != null) call.cancel();
    }

    List<Repo> fetch(Rank rank) throws Problem {
        if (origin == null) throw Problem.local("尚未配置公开服务地址，暂时无法加载榜单");
        HttpUrl url = origin.newBuilder().addPathSegments("api/repos/rank")
                .addQueryParameter("type", rank.type).addQueryParameter("limit", "20").build();
        Request request = new Request.Builder().url(url).header("Accept", "application/json")
                .header("Cache-Control", "no-store").build();

        for (int attempt = 0; ; attempt++) {
            if (attempt > 0) {
                try {
                    Thread.sleep(ThreadLocalRandom.current().nextInt(200, 451));
                } catch (InterruptedException cancelled) {
                    Thread.currentThread().interrupt();
                    throw Problem.offline();
                }
            }
            Call call = HTTP.newCall(request);
            active = call;
            try {
                if (Thread.currentThread().isInterrupted()) throw Problem.offline();
                try (Response response = call.execute()) {
                    int status = response.code();
                    if (status == 200) return parse(response.body());
                    if (status >= 500 && status < 600 && attempt == 0) continue;
                    if (status >= 200 && status < 300) throw Problem.format();
                    if (status >= 300 && status < 400) throw Problem.local("已拒绝榜单服务重定向");
                    if (status == 401 || status == 403) throw Problem.local("公开榜单暂时无法访问");
                    throw Problem.from(status, null, response.header("Retry-After"),
                            response.header("X-Request-Id"));
                }
            } catch (IOException error) {
                if (attempt > 0 || call.isCanceled()) throw Problem.offline();
            } finally {
                active = null;
            }
        }
    }

    private static List<Repo> parse(ResponseBody body) throws IOException, Problem {
        if (body == null || body.contentType() == null || !body.contentType().subtype().endsWith("json")
                || body.contentLength() > MAX_BYTES || body.source().request(MAX_BYTES + 1L)) {
            throw Problem.format();
        }
        return RepoJson.ranking(body.string());
    }
}
