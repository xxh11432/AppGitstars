package cn.gitstars.app.ui.match;

import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

import cn.gitstars.app.AuthFixture;
import cn.gitstars.app.IsolatedRunner.TestApp;
import cn.gitstars.app.R;
import cn.gitstars.app.data.Accounts;
import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Json;
import okhttp3.Cookie;
import okhttp3.HttpUrl;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.SocketPolicy;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class MatchScreenTest {
    private final TestApp app = ApplicationProvider.getApplicationContext();
    private AuthFixture f;

    @Before public void setup() throws IOException {
        f = new AuthFixture();
        app.isolated = new Accounts(f.origin(), new AuthFixture.Memory());
    }

    @After public void close() throws IOException {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            app.isolated.clear("");
            app.isolated = null;
        });
        f.close();
    }

    private static JsonObject quota() {
        return JsonParser.parseString("""
                {"chat":{"used":5,"limit":5},"compare":{"used":1,"limit":3},"resetAt":"2026-12-26T00:00:00+08:00"}
                """).getAsJsonObject();
    }

    private void signIn(String id) {
        Api api = new Api(f.origin());
        HttpUrl origin = HttpUrl.get(f.origin().toString());
        api.cookies().saveFromResponse(origin, Collections.singletonList(
                Cookie.parse(origin, AuthFixture.sessionCookie(f.session))));
        var me = Json.body("id", id);
        me.add("quota", quota());
        assertTrue(app.isolated.accept(app.isolated.state().generation(), api, me));
    }

    private void expect(String path) throws InterruptedException {
        var request = f.server.takeRequest(5, TimeUnit.SECONDS);
        assertNotNull(request);
        assertEquals(path, request.getPath());
    }

    private void submit(MatchActivity activity) {
        signIn("73");
        EditText field = activity.findViewById(R.id.matchInput);
        assertFalse(field.isSaveEnabled());
        field.setText("sample");
        assertTrue(activity.findViewById(R.id.matchSend).isEnabled());
        activity.findViewById(R.id.matchSend).performClick();
    }

    private static String text(View view, int id) {
        return ((TextView) view.findViewById(id)).getText().toString();
    }

    @Test public void guestMayLeaveLoginWithoutMatching() {
        try (var scenario = ActivityScenario.launch(MatchActivity.class)) {
            onView(withId(R.id.matchLogin)).perform(click());
            onView(withId(R.id.guest)).perform(click());
            scenario.onActivity(a -> assertFalse(a.findViewById(R.id.matchForm).isShown()));
            assertEquals(0, f.server.getRequestCount());
        }
    }

    @Test public void cachedAtZeroQuotaShowsUnknownAndServerOrderThenWipesOnSwitch() throws Exception {
        f.server.enqueue(new MockResponse().setHeader("Content-Type", "text/event-stream").setBody("""
                event: parsed
                data: {"requirement":{"goal":"test","must":[{"key":"a","value":true}],"should":[{"key":"b","value":"Java"}],"exclude":["paid"],"degraded":true}}

                event: candidate
                data: {"repo":{"fullName":"sample/first","id":1},"fit":0.82,"conditions":[{"key":"a","value":true,"status":"unknown"}]}

                event: candidate
                data: {"repo":{"fullName":"sample/second","id":2},"fit":0.97,"evidence":[{"section":"README","snippet":"excerpt"}]}

                event: done
                data: {"total":2,"cached":true}

                """));
        f.server.enqueue(AuthFixture.json(200, quota()));
        try (var scenario = ActivityScenario.launch(MatchActivity.class)) {
            scenario.onActivity(this::submit);
            expect("/ai/match");
            expect("/api/quota");
            scenario.recreate();
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                View root = a.findViewById(R.id.matchScroll);
                assertTrue(text(root, R.id.matchProgress).contains(a.getString(R.string.match_cached)));
                assertTrue(text(root, R.id.matchMust).contains("true"));
                assertTrue(text(root, R.id.matchShould).contains("Java"));
                assertTrue(text(root, R.id.matchExclude).contains("paid"));
                assertTrue(a.findViewById(R.id.matchDegraded).isShown());
                ViewGroup cards = a.findViewById(R.id.matchCandidates);
                assertEquals(2, cards.getChildCount());
                View first = cards.getChildAt(0), second = cards.getChildAt(1);
                assertTrue(text(first, R.id.matchRepo).contains("sample/first"));
                assertTrue(text(second, R.id.matchRepo).contains("sample/second"));
                assertEquals(a.getString(R.string.match_fit, 82), text(first, R.id.matchFit));
                assertTrue(text(first, R.id.matchChecks).contains(a.getString(R.string.match_unknown)));
                assertFalse(text(first, R.id.matchChecks).contains(a.getString(R.string.match_hit)));
                assertEquals(a.getString(R.string.match_missing), text(first, R.id.matchSnippet));
                assertTrue(text(second, R.id.matchSnippet).contains("excerpt"));
                assertTrue(first.findViewById(R.id.matchRepo).getHeight() >= 48 * a.getResources().getDisplayMetrics().density);
                app.isolated.clear("");
                signIn("74");
                assertEquals(0, cards.getChildCount());
                assertTrue(text(root, R.id.matchInput).isEmpty());
                assertTrue(text(root, R.id.matchMust).isEmpty());
            });
            assertEquals(2, f.server.getRequestCount());
        }
    }

    @Test public void quotaFailureAllowsManualRetryAndEmptyResultKeepsDraft() throws Exception {
        var error = Json.body("code", "quota_exceeded", "resetAt", "2026-12-26T00:00:00+08:00");
        error.addProperty("used", 5);
        error.addProperty("limit", 5);
        f.server.enqueue(AuthFixture.json(429, error));
        f.server.enqueue(AuthFixture.json(200, quota()).setBodyDelay(300, TimeUnit.MILLISECONDS));
        f.server.enqueue(new MockResponse().setHeader("Content-Type", "text/event-stream")
                .setBody("event: done\ndata: {\"total\":0}\n\n"));
        f.server.enqueue(AuthFixture.json(200, quota()));
        try (var scenario = ActivityScenario.launch(MatchActivity.class)) {
            scenario.onActivity(this::submit);
            expect("/ai/match");
            expect("/api/quota");
            scenario.onActivity(a -> {
                String status = text(a.findViewById(R.id.matchScroll), R.id.matchProgress);
                assertTrue(status.contains("5/5"));
                assertTrue(status.contains("2026-12-26 00:00:00+08:00"));
                a.findViewById(R.id.matchSend).performClick();
            });
            expect("/ai/match");
            expect("/api/quota");
            scenario.onActivity(a -> {
                View root = a.findViewById(R.id.matchScroll);
                assertEquals(a.getString(R.string.match_empty), text(root, R.id.matchProgress));
                assertEquals("sample", text(root, R.id.matchInput));
                assertTrue(a.findViewById(R.id.matchInput).isEnabled());
            });
            assertEquals(4, f.server.getRequestCount());
        }
    }

    @Test public void rotationDoesNotResubmitAndExplicitStopRefreshesQuota() throws Exception {
        f.server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE));
        f.server.enqueue(AuthFixture.json(200, quota()));
        try (var scenario = ActivityScenario.launch(MatchActivity.class)) {
            scenario.onActivity(this::submit);
            expect("/ai/match");
            scenario.recreate();
            scenario.onActivity(a -> a.findViewById(R.id.matchStop).performClick());
            expect("/api/quota");
            scenario.onActivity(a -> {
                View root = a.findViewById(R.id.matchScroll);
                assertEquals(a.getString(R.string.match_cancelled), text(root, R.id.matchProgress));
                assertEquals("sample", text(root, R.id.matchInput));
            });
            assertEquals(2, f.server.getRequestCount());
        }
    }
}
