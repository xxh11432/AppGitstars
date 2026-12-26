package cn.gitstars.app.ui;

import android.content.res.Configuration;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.navigation.fragment.NavHostFragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.material.bottomnavigation.BottomNavigationView;

import org.junit.Test;
import org.junit.runner.RunWith;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.R;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.pressBack;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class NavigationTest {
    @Test public void allRootsSurviveRecreationAndNightMode() {
        int[] tabs = {R.id.discover, R.id.explore, R.id.assistant, R.id.profile};
        int[] pages = {R.id.discover_home, R.id.explore_home, R.id.assistant_home,
                R.id.profile_home};
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                BottomNavigationView bar = activity.findViewById(R.id.navigation);
                assertEquals(tabs.length, bar.getMenu().size());
                assertNull(bar.getMenu().findItem(R.id.compare));
                assertFalse(activity.isCompareDockVisible());
            });
            for (int i = 0; i < tabs.length; i++) {
                onView(withId(tabs[i])).perform(click());
                checkPage(scenario, tabs[i], pages[i]);
            }
            scenario.recreate();
            checkPage(scenario, R.id.profile, R.id.profile_home);
            for (int mode : new int[]{AppCompatDelegate.MODE_NIGHT_YES, AppCompatDelegate.MODE_NIGHT_NO}) {
                scenario.onActivity(activity -> activity.getDelegate().setLocalNightMode(mode));
                onView(withId(R.id.profile)).check(matches(isDisplayed()));
                scenario.onActivity(activity -> assertEquals(mode == AppCompatDelegate.MODE_NIGHT_YES
                                ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO,
                        activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK));
                checkPage(scenario, R.id.profile, R.id.profile_home);
                scenario.onActivity(activity -> activity.openTab(R.id.compare));
                checkPage(scenario, R.id.profile, R.id.compare_home);
                onView(withId(R.id.compareBack)).perform(click());
                checkPage(scenario, R.id.profile, R.id.profile_home);
                onView(withId(R.id.discover)).perform(click());
                checkPage(scenario, R.id.discover, R.id.discover_home);
                onView(withId(R.id.profile)).perform(click());
            }
        }
    }

    @Test public void compareDockReturnsToSourceAndSupportsSwitchingTabs() {
        GitStarsApp app = ApplicationProvider.getApplicationContext();
        var basket = app.accounts().basket();
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        instrumentation.runOnMainSync(() -> basket.add(1, "one/a"));
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            onView(withId(R.id.explore)).perform(click());
            onView(withId(R.id.compareDock)).check(matches(isDisplayed())).perform(click());
            checkPage(scenario, R.id.explore, R.id.compare_home);
            scenario.onActivity(activity -> assertFalse(activity.isCompareDockVisible()));
            scenario.recreate();
            checkPage(scenario, R.id.explore, R.id.compare_home);
            pressBack();
            checkPage(scenario, R.id.explore, R.id.explore_home);
            scenario.onActivity(activity -> {
                assertTrue(activity.isCompareDockVisible());
                activity.openTab(R.id.compare);
            });
            checkPage(scenario, R.id.explore, R.id.compare_home);
            onView(withId(R.id.assistant)).perform(click());
            checkPage(scenario, R.id.assistant, R.id.assistant_home);
            scenario.onActivity(activity -> {
                assertTrue(activity.isCompareDockVisible());
                basket.clear();
                assertFalse(activity.isCompareDockVisible());
            });
        } finally {
            instrumentation.runOnMainSync(basket::clear);
        }
    }

    private static void checkPage(ActivityScenario<MainActivity> scenario, int tab, int page) {
        scenario.onActivity(activity -> {
            BottomNavigationView bar = activity.findViewById(R.id.navigation);
            assertEquals(tab, bar.getSelectedItemId());
            NavHostFragment host = (NavHostFragment) activity.getSupportFragmentManager()
                    .findFragmentById(R.id.host);
            assertNotNull(host);
            assertEquals(page, host.getNavController().getCurrentDestination().getId());
        });
    }
}
