package cn.gitstars.app.ui.detail;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import java.text.NumberFormat;
import java.util.List;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.R;
import cn.gitstars.app.data.favorites.Favorites;
import cn.gitstars.app.ui.compare.BasketButton;
import cn.gitstars.app.data.detail.DetailRepository.State;
import cn.gitstars.app.data.detail.ReadmeSummary;
import cn.gitstars.app.data.detail.RepoDetail;
import cn.gitstars.app.data.detail.SafeLinks;
import cn.gitstars.app.data.repo.Repo;
import cn.gitstars.app.databinding.ActivityRepoDetailBinding;
import cn.gitstars.app.ui.FavoriteActions;
import cn.gitstars.app.ui.Views;
import cn.gitstars.app.ui.discover.RepoCardAdapter;

import static cn.gitstars.app.network.Json.or;
import static cn.gitstars.app.ui.Views.show;

public final class RepoDetailActivity extends AppCompatActivity {
    private ActivityRepoDetailBinding binding;
    private RepoCardAdapter cards;
    private FavoriteActions actions;
    private Favorites favorites;
    private String favoriteName;
    private long compareId;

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
        Views.content(this, binding.getRoot());
        setTitle(R.string.detail_title);
        binding.detailBack.setOnClickListener(v -> finish());
        binding.detailName.setText(name);
        for (View heading : new View[]{binding.detailName, binding.summaryHeading,
                binding.readmeHeading, binding.similarHeading}) {
            ViewCompat.setAccessibilityHeading(heading, true);
        }
        String url = SafeLinks.github(name);
        show(binding.detailGithub, !url.isEmpty());
        binding.detailGithub.setOnClickListener(v -> browse(url));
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
        RepoDetailViewModel model = new ViewModelProvider(this).get(RepoDetailViewModel.class);
        binding.detailRetry.setOnClickListener(v -> model.loadDetail());
        binding.readmeRetry.setOnClickListener(v -> model.loadReadme());
        binding.similarRetry.setOnClickListener(v -> model.loadSimilar());
        model.detail().observe(this, this::renderDetail);
        model.readme().observe(this, this::renderReadme);
        model.similar().observe(this, this::renderSimilar);
    }

    private void refreshFavorite() {
        if (favoriteName != null) favorites.check(favoriteName);
        renderFavorite();
    }

    private void renderFavorite() {
        actions.render(binding.actions, favoriteName, FavoriteActions.Place.DETAIL);
    }

    void renderDetail(State<RepoDetail> state) {
        favoriteName = Favorites.detailName(state);
        compareId = favoriteName == null ? 0 : state.data().repo().id();
        BasketButton.bind(binding.detailCompare, compareId, favoriteName, null);
        if (favoriteName == null) actions.dismiss();
        refreshFavorite();
        RepoDetail detail = state.data();
        show(binding.detailStatus, detail == null);
        show(binding.detailFacts, detail != null);
        show(binding.detailNoCompare, state.notFound());
        show(binding.detailExtras, !state.notFound());
        show(binding.detailRetry, state.error() != null && !state.notFound());
        binding.detailShare.setVisibility(detail == null ? View.INVISIBLE : View.VISIBLE);
        if (detail == null) {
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
        binding.detailDescription.setText(value(repo.description()));
        binding.detailSummary.setText(value(repo.repoSummary()));
        binding.detailStats.setText(getString(R.string.detail_stats, count(repo.stars()), count(repo.forks())));
        binding.detailIssues.setText(getString(R.string.detail_issues, count(repo.openIssues())));
        binding.detailLanguage.setText(getString(R.string.detail_language, value(repo.language())));
        binding.detailPlatforms.setText(getString(R.string.repo_platform, value(String.join("、", repo.displayPlatforms()))));
        binding.detailTopics.setText(getString(R.string.detail_topics, value(String.join("、", repo.topics()))));
        binding.detailLicense.setText(getString(R.string.detail_license, detail.licenseLabel()));
        binding.detailPushed.setText(getString(R.string.detail_pushed, value(repo.pushedAt().replace('T', ' '))));
        binding.detailRelease.setText(getString(R.string.detail_release, value(repo.latestReleaseTag())));
        binding.detailReleased.setText(getString(R.string.detail_released, value(repo.latestReleaseAt().replace('T', ' '))));
    }

    private String value(String text) { return or(text, getString(R.string.repo_missing)); }

    private String count(Integer n) {
        return n == null ? getString(R.string.repo_missing) : NumberFormat.getIntegerInstance().format(n);
    }

    void renderReadme(State<ReadmeSummary> state) {
        boolean empty = state.data() != null && state.data().summary().isEmpty();
        show(binding.readmeRetry, empty || state.error() != null);
        if (state.loading()) binding.readmeText.setText(R.string.detail_readme_loading);
        else if (state.error() != null) binding.readmeText.setText(state.error().display());
        else if (empty) binding.readmeText.setText(R.string.detail_readme_empty);
        else binding.readmeText.setText(state.data().summary());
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
