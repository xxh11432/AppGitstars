package cn.gitstars.app.ui.explore;

import android.content.Context;
import android.content.res.Configuration;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.navigation.fragment.NavHostFragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.material.chip.ChipGroup;

import org.junit.Test;
import org.junit.runner.RunWith;

import cn.gitstars.app.R;
import cn.gitstars.app.data.explore.ExploreQuery.Filter;
import cn.gitstars.app.databinding.FragmentExploreBinding;
import cn.gitstars.app.databinding.ItemExploreControlsBinding;
import cn.gitstars.app.databinding.SheetExploreFilterBinding;
import cn.gitstars.app.ui.MainActivity;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.pressBack;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ExploreScreenTest {
    private static ExploreFragment screen(MainActivity activity) {
        NavHostFragment host = (NavHostFragment) activity.getSupportFragmentManager().findFragmentById(R.id.host);
        return (ExploreFragment) host.getChildFragmentManager().getPrimaryNavigationFragment();
    }

    private static View sheet(MainActivity activity) {
        return screen(activity).getChildFragmentManager().findFragmentByTag("filters").requireView();
    }

    @Test public void cancelledAndDismissedDraftNeverApplyButLicenseWorksWithoutMetadata() throws Exception {
        try (var scenario = ActivityScenario.launch(MainActivity.class)) {
            onView(withId(R.id.explore)).perform(click());
            for (int action : new int[]{R.id.exploreCancel, View.NO_ID, R.id.exploreApply}) {
                onView(withId(R.id.exploreFilter)).perform(click());
                onView(withId(R.id.exploreLicense)).inRoot(isDialog()).check(matches(isDisplayed()));
                scenario.onActivity(activity -> {
                    View sheet = sheet(activity);
                    EditText license = sheet.findViewById(R.id.exploreLicense);
                    assertEquals(0, license.length());
                    license.setText("MIT");
                    assertTrue(ExploreViewModel.from(screen(activity)).repository.query().filters().isEmpty());
                    if (action != View.NO_ID) sheet.findViewById(action).performClick();
                });
                if (action == View.NO_ID) pressBack();
                // Wait for the departing sheet window before injecting another touch.
                InstrumentationRegistry.getInstrumentation().getUiAutomation().waitForIdle(500, 5000);
            }
            onView(withId(R.id.exploreInput)).perform(replaceText("sample"));
            onView(withId(R.id.exploreSubmit)).perform(click());
            onView(withId(R.id.exploreClear)).perform(click());
            scenario.onActivity(activity -> {
                var repository = ExploreViewModel.from(screen(activity)).repository;
                assertTrue(repository.query().keyword().isEmpty());
                assertEquals("MIT", repository.query().filters().get(Filter.LICENSE));
                ChipGroup chips = activity.findViewById(R.id.exploreChips);
                assertEquals(1, chips.getChildCount());
                assertTrue(chips.getChildAt(0).getContentDescription().toString().contains("MIT"));
                chips.getChildAt(0).performClick();
                assertTrue(repository.query().filters().isEmpty());
            });
        }
    }

    @Test public void skillTileUsesCatalogPoolAndResetRevealsOtherTiles() {
        try (var scenario = ActivityScenario.launch(MainActivity.class)) {
            onView(withId(R.id.explore)).perform(click());
            scenario.onActivity(activity -> {
                var repository = ExploreViewModel.from(screen(activity)).repository;
                activity.findViewById(R.id.exploreCli).performClick();
                assertEquals("skill", repository.query().filters().get(Filter.POOL));
                assertFalse(repository.query().filters().containsKey(Filter.CATEGORY));
                activity.findViewById(R.id.exploreReset).performClick();
                activity.findViewById(R.id.exploreAgent).performClick();
                assertEquals("AI Agent", repository.query().filters().get(Filter.CATEGORY));
            });
        }
    }

    @Test public void appliedLanguagePlatformQueryAndOrderSurviveTabsAndRecreation() {
        try (var scenario = ActivityScenario.launch(MainActivity.class)) {
            onView(withId(R.id.explore)).perform(click());
            onView(withId(R.id.exploreInput)).perform(replaceText("sample"));
            onView(withId(R.id.exploreSubmit)).perform(click());
            scenario.onActivity(activity -> {
                var repository = ExploreViewModel.from(screen(activity)).repository;
                repository.apply(repository.query().change(Filter.LANGUAGE, "Java").change(Filter.PLATFORM, "android"));
            });
            onView(withId(R.id.exploreOrder)).perform(click());
            onView(withId(R.id.discover)).perform(click());
            onView(withId(R.id.explore)).perform(click());
            scenario.recreate();
            onView(withId(R.id.exploreInput)).check(matches(withText("sample")));
            onView(withId(R.id.exploreOrder)).check(matches(withText(R.string.explore_asc)));
            scenario.onActivity(activity -> {
                var repository = ExploreViewModel.from(screen(activity)).repository;
                ChipGroup chips = activity.findViewById(R.id.exploreChips);
                assertEquals(2, chips.getChildCount());
                assertEquals("Java", repository.query().filters().get(Filter.LANGUAGE));
                assertEquals("android", repository.query().filters().get(Filter.PLATFORM));
                activity.findViewById(R.id.exploreReset).performClick();
                assertTrue(repository.query().filters().isEmpty());
                assertEquals("sample", repository.query().keyword());
            });
        }
    }

    @Test public void controlsFitNarrowLargeTypeInDayAndNightModes() {
        try (var scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                for (int mode : new int[]{Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES}) {
                    Configuration config = new Configuration(activity.getResources().getConfiguration());
                    config.fontScale = 1.5f;
                    config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | mode;
                    Context themed = new ContextThemeWrapper(activity.createConfigurationContext(config),
                            R.style.Theme_GitStars);
                    LayoutInflater inflater = LayoutInflater.from(themed);
                    var page = FragmentExploreBinding.inflate(inflater);
                    var controls = ItemExploreControlsBinding.inflate(inflater);
                    var sheet = SheetExploreFilterBinding.inflate(inflater);
                    page.exploreClear.setVisibility(View.VISIBLE);
                    controls.exploreSort.setText(themed.getResources().getStringArray(R.array.explore_sorts)[2]);
                    controls.exploreOrder.setText(R.string.explore_desc);
                    float density = themed.getResources().getDisplayMetrics().density;
                    int width = Math.round(360 * density);
                    for (View root : new View[]{page.getRoot(), controls.getRoot(), sheet.getRoot()}) {
                        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                        root.layout(0, 0, width, root.getMeasuredHeight());
                    }
                    for (TextView action : new TextView[]{page.exploreSubmit, page.exploreClear, page.exploreInput,
                            controls.exploreFilter, controls.exploreSort, controls.exploreOrder,
                            sheet.exploreApply, sheet.exploreCancel, sheet.exploreLicense}) {
                        assertTrue(action.getWidth() >= Math.round(48 * density));
                        assertTrue(action.getHeight() >= Math.round(48 * density));
                        assertTrue(action.getRight() <= width);
                        assertEquals(0, action.getLayout().getEllipsisCount(0));
                    }
                }
            });
        }
    }
}
