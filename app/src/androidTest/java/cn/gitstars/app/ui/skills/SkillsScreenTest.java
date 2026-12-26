package cn.gitstars.app.ui.skills;

import android.content.Context;

import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.net.InetAddress;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import cn.gitstars.app.IsolatedRunner.TestApp;
import cn.gitstars.app.R;
import cn.gitstars.app.data.skills.SkillBookmarks;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.pressBack;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.*;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.RootMatchers.withDecorView;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.containsString;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class SkillsScreenTest {
    private final TestApp app = ApplicationProvider.getApplicationContext();
    private final MockWebServer server = new MockWebServer();
    private static final String ITEM = """
            {"id":12,"fullName":"sample/assistant","description":"Claude tools",
             "poolType":"skill","skillKind":"skill_pack","stars":110,
             "topics":["codex"],"localSignals":{"hasTests":true}}
            """;

    @Before public void setup() throws Exception {
        server.start(InetAddress.getByName("127.0.0.1"), 0);
        app.explorePort = server.getPort();
        app.getSharedPreferences(SkillBookmarks.FILE, Context.MODE_PRIVATE).edit().clear().apply();
    }

    @After public void close() throws Exception {
        app.explorePort = 0;
        app.getSharedPreferences(SkillBookmarks.FILE, Context.MODE_PRIVATE).edit().clear().apply();
        server.shutdown();
    }

    private void enqueue(String items, int total) {
        server.enqueue(new MockResponse().setHeader("Content-Type", "application/json")
                .setBody("{\"page\":1,\"size\":20,\"total\":" + total + ",\"items\":[" + items + "]}"));
    }

    private void awaitPage(ActivityScenario<SkillsActivity> scenario, String keyword) throws Exception {
        var request = server.takeRequest(8, TimeUnit.SECONDS);
        assertNotNull(request);
        assertNull(request.getHeader("Cookie"));
        assertEquals("/api/repos", request.getRequestUrl().encodedPath());
        assertEquals("skill", request.getRequestUrl().queryParameter("pool"));
        assertEquals(keyword, request.getRequestUrl().queryParameter("q"));
        var ready = new CountDownLatch(1);
        scenario.onActivity(a -> new ViewModelProvider(a).get(SkillsViewModel.class).results.observe(a, state -> {
            if (!state.loading() && state.error().isEmpty()) ready.countDown();
        }));
        assertTrue(ready.await(8, TimeUnit.SECONDS));
    }

    @Test public void publicQueryHostFilterSheetAndLocalSnapshot() throws Exception {
        enqueue("{\"id\":1,\"fullName\":\"other/tool\",\"description\":\"Gemini\"}," + ITEM, 2);
        enqueue(ITEM, 1);
        try (var scenario = ActivityScenario.launch(SkillsActivity.class)) {
            awaitPage(scenario, null);
            onView(withText("other/tool")).check(matches(isDisplayed()));
            onView(withText("Claude")).perform(click());
            onView(withText("other/tool")).check(doesNotExist());
            onView(withText("sample/assistant")).check(matches(isDisplayed()));
            onView(withId(R.id.search)).perform(replaceText("assistant"), closeSoftKeyboard());
            awaitPage(scenario, "assistant");
            onView(withId(R.id.featured)).check(matches(isDisplayed()));
            onView(withId(R.id.openSkill)).perform(click());
            onView(withId(R.id.hostText)).inRoot(isDialog()).check(matches(withText(containsString("Claude、Codex"))));
            onView(withId(R.id.command)).inRoot(isDialog()).check(matches(withText("git clone https://github.com/sample/assistant.git")));
            onView(withId(R.id.saveSkill)).inRoot(isDialog()).perform(click()).check(matches(withText(R.string.skill_saved)));
            assertEquals(1, new SkillBookmarks(app).count());
            pressBack();
            // The departing modal can still intercept taps after the list regains focus.
            InstrumentationRegistry.getInstrumentation().getUiAutomation().waitForIdle(500, 5000);
            onView(withId(R.id.savedOnly)).inRoot(withDecorView(hasDescendant(withId(R.id.results))))
                    .perform(click()).check(matches(isChecked()));
            onView(withText("sample/assistant")).check(matches(isDisplayed()));
            onView(withId(R.id.save)).perform(click());
            assertEquals(0, new SkillBookmarks(app).count());
            onView(withText(R.string.skill_empty)).check(matches(isDisplayed()));
            assertEquals(2, server.getRequestCount());
        }
    }
}
