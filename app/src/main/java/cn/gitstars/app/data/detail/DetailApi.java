package cn.gitstars.app.data.detail;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import cn.gitstars.app.BuildConfig;
import cn.gitstars.app.data.repo.Repo;
import cn.gitstars.app.data.repo.RepoJson;
import cn.gitstars.app.network.Gateway;
import cn.gitstars.app.network.Problem;
import okhttp3.Call;
import okhttp3.CookieJar;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/** One validated repository per screen. Only these fixed public routes can be constructed. */
final class DetailApi {
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int SIMILAR_LIMIT = 6;
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES)
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .connectTimeout(8, TimeUnit.SECONDS).callTimeout(15, TimeUnit.SECONDS)
            .addNetworkInterceptor(chain -> {
                Response response = chain.proceed(chain.request());
                // Prevent OkHttp from replaying a 503 before our own bounded retry.
                return response.code() == 503
                        ? response.newBuilder().removeHeader("Retry-After").build() : response;
            }).build();

    private final HttpUrl origin;
    private final String fullName;
    private final Set<Call> active = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    DetailApi(URI root, String fullName) {
        if (!SafeLinks.validName(fullName)) throw new IllegalArgumentException("Invalid repository name");
        if (root != null && !root.equals(Gateway.configured())
                && !(BuildConfig.DEBUG && root.getPort() > 0 && root.getPort() <= 65535
                && root.toString().equals("http://127.0.0.1:" + root.getPort() + "/"))) {
            throw new IllegalArgumentException("Unexpected public gateway");
        }
        this.fullName = fullName;
        origin = root == null ? null : HttpUrl.get(root.toString());
    }

    private HttpUrl.Builder path(boolean similar) throws Problem {
        if (origin == null) throw Problem.local("尚未配置公开服务地址");
        HttpUrl.Builder url = origin.newBuilder().addPathSegments("api/repos");
        if (similar) url.addPathSegment("similar");
        return SafeLinks.appendName(url, fullName);
    }

    RepoDetail detail() throws Problem {
        return new RepoDetail(RepoJson.parse(matchingObject(get(path(false).build()))));
    }

    StarHistory history(int days) throws Problem {
        if (days != 7 && days != 30 && days != 90) throw Problem.format();
        JsonObject obj = matchingObject(get(path(false).addPathSegment("history")
                .addQueryParameter("days", Integer.toString(days)).build()));
        if (cn.gitstars.app.network.Json.number(obj, "days", 0) != days) throw Problem.format();
        return StarHistory.parse(fullName, days, obj.get("points"), false);
    }

    ReadmeSummary readme() throws Problem {
        JsonObject obj = matchingObject(get(path(false).addPathSegment("readme").build()));
        JsonElement summary = obj.get("summary");
        if (summary != null && !summary.isJsonNull() && !isString(summary)) throw Problem.format();
        String text = isString(summary) ? summary.getAsString().trim() : "";
        if (text.codePoints().allMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c))) text = "";
        JsonElement source = obj.get("sourceUrl");
        return new ReadmeSummary(fullName, text,
                SafeLinks.readme(isString(source) ? source.getAsString() : null, fullName));
    }

    List<Repo> similar() throws Problem {
        String body = get(path(true).addQueryParameter("limit", Integer.toString(SIMILAR_LIMIT)).build());
        try {
            Map<String, Repo> repos = new LinkedHashMap<>();
            for (JsonElement item : JsonParser.parseString(body).getAsJsonArray()) {
                // Check the raw name before RepoJson trims optional server strings.
                JsonElement name = item.getAsJsonObject().get("fullName");
                if (!isString(name) || !SafeLinks.validName(name.getAsString())) throw Problem.format();
                Repo repo = RepoJson.parse(item);
                repos.putIfAbsent(repo.fullName(), repo);
                if (repos.size() == SIMILAR_LIMIT) break;
            }
            return Collections.unmodifiableList(new ArrayList<>(repos.values()));
        } catch (RuntimeException malformed) {
            throw Problem.format();
        }
    }

    private JsonObject matchingObject(String body) throws Problem {
        try {
            JsonObject obj = JsonParser.parseString(body).getAsJsonObject();
            JsonElement name = obj.get("fullName");
            if (!isString(name) || !fullName.equalsIgnoreCase(name.getAsString())) throw Problem.format();
            return obj;
        } catch (RuntimeException malformed) {
            throw Problem.format();
        }
    }

    private static boolean isString(JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString();
    }

    void cancel() {
        closed = true;
        for (Call call : active) call.cancel();
    }

    private String get(HttpUrl url) throws Problem {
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
            active.add(call);
            try {
                if (closed || Thread.currentThread().isInterrupted()) throw Problem.offline();
                try (Response response = call.execute()) {
                    int status = response.code();
                    if (status == 200) return read(response.body());
                    if (status >= 500 && status < 600 && attempt == 0) continue;
                    if (status >= 200 && status < 300) throw Problem.format();
                    if (status >= 300 && status < 400) throw Problem.local("已拒绝公开服务重定向");
                    Problem failure = Problem.from(status, null, response.header("Retry-After"),
                            response.header("X-Request-Id"));
                    if (status == 401 || status == 403) {
                        throw new Problem(status, "public", "暂时无法访问此公开资源", 0, failure.reference);
                    }
                    throw failure;
                }
            } catch (IOException error) {
                if (attempt > 0 || closed || call.isCanceled()) throw Problem.offline();
            } finally {
                active.remove(call);
            }
        }
    }

    private static String read(ResponseBody body) throws IOException, Problem {
        if (body == null || body.contentType() == null || !body.contentType().subtype().endsWith("json")
                || body.contentLength() > MAX_BYTES || body.source().request(MAX_BYTES + 1L)) {
            throw Problem.format();
        }
        return body.string();
    }
}
