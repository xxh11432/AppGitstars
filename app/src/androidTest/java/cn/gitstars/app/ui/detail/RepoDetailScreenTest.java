package cn.gitstars.app.ui.detail;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.core.content.IntentCompat;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.gson.JsonParser;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.Collections;

import cn.gitstars.app.R;
import cn.gitstars.app.data.detail.DetailRepository.State;
import cn.gitstars.app.data.detail.ReadmeSummary;
import cn.gitstars.app.data.detail.StarHistory;
import cn.gitstars.app.data.detail.RepoDetail;
import cn.gitstars.app.data.repo.RepoJson;
import cn.gitstars.app.databinding.ActivityRepoDetailBinding;
import cn.gitstars.app.network.Problem;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class RepoDetailScreenTest {
    private static final String NAME = "example/project";

    private static ActivityScenario<RepoDetailActivity> launch() {
        Context app = ApplicationProvider.getApplicationContext();
        return ActivityScenario.launch(new Intent(app, RepoDetailActivity.class)
                .putExtra(RepoDetailViewModel.NAME, NAME));
    }

    @Test public void independentStatesAndChooserUseOnlyPublicData() throws Exception {
        RepoDetail detail = new RepoDetail(RepoJson.parse(JsonParser.parseString("""
                {"id":1,"fullName":"example/project","description":"公开简介",
                 "license":"NOASSERTION","note":"excluded","account":"excluded"}
                """)));
        try (ActivityScenario<RepoDetailActivity> scenario = launch()) {
            scenario.onActivity(activity -> {
                activity.renderDetail(new State<>(detail, null));
                activity.renderReadme(new State<>(null, Problem.offline()));
                activity.renderSimilar(new State<>(null, Problem.offline()));
                assertEquals(View.VISIBLE, activity.findViewById(R.id.readmeRetry).getVisibility());
                assertEquals(View.VISIBLE, activity.findViewById(R.id.similarRetry).getVisibility());
                assertEquals(View.VISIBLE, activity.findViewById(R.id.detailFacts).getVisibility());
                assertEquals(View.VISIBLE, activity.findViewById(R.id.detailShare).getVisibility());
                TextView license = activity.findViewById(R.id.detailLicense);
                assertTrue(license.getText().toString().contains("未知/未确认"));
                TextView summary = activity.findViewById(R.id.readmeText);
                activity.renderReadme(new State<>(new ReadmeSummary(NAME, "", ""), null));
                assertEquals(activity.getString(R.string.detail_readme_empty), summary.getText().toString());
                assertEquals(View.VISIBLE, activity.findViewById(R.id.readmeRetry).getVisibility());
                String literal = "<script>alert(1)</script> ![](https://example.org/abc)";
                activity.renderReadme(new State<>(new ReadmeSummary(NAME, literal, ""), null));
                assertEquals(literal, summary.getText().toString());
                assertEquals(0, summary.getUrls().length);
                assertEquals(View.GONE, activity.findViewById(R.id.readmeRetry).getVisibility());
                Intent chooser = activity.shareChooser(detail);
                assertEquals(Intent.ACTION_CHOOSER, chooser.getAction());
                Intent send = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent.class);
                assertNotNull(send);
                assertEquals(Intent.ACTION_SEND, send.getAction());
                assertEquals("text/plain", send.getType());
                assertEquals(Collections.singleton(Intent.EXTRA_TEXT), send.getExtras().keySet());
                assertEquals("example/project\n公开简介\nhttps://github.com/example/project",
                        send.getStringExtra(Intent.EXTRA_TEXT));
            });
        }
    }

    @Test public void translatedIntroAndSummariesDoNotRepeatInEitherLoadOrder() throws Exception {
        RepoDetail detail = new RepoDetail(RepoJson.parse(JsonParser.parseString("""
                {"id":1,"fullName":"example/project","descriptionZh":"中文简介",
                 "description":"Original","repoSummary":"项目概况"}
                """)));
        try (ActivityScenario<RepoDetailActivity> scenario = launch()) {
            scenario.onActivity(activity -> {
                activity.renderReadme(new State<>(new ReadmeSummary(NAME, "中文简介", ""), null));
                activity.renderDetail(new State<>(detail, null));
                TextView intro = activity.findViewById(R.id.detailDescription);
                TextView original = activity.findViewById(R.id.detailOriginal);
                TextView dossier = activity.findViewById(R.id.detailSummary);
                assertEquals("中文简介", intro.getText().toString());
                assertEquals("原文：Original", original.getText().toString());
                assertTrue(original.isShown());
                assertEquals("项目概况", dossier.getText().toString());
                assertFalse(dossier.isShown());
                activity.findViewById(R.id.evidenceTab).performClick();
                assertTrue(dossier.isShown());
                assertFalse(intro.isShown());
                View card = activity.findViewById(R.id.readmeCard);
                assertFalse(card.isShown());
                for (String text : new String[]{"Original", "项目概况"}) {
                    activity.renderReadme(new State<>(new ReadmeSummary(NAME, text, ""), null));
                    assertFalse(card.isShown());
                }
                activity.renderReadme(new State<>(new ReadmeSummary(NAME, "独立摘要", ""), null));
                activity.findViewById(R.id.digestTab).performClick();
                assertTrue(card.isShown());
                assertFalse(dossier.isShown());
                assertTrue(activity.findViewById(R.id.readmeOriginal).isShown());
                activity.findViewById(R.id.similarTab).performClick();
                assertTrue(activity.findViewById(R.id.similarHeading).isShown());
                assertFalse(card.isShown());
            });
        }
    }

    @Test public void snapshotsRemainEmptyAndLocalDetectionHasThreeStates() throws Exception {
        RepoDetail detail = new RepoDetail(RepoJson.parse(JsonParser.parseString("""
                {"id":1,"fullName":"example/project","license":"MIT","learnScore":72,"sizeKb":23826694,
                 "localSignals":{"hasDockerCompose":true,"hasDockerfile":false},"velocityScore":59}
                """)));
        try (var scenario = launch()) {
            scenario.onActivity(activity -> {
                activity.renderDetail(new State<>(detail, null));
                ActivityRepoDetailBinding b = ActivityRepoDetailBinding.bind(
                        ((android.view.ViewGroup) activity.findViewById(android.R.id.content)).getChildAt(0));
                assertEquals("学习分", b.fourthLabel.getText().toString());
                assertTrue(b.overviewPanel.compose.getText().toString().contains("✓ 已检测到"));
                assertTrue(b.overviewPanel.dockerfile.getText().toString().contains("— 未检测到"));
                assertTrue(b.overviewPanel.tests.getText().toString().contains("? 未上报"));
                assertTrue(b.overviewPanel.commerce.getText().toString().contains("✓ 允许"));
                assertEquals("git clone https://github.com/example/project.git", b.overviewPanel.cloneCommand.getText().toString());
                for (View option : new View[]{b.overviewPanel.range7, b.overviewPanel.range30, b.overviewPanel.range90}) {
                    option.performClick();
                    assertTrue(option.isSelected());
                    assertFalse(b.overviewPanel.starChart.isShown());
                    assertEquals("暂无提交活跃度数据", b.overviewPanel.commitHeatmap.getContentDescription());
                }
                var first = new StarHistory.Point(java.time.LocalDate.of(2026, 1, 1), 1, 0, 0);
                var last = new StarHistory.Point(java.time.LocalDate.of(2026, 1, 8), 9, 0, 0);
                activity.renderHistory(new StarHistory(NAME, 90, Collections.singletonList(first), false));
                assertFalse(b.overviewPanel.starChart.isShown());
                activity.renderHistory(new StarHistory(NAME, 90, Arrays.asList(first, last), false));
                assertTrue(b.overviewPanel.starChart.isShown());
                assertTrue(b.overviewPanel.historyCaption.getText().toString().contains("2026-01-08"));
            });
        }
    }

    @Test public void readmeLinkOpensTheFileOrTrustedAnchorInEveryState() {
        String root = "https://github.com/" + NAME;
        String file = root + "/blob/main/README.md";
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        try (ActivityScenario<RepoDetailActivity> scenario = launch()) {
            var monitor = new Instrumentation.ActivityMonitor() {
                Intent opened;
                @Override public Instrumentation.ActivityResult onStartActivity(Intent intent) {
                    opened = intent;
                    return new Instrumentation.ActivityResult(0, null);
                }
            };
            instrumentation.addMonitor(monitor);
            try {
                scenario.onActivity(activity -> {
                    TextView button = activity.findViewById(R.id.readmeOriginal);
                    assertEquals("查看原文 README", button.getText().toString());
                    for (State<ReadmeSummary> state : Arrays.<State<ReadmeSummary>>asList(
                            new State<>(null, null), new State<>(new ReadmeSummary(NAME, "摘要", file), null),
                            new State<>(new ReadmeSummary(NAME, "", file), null),
                            new State<>(null, Problem.offline()))) {
                        activity.renderReadme(state);
                        assertTrue(button.isShown());
                        monitor.opened = null;
                        assertTrue(button.performClick());
                        assertNotNull(monitor.opened);
                        assertEquals(Intent.ACTION_VIEW, monitor.opened.getAction());
                        assertTrue(monitor.opened.hasCategory(Intent.CATEGORY_BROWSABLE));
                        assertEquals(state.data() == null ? root + "#readme" : file, monitor.opened.getDataString());
                    }
                });
            } finally {
                instrumentation.removeMonitor(monitor);
            }
        }
    }

    @Test public void recreationKeepsNameAndMissingRepoOffersBackAndGithubLinks() {
        try (ActivityScenario<RepoDetailActivity> scenario = launch()) {
            scenario.recreate();
            scenario.onActivity(activity -> {
                TextView name = activity.findViewById(R.id.detailName);
                assertEquals(NAME, name.getText().toString());
                activity.renderDetail(new State<>(null, Problem.from(404, null, null, null)));
                activity.renderReadme(new State<>(new ReadmeSummary(NAME, "late data", ""), null));
                TextView status = activity.findViewById(R.id.detailStatus);
                assertEquals("仓库暂未收录或已下线", status.getText().toString());
                assertEquals(View.GONE, activity.findViewById(R.id.detailFacts).getVisibility());
                assertEquals(View.GONE, activity.findViewById(R.id.detailExtras).getVisibility());
                assertEquals(View.INVISIBLE, activity.findViewById(R.id.detailShare).getVisibility());
                for (int id : new int[]{R.id.detailGithub, R.id.detailBack, R.id.readmeOriginal}) {
                    View action = activity.findViewById(id);
                    assertTrue(action.isShown());
                    assertTrue(action.hasOnClickListeners());
                }
            });
        }
    }

    @Test public void largeTypeWrapsAndActionsHaveTouchTargetsInBothThemes() {
        try (ActivityScenario<RepoDetailActivity> scenario = launch()) {
            scenario.onActivity(activity -> {
                for (int mode : new int[]{Configuration.UI_MODE_NIGHT_YES, Configuration.UI_MODE_NIGHT_NO}) {
                    Configuration config = new Configuration(activity.getResources().getConfiguration());
                    config.fontScale = 1.5f;
                    config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | mode;
                    Context themed = new ContextThemeWrapper(activity.createConfigurationContext(config),
                            R.style.Theme_GitStars);
                    ActivityRepoDetailBinding b = ActivityRepoDetailBinding.inflate(LayoutInflater.from(themed));
                    b.detailName.setText("example/a-long-repository-name-that-needs-to-wrap-at-this-width");
                    TextView[] buttons = {b.detailBack, b.detailShare, b.detailGithub,
                            b.detailRetry, b.readmeOriginal, b.readmeRetry, b.similarRetry};
                    for (TextView action : buttons) action.setVisibility(View.VISIBLE);
                    float density = themed.getResources().getDisplayMetrics().density;
                    int width = Math.round(360 * density);
                    int height = Math.round(720 * density);
                    b.getRoot().measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
                    b.getRoot().layout(0, 0, width, height);
                    assertTrue(b.detailName.getLineCount() > 1);
                    for (TextView action : buttons) {
                        assertTrue(action.getWidth() >= Math.round(48 * density));
                        assertTrue(action.getHeight() >= Math.round(48 * density));
                        assertTrue(action.getText().length() > 0);
                        assertEquals(0, action.getLayout().getEllipsisCount(action.getLineCount() - 1));
                    }
                    assertEquals(themed.getString(R.string.detail_share_repo), b.detailShare.getContentDescription());
                }
            });
        }
    }
}
