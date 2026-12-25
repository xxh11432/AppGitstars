package cn.gitstars.app.ui.detail;

import android.content.Intent;
import android.view.View;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import cn.gitstars.app.AuthFixture;
import cn.gitstars.app.IsolatedRunner.TestApp;
import cn.gitstars.app.R;
import cn.gitstars.app.data.Accounts;
import cn.gitstars.app.data.detail.DetailRepository.State;
import cn.gitstars.app.data.detail.RepoDetail;
import cn.gitstars.app.data.repo.RepoJson;
import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Problem;
import cn.gitstars.app.ui.MainActivity;
import okhttp3.Cookie;
import okhttp3.HttpUrl;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class FavoriteScreenTest {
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

    @Test public void cancelFavoriteLoginReturnsWithoutMutationAndMissingDetailClearsAction() throws Exception {
        var detail = new RepoDetail(RepoJson.parse(Json.body("id", "7", "fullName", "org/project")));
        Intent intent = new Intent(app, RepoDetailActivity.class).putExtra(RepoDetailViewModel.NAME, "org/project");
        try (var scenario = ActivityScenario.<RepoDetailActivity>launch(intent)) {
            scenario.onActivity(activity -> {
                activity.renderDetail(new State<>(detail, null));
                assertTrue(activity.findViewById(R.id.toggleFavorite).performClick());
            });
            onView(withId(R.id.guest)).perform(click());
            scenario.onActivity(activity -> {
                activity.renderDetail(new State<>(null, Problem.from(404, null, null, null)));
                View button = activity.findViewById(R.id.toggleFavorite);
                assertFalse(button.isShown());
                assertFalse(button.hasOnClickListeners());
            });
            assertEquals(0, f.server.getRequestCount());
        }
    }

    @Test public void profileRejects501AndExpirationClearsOpenEditorWithoutSaving() throws Exception {
        f.server.enqueue(AuthFixture.json(200, JsonParser.parseString("""
                {"items":[{"id":91,"repo":{"id":7,"fullName":"org/project"},"note":"fixture"}],
                 "page":1,"size":20,"total":1}
                """).getAsJsonObject()));
        CountDownLatch loaded = new CountDownLatch(1);
        try (var scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                Api api = new Api(f.origin());
                HttpUrl origin = HttpUrl.get(f.origin().toString());
                api.cookies().saveFromResponse(origin, Collections.singletonList(
                        Cookie.parse(origin, AuthFixture.sessionCookie(f.session))));
                assertTrue(app.isolated.accept(0, api, Json.body("id", "73", "nickname", "fixture")));
                app.isolated.favoriteChanges().observe(activity, store -> {
                    if (store.page() == 1) loaded.countDown();
                });
            });
            onView(withId(R.id.profile)).perform(click());
            scenario.onActivity(activity -> activity.findViewById(R.id.refreshFavorites).performClick());
            assertTrue(loaded.await(5, TimeUnit.SECONDS));
            scenario.onActivity(activity -> {
                TextView note = activity.findViewById(R.id.favoriteNote);
                assertTrue("fixture".contentEquals(note.getText()));
                activity.findViewById(R.id.editFavorite).performClick();
            });
            onView(withId(R.id.noteInput)).inRoot(isDialog()).check((view, error) -> {
                if (error != null) throw error;
                EditText input = (EditText) view;
                assertFalse(input.isSaveEnabled());
                View save = view.getRootView().findViewById(android.R.id.button1);
                input.setText(new String(new char[500]).replace('\0', 'a'));
                assertTrue(save.isEnabled());
                input.append("a");
                assertFalse(save.isEnabled());
            });
            scenario.onActivity(activity -> {
                app.isolated.expired(app.isolated.api(), Problem.from(401, null, null, null));
                assertNull(activity.findViewById(R.id.favoriteNote));
                assertTrue(activity.findViewById(R.id.login).isShown());
            });
            onView(withId(R.id.noteInput)).check(doesNotExist());
            assertEquals(1, f.server.getRequestCount());
        }
    }
}
