package cn.gitstars.app;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.InetAddress;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.SessionVault;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import static org.junit.Assert.*;

/** Local only. Never include generated values in assertion output. */
public final class AuthFixture implements AutoCloseable {
    public final MockWebServer server = new MockWebServer();
    public final String session = random(), token = random(), rotated = random(), next = random();
    public final String challenge = random(), ticket = random(), state = random(), clientId = random(), pkce = random();
    public final String email = "dev+" + digits(9) + "@example.org", code = "0" + digits(5);

    public AuthFixture() throws IOException {
        server.start(InetAddress.getByName("127.0.0.1"), 0);
    }

    public java.net.URI origin() { return java.net.URI.create("http://127.0.0.1:" + server.getPort() + "/"); }

    public static String random() {
        return UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().substring(0, 11);
    }

    public static String digits(int count) {
        return String.format(Locale.ROOT, "%0" + count + "d",
                ThreadLocalRandom.current().nextInt((int) Math.pow(10, count)));
    }

    public static MockResponse json(int status, JsonObject data) {
        return new MockResponse().setResponseCode(status).setHeader("Content-Type", "application/json")
                .setBody(data.toString());
    }

    public static String sessionCookie(String value) {
        return "GS_SESSION=" + value + "; HttpOnly; Path=/; SameSite=Lax";
    }

    public static MockResponse csrf(String value) {
        return json(200, Json.body("token", value))
                .addHeader("Set-Cookie", "XSRF-TOKEN=" + value + "; Path=/api");
    }

    public void anonymous() {
        server.enqueue(csrf(token).addHeader("Set-Cookie", sessionCookie(session)));
    }

    public MockResponse sent(String id) {
        JsonObject data = Json.body("challengeId", id);
        data.addProperty("expiresIn", 79);
        data.addProperty("retryAfter", 17);
        return json(202, data);
    }

    public void github(String redirect, String nonce) {
        server.enqueue(json(200, Json.body("state", nonce, "clientId", clientId, "expiresIn", "120",
                "codeChallenge", pkce, "redirectUri", redirect)));
    }

    public void newIdentity() {
        server.enqueue(json(200, Json.body("status", "registration_required", "registrationTicket", ticket)));
    }

    public void authenticated(boolean register) {
        server.enqueue(json(register ? 201 : 200, Json.body("status", "authenticated"))
                .addHeader("Set-Cookie", sessionCookie(rotated))
                .addHeader("Set-Cookie", "XSRF-TOKEN=; Path=/api; Max-Age=0"));
        server.enqueue(csrf(next));
        server.enqueue(json(200, Json.body("id", "73")));
    }

    public RecordedRequest take(String path) throws InterruptedException {
        RecordedRequest request = server.takeRequest(4, TimeUnit.SECONDS);
        assertNotNull(request);
        assertEquals("/api/auth/" + path, request.getPath());
        assertEquals(path.equals("csrf") || path.equals("me") ? "GET" : "POST", request.getMethod());
        return request;
    }

    public JsonObject post(String path) throws InterruptedException {
        RecordedRequest request = take(path);
        assertTrue(token.equals(request.getHeader("X-XSRF-TOKEN")));
        String cookies = request.getHeader("Cookie");
        assertTrue(cookies != null && cookies.contains("GS_SESSION=" + session)
                && cookies.contains("XSRF-TOKEN=" + token));
        return JsonParser.parseString(request.getBody().readUtf8()).getAsJsonObject();
    }

    public void confirmed() throws InterruptedException {
        String refresh = take("csrf").getHeader("Cookie");
        assertTrue(refresh != null && refresh.equals("GS_SESSION=" + rotated));
        String check = take("me").getHeader("Cookie");
        assertTrue(check != null && check.contains("GS_SESSION=" + rotated) && check.contains("XSRF-TOKEN=" + next));
    }

    public static final class Memory implements SessionVault {
        public volatile String data;
        public String load() { return data; }
        public void save(String value) { data = value; }
        public void clear() { data = null; }
    }

    @Override public void close() throws IOException { server.shutdown(); }
}
