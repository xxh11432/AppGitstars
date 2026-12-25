package cn.gitstars.app.ui.login;

import android.app.Activity;
import android.content.ComponentName;
import android.content.pm.ActivityInfo;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import cn.gitstars.app.AuthFixture;
import cn.gitstars.app.IsolatedRunner.TestApp;
import cn.gitstars.app.R;
import cn.gitstars.app.data.Accounts;
import cn.gitstars.app.ui.MainActivity;
import cn.gitstars.app.wxapi.CallbackActivity;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class LoginScreenTest {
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

    private static void resumed(Predicate<Activity> check) {
        long until = SystemClock.elapsedRealtime() + 8000;
        AtomicBoolean ok = new AtomicBoolean();
        do {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
                for (Activity a : ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)) {
                    if (check.test(a)) ok.set(true);
                }
            });
            if (ok.get()) return;
            SystemClock.sleep(40);
        } while (SystemClock.elapsedRealtime() < until);
        fail("Login screen did not reach expected state");
    }

    private static boolean onProfile(Activity a) {
        return a instanceof MainActivity && a.findViewById(R.id.accountTitle) != null;
    }

    @Test public void guestReturnsToProfileWithoutNetwork() {
        try (var scenario = ActivityScenario.launch(MainActivity.class)) {
            onView(withId(R.id.profile)).perform(click());
            onView(withId(R.id.login)).perform(click());
            onView(withId(R.id.guest)).perform(click());
            resumed(a -> onProfile(a) && a.findViewById(R.id.login).isShown());
            assertEquals(0, f.server.getRequestCount());
        }
    }

    @Test public void successfulLoginReturnsToProfileAndLogoutClearsIt() {
        f.anonymous();
        f.server.enqueue(f.sent(f.challenge));
        f.authenticated(false);
        f.server.enqueue(AuthFixture.csrf(f.next));
        f.server.enqueue(AuthFixture.json(200, cn.gitstars.app.network.Json.body("code", "ok")));
        try (var scenario = ActivityScenario.launch(MainActivity.class)) {
            onView(withId(R.id.profile)).perform(click());
            onView(withId(R.id.login)).perform(click());
            resumed(a -> {
                if (!(a instanceof LoginActivity)) return false;
                a.findViewById(R.id.consent).performClick();
                ((EditText) a.findViewById(R.id.phone)).setText(f.phone);
                assertTrue(a.findViewById(R.id.send).isEnabled());
                a.findViewById(R.id.send).performClick();
                return true;
            });
            resumed(a -> {
                if (!(a instanceof LoginActivity) || !a.findViewById(R.id.code).isEnabled()) return false;
                ((EditText) a.findViewById(R.id.code)).setText(f.code);
                assertTrue(a.findViewById(R.id.primary).isEnabled());
                a.findViewById(R.id.primary).performClick();
                return true;
            });
            resumed(a -> onProfile(a) && a.findViewById(R.id.logout).isShown());
            assertEquals(73, app.isolated.state().id());
            onView(withId(R.id.logout)).perform(click());
            resumed(a -> onProfile(a) && a.findViewById(R.id.login).isShown());
            assertFalse(app.isolated.state().signedIn());
        }
    }

    @Test public void rotationRetainsOnlyInMemoryAndNightModeKeepsTouchTargets() {
        try (var scenario = ActivityScenario.launch(LoginActivity.class)) {
            scenario.onActivity(a -> {
                assertTrue((a.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) != 0);
                ((EditText) a.findViewById(R.id.phone)).setText(f.phone);
                ((EditText) a.findViewById(R.id.code)).setText(f.code);
            });
            scenario.recreate();
            for (int mode : new int[]{AppCompatDelegate.MODE_NIGHT_YES, AppCompatDelegate.MODE_NIGHT_NO}) {
                scenario.onActivity(a -> a.getDelegate().setLocalNightMode(mode));
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                scenario.onActivity(a -> {
                    for (int id : new int[]{R.id.phone, R.id.code, R.id.pairing, R.id.proof}) {
                        assertFalse(a.findViewById(id).isSaveEnabled());
                    }
                    assertTrue(f.code.contentEquals(((EditText) a.findViewById(R.id.code)).getText()));
                    float minimum = 48 * a.getResources().getDisplayMetrics().density;
                    for (int id : new int[]{R.id.phone, R.id.code, R.id.send, R.id.primary, R.id.wechat,
                            R.id.guest, R.id.link, R.id.consent, R.id.terms, R.id.privacy}) {
                        View v = a.findViewById(id);
                        assertTrue(v.getHeight() >= minimum && v.getWidth() >= minimum);
                    }
                    ((EditText) a.findViewById(R.id.phone)).setText("");
                    assertTrue(((EditText) a.findViewById(R.id.code)).length() == 0);
                    ((EditText) a.findViewById(R.id.phone)).setText(f.phone);
                    ((EditText) a.findViewById(R.id.code)).setText(f.code);
                });
            }
        }
    }

    @Test public void onlySdkAliasIsExportedForAuth() throws Exception {
        var pm = app.getPackageManager();
        ComponentName alias = new ComponentName(app, app.getPackageName() + ".wxapi.WXEntryActivity");
        ActivityInfo info = pm.getActivityInfo(alias, 0);
        assertTrue(info.exported);
        assertEquals(CallbackActivity.class.getName(), info.targetActivity);
        assertFalse(pm.getActivityInfo(new ComponentName(app, CallbackActivity.class), 0).exported);
        assertFalse(pm.getActivityInfo(new ComponentName(app, LoginActivity.class), 0).exported);
    }
}
