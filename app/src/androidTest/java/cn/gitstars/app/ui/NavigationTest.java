package cn.gitstars.app.ui;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.navigation.fragment.NavHostFragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.bottomnavigation.BottomNavigationView;

import org.junit.Test;
import org.junit.runner.RunWith;

import cn.gitstars.app.R;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class NavigationTest {
    @Test public void allRootsSurviveRecreationAndNightMode() {
        int[] tabs = {R.id.discover, R.id.explore, R.id.assistant, R.id.compare, R.id.profile};
        int[] pages = {R.id.discover_home, R.id.explore_home, R.id.assistant_home,
                R.id.compare_home, R.id.profile_home};
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            for (int i = 0; i < tabs.length; i++) {
                onView(withId(tabs[i])).perform(click());
                checkPage(scenario, tabs[i], pages[i]);
            }
            scenario.recreate();
            checkPage(scenario, R.id.profile, R.id.profile_home);
            for (int mode : new int[]{AppCompatDelegate.MODE_NIGHT_YES, AppCompatDelegate.MODE_NIGHT_NO}) {
                scenario.onActivity(activity -> activity.getDelegate().setLocalNightMode(mode));
                checkPage(scenario, R.id.profile, R.id.profile_home);
                onView(withId(R.id.discover)).perform(click());
                checkPage(scenario, R.id.discover, R.id.discover_home);
                onView(withId(R.id.profile)).perform(click());
            }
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
