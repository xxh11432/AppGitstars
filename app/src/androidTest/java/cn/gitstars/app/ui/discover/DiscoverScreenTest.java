package cn.gitstars.app.ui.discover;

import android.content.Context;
import android.content.res.Configuration;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Collections;
import java.util.concurrent.atomic.AtomicReference;

import cn.gitstars.app.R;
import cn.gitstars.app.data.repo.Repo;
import cn.gitstars.app.data.repo.RepoJson;
import cn.gitstars.app.ui.MainActivity;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class DiscoverScreenTest {
    @Test public void guestCanSwitchAndRecreateWithoutAnyConfiguredAccount() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            onView(withId(R.id.rule)).check(matches(withText(R.string.rank_total_rule)));
            onView(withId(R.id.rankWeekly)).perform(click());
            onView(withId(R.id.rule)).check(matches(withText(R.string.rank_weekly_rule)));
            onView(withId(R.id.rankMonthly)).perform(click());
            scenario.recreate();
            onView(withId(R.id.rule)).check(matches(withText(R.string.rank_monthly_rule)));
        }
    }

    @Test public void largeTypeCardWrapsAndExposesOneActionInBothThemes() throws Exception {
        Repo repo = RepoJson.ranking("""
                [{"id":12,"fullName":"fixture/a-long-project-name-that-needs-more-than-one-line",
                  "description":"示例项目简介，验证多行完整显示。","stars":2147483647,
                  "platforms":["Android","Windows","Linux"],"pushedAt":"2026-06-16T12:00:00"}]
                """).get(0);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                for (int mode : new int[]{Configuration.UI_MODE_NIGHT_YES, Configuration.UI_MODE_NIGHT_NO}) {
                    Configuration config = new Configuration(activity.getResources().getConfiguration());
                    config.fontScale = 1.5f;
                    config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | mode;
                    Context themed = new ContextThemeWrapper(activity.createConfigurationContext(config),
                            R.style.Theme_GitStars);
                    RecyclerView parent = new RecyclerView(themed);
                    parent.setLayoutManager(new androidx.recyclerview.widget.LinearLayoutManager(themed));
                    AtomicReference<Repo> clicked = new AtomicReference<>();
                    RepoCardAdapter adapter = new RepoCardAdapter(true, clicked::set);
                    adapter.submitRepos(Collections.singletonList(repo));
                    RepoCardAdapter.Holder holder = adapter.onCreateViewHolder(parent, 0);
                    adapter.onBindViewHolder(holder, 0);
                    View card = holder.itemView;
                    float density = themed.getResources().getDisplayMetrics().density;
                    int width = Math.round((360 - 32) * density);
                    card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                    card.layout(0, 0, width, card.getMeasuredHeight());
                    assertTrue(card.getHeight() >= 48 * density);
                    assertTrue(holder.binding.fullName.getLineCount() > 1);
                    for (TextView view : new TextView[]{holder.binding.fullName, holder.binding.summary,
                            holder.binding.stats, holder.binding.platforms, holder.binding.pushed}) {
                        int last = view.getLineCount() - 1;
                        assertEquals(0, view.getLayout().getEllipsisCount(last));
                        assertEquals(view.getText().length(), view.getLayout().getLineEnd(last));
                    }
                    assertTrue(card.getContentDescription().toString().contains(repo.fullName()));
                    assertTrue(card.performClick());
                    assertSame(repo, clicked.get());
                }
            });
        }
    }
}
