package cn.gitstars.app.ui.compare;

import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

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
import cn.gitstars.app.ui.MainActivity;
import okhttp3.Cookie;
import okhttp3.HttpUrl;
import okhttp3.mockwebserver.MockResponse;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class CompareScreenTest {
    private final TestApp app = ApplicationProvider.getApplicationContext();
    private AuthFixture fixture;

    @Before public void setup() throws IOException {
        fixture = new AuthFixture();
        app.isolated = new Accounts(fixture.origin(), new AuthFixture.Memory());
    }

    @After public void close() throws IOException {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            app.isolated.clear("");
            app.isolated = null;
        });
        fixture.close();
    }

    private void signIn(String id) {
        var api = new Api(fixture.origin());
        var origin = HttpUrl.get(fixture.origin().toString());
        api.cookies().saveFromResponse(origin, Collections.singletonList(
                Cookie.parse(origin, AuthFixture.sessionCookie(AuthFixture.random()))));
        assertTrue(app.isolated.accept(app.isolated.state().generation(), api, Json.body("id", id)));
    }

    private static void openCompare(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(a -> a.openTab(R.id.compare));
        onView(withId(R.id.compareBack)).check(matches(isDisplayed()));
    }

    private void select(MainActivity activity) {
        EditText input = activity.findViewById(R.id.compareInput);
        assertFalse(input.isSaveEnabled());
        input.setText("sample");
        app.isolated.basket().add(1, "one/a");
        assertFalse(activity.findViewById(R.id.compareSend).isEnabled());
        app.isolated.basket().add(2, "two/b");
        assertTrue(activity.findViewById(R.id.compareSend).isEnabled());
    }

    @Test public void guestLoginDoesNotSubmitAndOnlySelectionSurvivesSignIn() {
        try (var scenario = ActivityScenario.launch(MainActivity.class)) {
            openCompare(scenario);
            scenario.onActivity(a -> {
                select(a);
                a.findViewById(R.id.compareSend).performClick();
            });
            onView(withId(R.id.guest)).perform(click());
            scenario.onActivity(a -> {
                signIn("73");
                assertEquals(0, ((EditText) a.findViewById(R.id.compareInput)).length());
                assertEquals(2, ((ViewGroup) a.findViewById(R.id.basketRows)).getChildCount());
                assertFalse(a.findViewById(R.id.compareSend).isEnabled());
                a.findViewById(R.id.basketClear).performClick();
            });
            onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
            scenario.onActivity(a -> assertTrue(app.isolated.basket().ready()));
            assertEquals(0, fixture.server.getRequestCount());
        }
    }

    @Test public void cachedPartialResultSurvivesRotationAndSwitchWipesInputAndMatrix() throws Exception {
        fixture.server.enqueue(new MockResponse().setHeader("Content-Type", "text/event-stream").setBody("""
                event: plan
                data: {"schemaVersion":"v1","cached":true,"dimensions":[{"key":"deploy","label":"部署"}],"repos":[{"fullName":"one/a"},{"fullName":"two/b"}]}

                event: cell
                data: {"dimensionKey":"deploy","repoKey":"one/a","value":"sample","evidence":[{"snippet":"excerpt"}]}

                event: verdict
                data: {"recommended":[],"caveats":["check"]}

                event: done
                data: {"comparisonId":null,"cached":true}

                """));
        fixture.server.enqueue(AuthFixture.json(200, JsonParser.parseString("""
                {"chat":{"used":1,"limit":5},"compare":{"used":3,"limit":3},"resetAt":"2026-12-26T00:00:00+08:00"}
                """).getAsJsonObject()));
        try (var scenario = ActivityScenario.launch(MainActivity.class)) {
            openCompare(scenario);
            scenario.onActivity(a -> {
                signIn("73");
                select(a);
                a.findViewById(R.id.compareSend).performClick();
            });
            assertEquals("/ai/compare", fixture.server.takeRequest(5, TimeUnit.SECONDS).getPath());
            assertEquals("/api/quota", fixture.server.takeRequest(5, TimeUnit.SECONDS).getPath());
            scenario.recreate();
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                TextView status = a.findViewById(R.id.compareStatus);
                assertTrue(status.getText().toString().contains(a.getString(R.string.compare_unsaved)));
                assertFalse(a.findViewById(R.id.compareSavedDetail).isShown());
                TextView verdict = a.findViewById(R.id.compareVerdict);
                assertTrue(verdict.getText().toString().contains("check"));
                ViewGroup columns = a.findViewById(R.id.columns);
                assertEquals(2, columns.getChildCount());
                TextView missing = columns.getChildAt(1).findViewById(R.id.value);
                assertEquals(a.getString(R.string.match_missing), missing.getText().toString());
                columns.getChildAt(0).findViewById(R.id.expand).performClick();
                assertTrue(a.findViewById(R.id.matchSnippet).isShown());
                a.findViewById(R.id.compareExpand).performClick();
                assertTrue(a.findViewById(R.id.matchSnippet).isShown());
                a.findViewById(R.id.compareExpand).performClick();
                assertFalse(a.findViewById(R.id.evidence).isShown());
                a.findViewById(R.id.compareDiff).performClick();
                assertTrue(columns.isShown()); // Incomplete cells are never considered equal.
                assertEquals("暂无完整的五维对比数据", a.findViewById(R.id.radar).getContentDescription());
                app.isolated.clear("");
                signIn("74");
                assertEquals(0, ((EditText) a.findViewById(R.id.compareInput)).length());
                assertEquals(0, ((ViewGroup) a.findViewById(R.id.compareMatrix)).getChildCount());
                assertEquals(0, verdict.length());
                assertTrue(app.isolated.basket().snapshot().isEmpty());
            });
            assertEquals(2, fixture.server.getRequestCount());
        }
    }
}
