package cn.gitstars.app.ui.history;

import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.TextView;

import androidx.lifecycle.ViewModelProvider;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import cn.gitstars.app.AuthFixture;
import cn.gitstars.app.IsolatedRunner.TestApp;
import cn.gitstars.app.R;
import cn.gitstars.app.data.Accounts;
import cn.gitstars.app.data.history.AccountDeletion.Phase;
import cn.gitstars.app.data.history.HistoryApi.Kind;
import cn.gitstars.app.data.history.HistoryRepository;
import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Problem;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.SocketPolicy;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.RootMatchers.withDecorView;
import static androidx.test.espresso.matcher.ViewMatchers.hasDescendant;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class HistoryScreenTest {
    private final TestApp app = ApplicationProvider.getApplicationContext();
    private final AuthFixture.Memory vault = new AuthFixture.Memory();
    private AuthFixture f;

    @Before public void setup() throws IOException {
        f = new AuthFixture();
        app.isolated = new Accounts(f.origin(), vault);
    }

    @After public void close() throws IOException {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            app.isolated.clear("");
            app.isolated = null;
        });
        f.close();
    }

    private void enqueue(String json) {
        f.server.enqueue(AuthFixture.json(200, JsonParser.parseString(json).getAsJsonObject()));
    }

    private void signIn() throws Exception {
        Api api = new Api(f.origin());
        f.anonymous();
        api.csrf();
        f.take("csrf");
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() ->
                assertTrue(app.isolated.accept(0, api, Json.body("id", "73"))));
        enqueue("""
                {"page":1,"size":20,"total":1,"items":[{"id":1,"title":"计划","rawText":"测试"}]}
                """);
    }

    private static void await(ActivityScenario<HistoryActivity> screen, Predicate<HistoryRepository> done)
            throws InterruptedException {
        CountDownLatch loaded = new CountDownLatch(1);
        screen.onActivity(activity -> new ViewModelProvider(activity).get(HistoryViewModel.class)
                .session.changes.observe(activity, store -> {
                    if (!store.busy() && done.test(store)) loaded.countDown();
                }));
        assertTrue(loaded.await(5, TimeUnit.SECONDS));
    }

    private static void showConfirmation(ActivityScenario<HistoryActivity> screen) throws Exception {
        await(screen, store -> store.page() != null);
        screen.onActivity(activity -> {
            activity.findViewById(R.id.manage).performClick();
            activity.findViewById(R.id.deleteAccount).performClick();
        });
        onView(withId(R.id.confirmation)).inRoot(isDialog()).check((view, error) -> {
            if (error != null) throw error;
            EditText input = (EditText) view;
            View submit = view.getRootView().findViewById(android.R.id.button1);
            assertFalse(input.isSaveEnabled());
            assertEquals(0, input.length());
            assertFalse(submit.isEnabled());
            input.setText("删除 ");
            assertFalse(submit.isEnabled());
            input.setText("删除");
            assertTrue(submit.isEnabled());
        });
    }

    @Test public void guestCanCancelLoginWithoutRequest() {
        try (var screen = ActivityScenario.launch(HistoryActivity.class)) {
            screen.onActivity(activity -> {
                assertFalse(activity.findViewById(R.id.list).isShown());
                assertFalse(activity.findViewById(R.id.manage).isShown());
                assertTrue((activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) != 0);
            });
            onView(withId(R.id.login)).perform(click());
            // During the activity transition the old secure window can still be in the root list.
            onView(withId(R.id.guest)).inRoot(withDecorView(hasDescendant(withId(R.id.guest)))).perform(click());
            assertEquals(0, f.server.getRequestCount());
        }
    }

    @Test public void cancelDoesNotDeleteAndExpiryClearsDraftAndRowsImmediately() throws Exception {
        signIn();
        try (var screen = ActivityScenario.launch(HistoryActivity.class)) {
            showConfirmation(screen);
            onView(withId(android.R.id.button2)).perform(click());
            assertEquals(2, f.server.getRequestCount());
            screen.onActivity(activity -> activity.findViewById(R.id.back).performClick());
            showConfirmation(screen);
            screen.onActivity(activity -> {
                app.isolated.expired(app.isolated.api(), Problem.from(401, null, null, null));
                assertTrue(activity.findViewById(R.id.login).isShown());
                assertEquals(0, ((ViewGroup) activity.findViewById(R.id.rows)).getChildCount());
                assertEquals(0, ((TextView) activity.findViewById(R.id.body)).length());
            });
            onView(withId(R.id.confirmation)).check(doesNotExist());
            assertEquals(2, f.server.getRequestCount());
        }
    }

    @Test public void confirmedDeletionErasesSessionAndReturnsGuest() throws Exception {
        signIn();
        try (var screen = ActivityScenario.launch(HistoryActivity.class)) {
            showConfirmation(screen);
            enqueue("{\"ok\":true}");
            onView(withId(android.R.id.button1)).perform(click());
            await(screen, store -> !app.isolated.state().signedIn());
            screen.onActivity(activity -> {
                assertTrue(activity.findViewById(R.id.login).isShown());
                assertNull(app.isolated.api());
                assertNull(vault.data);
            });
            assertEquals(3, f.server.getRequestCount());
        }
    }

    @Test public void logoutWhileDetailIsInFlightClearsRowsBeforeServerRevocation() throws Exception {
        signIn();
        try (var screen = ActivityScenario.launch(HistoryActivity.class)) {
            await(screen, store -> store.page() != null);
            assertNotNull(f.server.takeRequest(3, TimeUnit.SECONDS));
            f.server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE));
            screen.onActivity(activity -> ((ViewGroup) activity.findViewById(R.id.rows)).getChildAt(0).performClick());
            var detail = f.server.takeRequest(3, TimeUnit.SECONDS);
            assertNotNull(detail);
            assertEquals("/api/ideas/1", detail.getPath());
            f.server.enqueue(AuthFixture.csrf(f.next));
            enqueue("{\"ok\":true}");
            screen.onActivity(activity -> {
                activity.findViewById(R.id.manage).performClick();
                activity.findViewById(R.id.logout).performClick();
                assertNull(app.isolated.api());
                assertNull(vault.data);
                assertTrue(activity.findViewById(R.id.login).isShown());
                assertEquals(0, ((ViewGroup) activity.findViewById(R.id.rows)).getChildCount());
            });
            f.take("csrf");
            f.take("logout");
        }
    }

    @Test public void ambiguousDeletionSurvivesClosingScreenUntilManualVerification() throws Exception {
        signIn();
        try (var screen = ActivityScenario.launch(HistoryActivity.class)) {
            showConfirmation(screen);
            f.server.enqueue(AuthFixture.json(502, new JsonObject()));
            onView(withId(android.R.id.button1)).perform(click());
            await(screen, store -> store.deletion().phase() == Phase.PENDING);
        }
        try (var screen = ActivityScenario.launch(HistoryActivity.class)) {
            assertEquals(3, f.server.getRequestCount());
            f.server.enqueue(AuthFixture.json(401, new JsonObject()));
            screen.onActivity(activity -> {
                assertFalse(activity.findViewById(R.id.deleteAccount).isShown());
                assertTrue(activity.findViewById(R.id.verify).isShown());
                activity.findViewById(R.id.verify).performClick();
            });
            await(screen, store -> !app.isolated.state().signedIn());
            assertEquals(4, f.server.getRequestCount());
        }
    }

    @Test public void cancellingBothSharingDialogsMakesNoRequestAndExpiryRemovesControls() throws Exception {
        signIn();
        try (var screen = ActivityScenario.launch(HistoryActivity.class)) {
            await(screen, store -> store.page() != null);
            enqueue("""
                    {"page":1,"size":20,"total":1,"items":[{"id":13,"repoKeys":["one/a","two/b"],"shared":true}]}
                    """);
            screen.onActivity(activity -> activity.findViewById(R.id.comparisons).performClick());
            await(screen, store -> store.kind() == Kind.COMPARISONS && store.page() != null);
            JsonObject saved = JsonParser.parseString("""
                    {"id":13,"schemaVersion":"v1","repoKeys":["one/a","two/b"],
                     "result":{"verdict":{"recommended":["one/a"]}}}
                    """).getAsJsonObject();
            saved.addProperty("shareToken", f.ticket.substring(0, 32));
            f.server.enqueue(AuthFixture.json(200, saved));
            screen.onActivity(activity -> ((ViewGroup) activity.findViewById(R.id.rows)).getChildAt(0).performClick());
            await(screen, HistoryRepository::shared);
            screen.recreate();
            for (int id : new int[] {R.id.createShare, R.id.copyShare, R.id.revokeShare}) {
                screen.onActivity(activity -> {
                    View button = activity.findViewById(id);
                    assertTrue(button.isShown());
                    assertTrue(button.getHeight() >= 48 * activity.getResources().getDisplayMetrics().density);
                    button.performClick();
                });
                // Confirm and cancel move vertically together during the sheet's entrance.
                // Wait for stable screen coordinates before injecting a physical tap.
                var ui = InstrumentationRegistry.getInstrumentation().getUiAutomation();
                ui.waitForIdle(500, 5000);
                assertEquals(4, f.server.getRequestCount());
                onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
                ui.waitForIdle(500, 5000);
                assertEquals(4, f.server.getRequestCount());
            }
            screen.onActivity(activity -> {
                app.isolated.expired(app.isolated.api(), Problem.from(401, null, null, null));
                assertFalse(activity.findViewById(R.id.sharing).isShown());
                assertEquals(0, ((TextView) activity.findViewById(R.id.body)).length());
            });
        }
    }

    @Test public void cancellingConversationDeletionLeavesDetailAndMakesNoWrite() throws Exception {
        signIn();
        try (var screen = ActivityScenario.launch(HistoryActivity.class)) {
            await(screen, store -> store.page() != null);
            enqueue("""
                    {"page":1,"size":20,"total":1,"items":[{"id":2,"title":"会话","messageCount":1}]}
                    """);
            screen.onActivity(activity -> activity.findViewById(R.id.conversations).performClick());
            await(screen, store -> store.kind() == Kind.CONVERSATIONS && store.page() != null);
            enqueue("""
                    {"conversation":{"id":2,"title":"会话"},"messages":[{"role":"user","content":"示例"}]}
                    """);
            screen.onActivity(activity -> ((ViewGroup) activity.findViewById(R.id.rows)).getChildAt(0).performClick());
            await(screen, store -> store.detail() != null);
            screen.onActivity(activity -> activity.findViewById(R.id.remove).performClick());
            onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
            assertEquals(4, f.server.getRequestCount());
            screen.onActivity(activity -> assertTrue(activity.findViewById(R.id.detail).isShown()));
        }
    }
}
