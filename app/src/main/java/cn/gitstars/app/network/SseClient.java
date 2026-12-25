package cn.gitstars.app.network;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;
import okio.BufferedSink;
import okio.BufferedSource;

/** A single POST attempt per stream. No reconnect, Last-Event-ID or redirect. */
public final class SseClient {
    private static final int ERROR_BYTES = 16 * 1024;
    private static final int MAX_CHARS = 1024 * 1024;
    private static final ScheduledThreadPoolExecutor TIMER = new ScheduledThreadPoolExecutor(1);
    static { TIMER.setRemoveOnCancelPolicy(true); }

    private final Api api;
    private final OkHttpClient client;
    private final long idleMs;

    public interface Listener {
        /** Return true after a protocol terminal event. Callbacks run serially off the UI thread. */
        boolean event(String name, String data, String id) throws Problem;
        void failure(Problem error);
    }

    public SseClient(Api api) { this(api, 300_000); }

    /** Includes calls still draining response bytes after a terminal event. */
    public void close() {
        client.dispatcher().cancelAll();
        client.connectionPool().evictAll();
    }

    SseClient(Api api, long idleMs) {
        this.api = api;
        this.idleMs = idleMs;
        OkHttpClient.Builder builder = new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS).writeTimeout(15, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.SECONDS).retryOnConnectionFailure(false)
                .followRedirects(false).followSslRedirects(false);
        if (api.cookies() != null) builder.cookieJar(api.cookies());
        client = builder.build();
    }

    public Stream post(String path, JsonObject body, Set<String> events, Listener listener) throws Problem {
        if (!path.startsWith("ai/")) throw Problem.format();
        byte[] json = body.toString().getBytes(StandardCharsets.UTF_8);
        RequestBody input = new RequestBody() {
            @Override public MediaType contentType() { return MediaType.get("application/json; charset=utf-8"); }
            @Override public long contentLength() { return json.length; }
            // Also prevents OkHttp's 503 + Retry-After: 0 follow-up.
            @Override public boolean isOneShot() { return true; }
            @Override public void writeTo(BufferedSink sink) throws IOException { sink.write(json); }
        };
        Request request = new Request.Builder().url(api.url(path)).post(input)
                .header("Accept", "text/event-stream").header("Cache-Control", "no-store").build();
        Stream stream = new Stream(client.newCall(request), events, listener);
        stream.arm();
        stream.call.enqueue(stream);
        return stream;
    }

    public final class Stream implements Callback {
        private final Call call;
        private final Set<String> events;
        private Listener listener;
        private ScheduledFuture<?> alarm;
        private long tick;
        private volatile int unknown;

        private Stream(Call call, Set<String> events, Listener listener) {
            this.call = call;
            this.events = new HashSet<>(events);
            this.listener = listener;
        }

        public int unknownCount() { return unknown; }

        public synchronized void cancel() {
            listener = null;
            alarm.cancel(false);
            call.cancel();
        }

        private synchronized void arm() {
            if (alarm != null) alarm.cancel(false);
            long expected = ++tick;
            alarm = TIMER.schedule(() -> timeout(expected), idleMs, TimeUnit.MILLISECONDS);
        }

        private synchronized void timeout(long expected) {
            if (tick != expected) return;
            call.cancel();
            fail(new Problem(0, "idle", "等待响应超时，请检查网络后重试", 0, ""));
        }

        private synchronized void fail(Problem problem) {
            alarm.cancel(false);
            Listener target = listener;
            listener = null;
            if (target != null) target.failure(problem);
        }

        private synchronized boolean dispatch(String name, String data, String id) throws Problem {
            if (listener == null) return false;
            arm();
            if (!events.contains(name)) unknown++;
            else if (listener.event(name, data, id)) listener = null;
            return listener != null;
        }

        @Override public void onFailure(Call call, IOException e) { fail(Problem.offline()); }

        @Override public void onResponse(Call call, Response response) {
            try (response) {
                ResponseBody body = response.body();
                if (!response.isSuccessful()) throw httpProblem(response);
                MediaType type = body == null ? null : body.contentType();
                if (type == null || !type.type().equals("text") || !type.subtype().equals("event-stream")) {
                    throw Problem.format();
                }
                parse(body.source());
                fail(new Problem(0, "eof", "连接提前结束，可重试本轮", 0, ""));
            } catch (Problem e) {
                fail(e);
            } catch (IOException ignored) {
                fail(Problem.offline());
            } catch (RuntimeException ignored) {
                fail(Problem.format());
            }
        }

        // CR/LF cannot occur in UTF-8 continuation bytes. Decode only complete lines
        // so even a very short event is dispatched before another read can block.
        private void parse(BufferedSource reader) throws IOException, Problem {
            byte[] buffer = new byte[8192];
            Buffer bytes = new Buffer();
            StringBuilder data = new StringBuilder();
            String event = "", id = "";
            boolean first = true, cr = false, terminal = false;
            for (int size; (size = reader.read(buffer)) != -1; ) {
                // Allow the server to finish persistence after done/error, bounded by the last alarm.
                if (terminal) continue;
                for (int i = 0; i < size; i++) {
                    byte c = buffer[i];
                    if (cr && c == '\n') { cr = false; continue; }
                    cr = c == '\r';
                    if (!cr && c != '\n') {
                        if (bytes.size() >= MAX_CHARS) throw Problem.format();
                        bytes.writeByte(c);
                        continue;
                    }
                    String line = bytes.readUtf8();
                    if (first && line.startsWith("\ufeff")) line = line.substring(1);
                    first = false;
                    if (line.length() == 0) {
                        if (data.length() > 0 && !dispatch(event.isEmpty() ? "message" : event,
                                data.substring(0, data.length() - 1), id)) {
                            terminal = true;
                            break;
                        }
                        event = "";
                        data.setLength(0);
                        continue;
                    }
                    int colon = line.indexOf(":");
                    String key = colon < 0 ? line : line.substring(0, colon);
                    String value = colon < 0 ? "" : line.substring(colon + 1);
                    if (value.startsWith(" ")) value = value.substring(1);
                    switch (key) {
                        case "event" -> event = value;
                        case "id" -> { if (value.indexOf('\0') < 0) id = value; }
                        case "data" -> {
                            if (data.length() + value.length() > MAX_CHARS) throw Problem.format();
                            data.append(value).append('\n');
                        }
                    }
                }
            }
        }
    }

    private static Problem httpProblem(Response response) {
        JsonObject data = new JsonObject();
        ResponseBody body = response.body();
        try {
            if (body != null && body.contentLength() <= ERROR_BYTES && !body.source().request(ERROR_BYTES + 1L)) {
                data = Json.object(JsonParser.parseString(body.source().readUtf8()));
            }
        } catch (IOException | RuntimeException ignored) { /* use HTTP status only */ }
        return problem(response.code(), data, response.header("Retry-After"), response.header("X-Request-Id"));
    }

    public static Problem problem(int status, JsonObject data, String retry, String requestId) {
        JsonElement detail = data.get("detail");
        if (detail != null && detail.isJsonObject()) data = detail.getAsJsonObject();
        Problem base = Problem.from(status, data, retry, requestId);
        String message = base.getMessage();
        if ("quota_exceeded".equals(base.code) || "token_budget_exceeded".equals(base.code)) {
            long used = Json.number(data, "used", -1), limit = Json.number(data, "limit", -1);
            String reset = Json.str(data, "resetAt");
            message = "今日额度已用完" + (used >= 0 && limit >= 0 ? "（已用 " + used + "/" + limit + "）" : "")
                    + (reset.matches("[0-9T:.Z+ -]{8,40}") ? "\n重置时间 " + reset.replace('T', ' ') : "，请在重置后重试");
        } else if (status == 400 || status == 422) {
            // FastAPI detail may contain the raw input. Never reflect it or an HTML error page.
            message = detail != null && detail.isJsonArray()
                    ? "请求字段格式或长度有误，请检查输入" : "提交内容无效，请检查输入后重试";
        } else if (status == 403) {
            message = "请求未获授权，请核对账号权限或重新登录";
        } else if ("timeout".equals(base.code)) {
            message = "生成超时，请稍后重试";
        } else if ("chat_failed".equals(base.code)) {
            message = "对话生成失败，请稍后重试";
        } else if ("llm_not_configured".equals(base.code)) {
            message = "AI 服务尚未配置模型，请联系管理员";
        }
        String ref = requestId != null && requestId.matches("[a-zA-Z0-9_-]{1,64}") ? requestId : base.reference;
        return new Problem(status, base.code, message, base.waitSeconds, ref);
    }
}
