package cn.gitstars.app.ui.chat;

import android.widget.EditText;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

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
import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.ui.MainActivity;
import okhttp3.Cookie;
import okhttp3.HttpUrl;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.RecordedRequest;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ChatScreenTest {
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

    private void signIn(String id) {
        Api api = new Api(f.origin());
        HttpUrl origin = HttpUrl.get(f.origin().toString());
        api.cookies().saveFromResponse(origin, Collections.singletonList(
                Cookie.parse(origin, AuthFixture.sessionCookie(AuthFixture.random()))));
        assertTrue(app.isolated.accept(app.isolated.state().generation(), api, Json.body("id", id)));
    }

    @Test public void guestCanReturnFromLoginWithoutChatRequest() {
        try (var scenario = ActivityScenario.launch(MainActivity.class)) {
            onView(withId(R.id.assistant)).perform(click());
            onView(withId(R.id.chatLogin)).perform(click());
            onView(withId(R.id.guest)).perform(click());
            scenario.onActivity(a -> assertFalse(a.findViewById(R.id.composer).isShown()));
            assertEquals(0, f.server.getRequestCount());
        }
    }

    @Test public void recreationAndTabSwitchRetainOneRequestAndAccountSwitchWipesIt() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        f.server.setDispatcher(new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest request) throws InterruptedException {
                if ("/api/quota".equals(request.getPath())) return AuthFixture.json(200, Json.body());
                if (!release.await(20, TimeUnit.SECONDS)) return new MockResponse().setResponseCode(504);
                return new MockResponse().setHeader("Content-Type", "text/event-stream")
                        .setBody("event: delta\ndata: {\"text\":\"sample\"}\n\nevent: done\ndata: {}\n\n");
            }
        });
        try (var scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> signIn("73"));
            onView(withId(R.id.assistant)).perform(click());
            scenario.onActivity(a -> {
                EditText input = a.findViewById(R.id.question);
                input.setText("question");
                a.findViewById(R.id.send).performClick();
                input.setText("draft");
            });
            assertEquals("/ai/chat/stream", f.server.takeRequest(5, TimeUnit.SECONDS).getPath());
            scenario.recreate();
            onView(withId(R.id.profile)).perform(click());
            onView(withId(R.id.assistant)).perform(click());
            scenario.onActivity(a -> {
                RecyclerView list = a.findViewById(R.id.messages);
                assertEquals(1, list.getAdapter().getItemCount());
                assertEquals(a.getString(R.string.chat_stop), ((TextView) a.findViewById(R.id.send)).getText().toString());
                assertTrue("draft".contentEquals(((EditText) a.findViewById(R.id.question)).getText()));
            });
            assertEquals(1, f.server.getRequestCount());
            release.countDown();
            assertEquals("/api/quota", f.server.takeRequest(5, TimeUnit.SECONDS).getPath());
            scenario.onActivity(a -> {
                app.isolated.clear("");
                signIn("74");
                RecyclerView list = a.findViewById(R.id.messages);
                assertEquals(0, list.getAdapter().getItemCount());
                assertEquals(0, ((EditText) a.findViewById(R.id.question)).length());
            });
        } finally { release.countDown(); }
    }
}
