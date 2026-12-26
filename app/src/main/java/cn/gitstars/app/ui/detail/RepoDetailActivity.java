package cn.gitstars.app.ui.detail;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.ImageSpan;
import android.text.style.RelativeSizeSpan;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import java.text.NumberFormat;
import java.util.List;
import java.util.LinkedHashSet;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.R;
import cn.gitstars.app.ui.widget.RepoAvatarLoader;
import cn.gitstars.app.data.detail.DetailRepository.State;
import cn.gitstars.app.data.detail.ReadmeSummary;
import cn.gitstars.app.data.detail.RepoDetail;
import cn.gitstars.app.data.detail.StarHistory;
import cn.gitstars.app.data.detail.SafeLinks;
import cn.gitstars.app.data.favorites.Favorites;
import cn.gitstars.app.data.repo.Repo;
import cn.gitstars.app.databinding.ActivityRepoDetailBinding;
import cn.gitstars.app.databinding.ViewDetailOverviewBinding;
import cn.gitstars.app.ui.FavoriteActions;
import cn.gitstars.app.ui.Views;
import cn.gitstars.app.ui.compare.BasketButton;
import cn.gitstars.app.ui.discover.RepoCardAdapter;
import cn.gitstars.app.ui.widget.ObservatoryGridDrawable;

import static cn.gitstars.app.network.Json.or;
import static cn.gitstars.app.ui.Views.show;

public final class RepoDetailActivity extends AppCompatActivity {
    private ActivityRepoDetailBinding binding;
    private ViewDetailOverviewBinding overview;
    private RepoCardAdapter cards;
    private FavoriteActions actions;
    private Favorites favorites;
    private String favoriteName;
    private long compareId;
    private int tab;
    private int range;
    private RepoDetailViewModel model;
    private boolean missing;
    private ReadmeSummary currentReadme;

    public static void open(Context context, String fullName) {
        if (!SafeLinks.validName(fullName)) {
            Toast.makeText(context, R.string.detail_invalid, Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(context, RepoDetailActivity.class)
                .putExtra(RepoDetailViewModel.NAME, fullName);
        if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String name = getIntent().getStringExtra(RepoDetailViewModel.NAME);
        if (!SafeLinks.validName(name)) {
            finish();
            return;
        }
        binding = ActivityRepoDetailBinding.inflate(getLayoutInflater());
        overview = binding.overviewPanel;
        Views.content(this, binding.getRoot());
        setTitle(R.string.detail_title);
        binding.detailBack.setOnClickListener(v -> finish());
        icon(binding.detailBack, R.drawable.ic_back);
        icon(binding.detailShare, R.drawable.ic_share);
        icon(binding.detailGithub, R.drawable.ic_external);
        identity(name);
        binding.identityHeader.setBackground(new ObservatoryGridDrawable(this));
        tab = savedInstanceState == null ? 0 : savedInstanceState.getInt("tab");
        range = savedInstanceState == null ? 30 : savedInstanceState.getInt("range", 30);
        binding.overviewTab.setOnClickListener(v -> selectTab(0));
        binding.digestTab.setOnClickListener(v -> selectTab(1));
        binding.evidenceTab.setOnClickListener(v -> selectTab(2));
        binding.similarTab.setOnClickListener(v -> selectTab(3));
        selectTab(tab);
        configureRange(overview.range7, 7);
        configureRange(overview.range30, 30);
        configureRange(overview.range90, 90);
        binding.actions.favoriteNote.setMaxLines(2);
        binding.actions.favoriteNote.setEllipsize(TextUtils.TruncateAt.END);
        for (View heading : new View[]{binding.detailName, binding.summaryHeading,
                binding.readmeHeading, binding.similarHeading}) {
            ViewCompat.setAccessibilityHeading(heading, true);
        }
        String url = SafeLinks.github(name);
        show(binding.detailGithub, !url.isEmpty());
        binding.detailGithub.setOnClickListener(v -> browse(url));
        binding.readmeOriginal.setOnClickListener(v -> browse(SafeLinks.readme(
                currentReadme == null ? null : currentReadme.sourceUrl(), name)));
        cards = new RepoCardAdapter(false, repo -> open(this, repo.fullName()));
        cards.bindFavorites(this, this);
        binding.similarList.setLayoutManager(new LinearLayoutManager(this));
        binding.similarList.setAdapter(cards);

        var accounts = GitStarsApp.from(this).accounts();
        favorites = accounts.favorites();
        actions = new FavoriteActions(accounts, this);
        accounts.changes().observe(this, account -> refreshFavorite());
        accounts.favoriteChanges().observe(this, value -> renderFavorite());
        accounts.basketChanges().observe(this, names ->
                BasketButton.bind(binding.detailCompare, compareId, favoriteName, null));
        model = new ViewModelProvider(this).get(RepoDetailViewModel.class);
        model.history.observe(this, this::renderHistory);
        selectRange(range);
        binding.detailRetry.setOnClickListener(v -> model.loadDetail());
        binding.readmeRetry.setOnClickListener(v -> model.loadReadme());
        binding.similarRetry.setOnClickListener(v -> model.loadSimilar());
        model.detail().observe(this, this::renderDetail);
        model.readme().observe(this, this::renderReadme);
        model.similar().observe(this, this::renderSimilar);
    }

    // Keep the action label available as text as well as a spoken description.
    private void icon(TextView action, int drawable) {
        SpannableString label = new SpannableString(action.getText());
        label.setSpan(new ImageSpan(this, drawable), 0, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        action.setText(label);
    }

    private void identity(String name) {
        RepoAvatarLoader.bind(binding.detailAvatar, name, false);
        int prefix = name.indexOf('/') + 1;
        SpannableString title = new SpannableString(name);
        title.setSpan(new RelativeSizeSpan(0.5f), 0, prefix, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        title.setSpan(new ForegroundColorSpan(getColor(R.color.gs_muted)), 0, prefix, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        binding.detailName.setText(title);
    }

    private void refreshFavorite() {
        if (favoriteName != null) favorites.check(favoriteName);
        renderFavorite();
    }

    private void renderFavorite() {
        actions.render(binding.actions, favoriteName, FavoriteActions.Place.DETAIL);
        // Let notes, errors and the editor use the full width without squeezing the main action.
        var favorite = binding.actions;
        boolean stack = getResources().getConfiguration().fontScale > 1.3f
                || favorite.editFavorite.getVisibility() == View.VISIBLE
                || favorite.favoriteError.getVisibility() == View.VISIBLE
                || favorite.toggleFavorite.getText().length() > 3;
        binding.detailControls.setOrientation(stack ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        var primary = (LinearLayout.LayoutParams) binding.detailPrimary.getLayoutParams();
        primary.width = stack ? LinearLayout.LayoutParams.MATCH_PARENT : 0;
        primary.weight = stack ? 0 : 1;
        binding.detailPrimary.setLayoutParams(primary);
        var secondary = favorite.getRoot().getLayoutParams();
        secondary.width = stack ? LinearLayout.LayoutParams.MATCH_PARENT : LinearLayout.LayoutParams.WRAP_CONTENT;
        favorite.getRoot().setLayoutParams(secondary);
    }

    void renderDetail(State<RepoDetail> state) {
        favoriteName = Favorites.detailName(state);
        compareId = favoriteName == null ? 0 : state.data().repo().id();
        BasketButton.bind(binding.detailCompare, compareId, favoriteName, null);
        if (favoriteName == null) actions.dismiss();
        refreshFavorite();
        RepoDetail detail = state.data();
        missing = state.notFound();
        show(binding.detailStatus, detail == null);
        show(binding.detailFacts, detail != null);
        selectTab(tab);
        show(binding.detailTabs, !missing);
        show(overview.detailDescription, detail != null);
        show(binding.detailNoCompare, state.notFound());
        show(binding.detailExtras, !state.notFound());
        show(binding.detailRetry, state.error() != null && !state.notFound());
        binding.detailShare.setVisibility(detail == null ? View.INVISIBLE : View.VISIBLE);
        if (detail == null) {
            binding.detailMeta.setText(R.string.detail_title);
            show(binding.catalogTags, false);
            overview.cloneCopy.setOnClickListener(null);
            binding.detailShare.setOnClickListener(null);
            if (state.loading()) binding.detailStatus.setText(R.string.detail_loading);
            else if (state.notFound()) binding.detailStatus.setText(R.string.detail_missing);
            else binding.detailStatus.setText(state.error().display());
            return;
        }
        Repo repo = detail.repo();
        binding.detailShare.setOnClickListener(v -> {
            Intent chooser = shareChooser(detail);
            if (chooser != null) launch(chooser, R.string.detail_share_missing);
        });
        String pushed = repo.pushedAt().replace('T', ' ');
        binding.detailMeta.setText(or(repo.latestReleaseTag(), or(pushed, getString(R.string.detail_title))));
        String description = repo.summary();
        overview.detailDescription.setText(value(description));
        boolean original = !repo.description().isEmpty() && !repo.description().equals(description);
        show(overview.detailOriginal, original);
        if (original) overview.detailOriginal.setText(getString(R.string.detail_original, repo.description()));
        binding.detailSummary.setText(or(repo.repoSummary(), getString(R.string.detail_no_summary)));
        binding.detailStars.setText(count(repo.stars()));
        binding.detailForks.setText(count(repo.forks()));
        binding.detailIssues.setText(count(repo.openIssues()));
        boolean learn = repo.learnScore() != null;
        boolean size = !learn && repo.sizeKb() != null;
        binding.fourthLabel.setText(learn ? R.string.detail_learn : size ? R.string.detail_size : R.string.detail_watchers);
        binding.detailFourth.setText(learn ? count(repo.learnScore()) : size ? count(repo.sizeKb()) : count(repo.watchers()));
        license(detail);
        catalog(repo);
        localSignals(repo.localSignals());
        String command = detail.cloneCommand();
        show(overview.clonePanel, !command.isEmpty());
        overview.cloneCommand.setText(command);
        overview.cloneCopy.setOnClickListener(v -> copy(command));
        overview.detailPushed.setText(getString(R.string.detail_pushed, value(pushed)));
        fact(overview.detailRelease, R.string.detail_release, repo.latestReleaseTag());
        fact(overview.detailReleased, R.string.detail_released, repo.latestReleaseAt().replace('T', ' '));
        fact(overview.detailBranch, R.string.detail_branch, repo.defaultBranch());
        fact(overview.primaryLanguage, R.string.detail_primary_language, repo.language());
        fact(overview.deltaSource, R.string.detail_delta, repo.deltaSource());
        show(overview.velocity, repo.velocityScore() != null);
        if (repo.velocityScore() != null) overview.velocity.setText(getString(R.string.card_velocity, repo.velocityScore()));
        fact(overview.detailLanguage, R.string.detail_language, repo.language());
        fact(overview.detailPlatforms, R.string.repo_platform, String.join("、", repo.displayPlatforms()));
        fact(overview.detailTopics, R.string.detail_topics, String.join("、", repo.topics()));
    }

    private void fact(TextView view, int format, String text) {
        show(view, !text.isEmpty());
        view.setText(getString(format, text));
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", tab);
        out.putInt("range", range);
    }

    private void selectTab(int index) {
        tab = index;
        binding.overviewTab.setSelected(index == 0);
        binding.digestTab.setSelected(index == 1);
        binding.evidenceTab.setSelected(index == 2);
        binding.similarTab.setSelected(index == 3);
        boolean loaded = binding.detailFacts.getVisibility() == View.VISIBLE;
        show(overview.getRoot(), loaded && index == 0);
        show(binding.readmeCard, index == 1);
        show(binding.readmeOriginal, index == 1 || !loaded || missing);
        show(binding.evidencePanel, loaded && index == 2);
        show(binding.similarPanel, index == 3);
    }

    private void configureRange(TextView button, int days) {
        button.setText(getString(R.string.detail_range, days));
        button.setContentDescription(getString(R.string.detail_range_label, days));
        button.setOnClickListener(v -> selectRange(days));
    }

    private void selectRange(int days) {
        range = days;
        overview.range7.setSelected(days == 7);
        overview.range30.setSelected(days == 30);
        overview.range90.setSelected(days == 90);
        overview.momentum.setText(getString(R.string.detail_momentum, days));
        overview.commitHeatmap.clearData();
        model.loadHistory(days);
    }

    void renderHistory(StarHistory history) {
        boolean available = history != null && history.days() == range && history.points().size() >= 2;
        show(overview.starChart, available);
        if (!available) {
            overview.starChart.setData(null, getColor(R.color.gs_gold), false);
            overview.historyCaption.setText(R.string.detail_snapshots);
            return;
        }
        var points = history.points();
        var first = points.get(0);
        var last = points.get(points.size() - 1);
        float[] stars = new float[points.size()];
        float[] offsets = new float[points.size()];
        for (int i = 0; i < points.size(); i++) {
            stars[i] = points.get(i).stars();
            offsets[i] = points.get(i).date().toEpochDay() - first.date().toEpochDay();
        }
        overview.starChart.setDatedData(stars, offsets, getColor(R.color.gs_gold));
        String caption = getString(R.string.history_observed, first.date(), first.stars(), last.date(), last.stars());
        overview.historyCaption.setText(history.cached() ? getString(R.string.history_cached, caption) : caption);
    }

    private void copy(String command) {
        if (command.isEmpty()) return;
        try {
            getSystemService(ClipboardManager.class).setPrimaryClip(
                    ClipData.newPlainText(getString(R.string.detail_clone), command));
            Toast.makeText(this, R.string.detail_copied, Toast.LENGTH_SHORT).show();
        } catch (SecurityException unavailable) {
            Toast.makeText(this, R.string.detail_copy_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void catalog(Repo repo) {
        String pool = switch (repo.poolType()) {
            case "learnable" -> getString(R.string.detail_pool_learn);
            case "frontier" -> getString(R.string.detail_pool_frontier);
            case "skill" -> getString(R.string.detail_pool_skill);
            default -> repo.poolType();
        };
        String track = switch (repo.track()) {
            case "agent" -> getString(R.string.detail_track_agent);
            case "backend" -> getString(R.string.detail_track_backend);
            case "fullstack" -> getString(R.string.detail_track_fullstack);
            default -> repo.track();
        };
        String level = switch (repo.difficulty()) {
            case "beginner" -> getString(R.string.card_beginner);
            case "intermediate" -> getString(R.string.card_intermediate);
            case "advanced" -> getString(R.string.card_advanced);
            default -> repo.difficulty();
        };
        String kind = switch (repo.skillKind()) {
            case "skill_pack" -> getString(R.string.card_skill_pack);
            case "single_skill" -> getString(R.string.card_single_skill);
            case "mcp_server" -> getString(R.string.card_mcp);
            case "coding_harness" -> getString(R.string.card_harness);
            default -> repo.skillKind();
        };
        tag(binding.poolTag, pool);
        tag(binding.trackTag, track);
        tag(binding.kindTag, kind);
        tag(binding.levelTag, level);
        show(binding.catalogTags, !pool.isEmpty() || !track.isEmpty() || !kind.isEmpty() || !level.isEmpty());
        var tracks = new LinkedHashSet<String>();
        if (!repo.track().isEmpty()) tracks.add(repo.track());
        tracks.addAll(repo.tracks());
        String unknown = getString(R.string.detail_unknown);
        binding.catalogFields.setText(getString(R.string.detail_catalog_fields, or(pool, unknown),
                or(String.join("、", tracks), unknown), or(kind, unknown), or(level, unknown),
                or(repo.deployMode(), unknown), repo.learnScore() == null ? unknown : count(repo.learnScore()),
                repo.sizeKb() == null ? unknown : count(repo.sizeKb()), repo.isTemplate() == null ? unknown
                        : getString(repo.isTemplate() ? R.string.detail_template_yes : R.string.detail_template_no)));
    }

    private static void tag(TextView view, String text) {
        view.setText(text);
        show(view, !text.isEmpty());
    }

    private void localSignals(Repo.LocalSignals signals) {
        TextView[] rows = {overview.compose, overview.dockerfile, overview.envExample, overview.manifestFile,
                overview.tests, overview.setup};
        Boolean[] results = signals == null ? new Boolean[rows.length] : new Boolean[]{
                signals.hasDockerCompose(), signals.hasDockerfile(), signals.hasEnvExample(),
                signals.hasManifest(), signals.hasTests(), signals.hasReadmeSetup()};
        String[] names = getResources().getStringArray(R.array.detail_signal_names);
        for (int i = 0; i < rows.length; i++) {
            Boolean found = results[i];
            int status = found == null ? R.string.detail_unreported
                    : found ? R.string.detail_detected : R.string.detail_absent;
            rows[i].setText(getString(R.string.detail_signal, getString(status), names[i]));
            tint(rows[i], found);
        }
    }

    private void tint(TextView view, Boolean positive) {
        view.setTextColor(getColor(positive == null ? R.color.gs_gold_text
                : positive ? R.color.gs_ok : R.color.gs_slate_fg));
        view.setBackgroundTintList(ColorStateList.valueOf(getColor(positive == null ? R.color.gs_gold_bg
                : positive ? R.color.gs_ok_bg : R.color.gs_slate_bg)));
    }

    private void license(RepoDetail detail) {
        String label = detail.licenseLabel();
        overview.detailLicense.setText(label);
        var family = detail.licenseFamily();
        boolean known = family != RepoDetail.LicenseFamily.UNVERIFIED;
        int common = known ? R.string.detail_allowed : R.string.detail_verify;
        permission(overview.commerce, R.string.detail_commerce, common);
        permission(overview.modify, R.string.detail_modify, common);
        permission(overview.distribute, R.string.detail_distribute, known ? R.string.detail_conditional : common);
        permission(overview.closed, R.string.detail_closed, switch (family) {
            case PERMISSIVE -> R.string.detail_allowed;
            case WEAK_COPYLEFT -> R.string.detail_conditional;
            case STRONG_COPYLEFT -> R.string.detail_restricted;
            case UNVERIFIED -> R.string.detail_verify;
        });
        overview.detailWarning.setText(switch (family) {
            case PERMISSIVE -> getString(R.string.detail_permissive);
            case WEAK_COPYLEFT -> getString(R.string.detail_weak);
            case STRONG_COPYLEFT -> getString(R.string.detail_strong);
            case UNVERIFIED -> "未知/未确认".equals(label) ? getString(R.string.detail_unknown_license)
                    : getString(R.string.detail_check_license, label);
        });
    }

    private void permission(TextView cell, int name, int status) {
        cell.setText(getString(R.string.detail_cell, getString(name), getString(status)));
        tint(cell, status == R.string.detail_allowed ? Boolean.TRUE : null);
    }

    private String value(String text) { return or(text, getString(R.string.repo_missing)); }

    private String count(Number n) {
        return n == null ? getString(R.string.repo_missing) : NumberFormat.getIntegerInstance().format(n);
    }

    void renderReadme(State<ReadmeSummary> state) {
        currentReadme = state.data();
        boolean empty = currentReadme != null && currentReadme.summary().isEmpty();
        show(binding.readmeRetry, empty || state.error() != null);
        if (state.loading()) binding.readmeText.setText(R.string.detail_readme_loading);
        else if (state.error() != null) binding.readmeText.setText(state.error().display());
        else if (empty) binding.readmeText.setText(R.string.detail_readme_empty);
        else binding.readmeText.setText(currentReadme.summary());
    }

    void renderSimilar(State<List<Repo>> state) {
        boolean available = state.data() != null && !state.data().isEmpty();
        show(binding.similarStatus, !available);
        show(binding.similarRetry, state.error() != null);
        show(binding.similarList, available);
        if (state.loading()) binding.similarStatus.setText(R.string.detail_similar_loading);
        else if (state.error() != null) binding.similarStatus.setText(state.error().display());
        else if (!available) binding.similarStatus.setText(R.string.detail_similar_empty);
        else cards.submitRepos(state.data());
    }

    private void browse(String url) {
        if (!SafeLinks.isHttps(url)) return;
        launch(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE),
                R.string.detail_browser_missing);
    }

    Intent shareChooser(RepoDetail detail) {
        String text = detail.shareText();
        if (text.isEmpty()) return null;
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
        return Intent.createChooser(send, getString(R.string.detail_share_repo));
    }

    private void launch(Intent intent, int unavailable) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException error) {
            Toast.makeText(this, unavailable, Toast.LENGTH_SHORT).show();
        }
    }
}
