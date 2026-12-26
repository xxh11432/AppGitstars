package cn.gitstars.app.ui.login;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;

import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;

import com.google.android.material.progressindicator.LinearProgressIndicator;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.R;
import cn.gitstars.app.data.favorites.Favorites;
import cn.gitstars.app.data.favorites.FavoriteApi.Usage;
import cn.gitstars.app.ui.EcosystemRoutes;
import cn.gitstars.app.data.skills.SkillBookmarks;
import cn.gitstars.app.data.interview.LocalInterviewRepository;
import cn.gitstars.app.databinding.FragmentGuestBinding;
import cn.gitstars.app.databinding.ItemFavoriteBinding;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.ui.FavoriteActions;
import cn.gitstars.app.ui.MainActivity;
import cn.gitstars.app.ui.compare.BasketButton;
import cn.gitstars.app.ui.detail.RepoDetailActivity;
import cn.gitstars.app.ui.history.HistoryActivity;
import cn.gitstars.app.ui.widget.UiStyle;

import static cn.gitstars.app.ui.Views.show;

public final class GuestFragment extends Fragment {
    public GuestFragment() { super(R.layout.fragment_guest); }

    @Override public void onResume() {
        super.onResume();
        var cards = FragmentGuestBinding.bind(requireView()).ecosystem;
        var questions = new LocalInterviewRepository(requireContext());
        cards.skillHint.setText(getString(R.string.eco_skill_count, new SkillBookmarks(requireContext()).count()));
        cards.interviewHint.setText(getString(R.string.eco_iq_count, questions.mastered(), questions.total()));
        UiStyle.tabular(cards.skillHint);
        UiStyle.tabular(cards.interviewHint);
    }

    @Override public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        var binding = FragmentGuestBinding.bind(view);
        var accounts = GitStarsApp.from(view.getContext()).accounts();
        view.setSaveFromParentEnabled(false);
        ViewCompat.setAccessibilityHeading(binding.accountTitle, true);
        ViewCompat.setAccessibilityHeading(binding.favoritesHeading, true);
        Favorites store = accounts.favorites();
        binding.ecosystem.skillTitle.setText(R.string.eco_saved);
        binding.ecosystem.interviewTitle.setText(R.string.eco_progress);
        binding.ecosystem.skills.setOnClickListener(v -> EcosystemRoutes.skills(v.getContext()));
        binding.ecosystem.interview.setOnClickListener(v -> EcosystemRoutes.interview(v.getContext()));
        FavoriteActions actions = new FavoriteActions(accounts, getViewLifecycleOwner());
        binding.getRoot().refresh = () -> {
            store.refreshQuota();
            store.loadPage(1);
        };
        binding.refreshQuota.setOnClickListener(v -> store.refreshQuota());
        binding.refreshFavorites.setOnClickListener(v ->
                store.loadPage(store.pageError().isEmpty() ? 1 : store.requested()));
        binding.previous.setOnClickListener(v -> store.loadPage(store.page() - 1));
        binding.next.setOnClickListener(v -> store.loadPage(store.page() + 1));
        binding.login.setOnClickListener(v -> LoginActivity.open(v.getContext()));
        binding.retry.setOnClickListener(v -> accounts.restore());
        binding.logout.setOnClickListener(v -> accounts.logout());
        binding.manage.setOnClickListener(v -> HistoryActivity.open(requireContext()));
        binding.avatar.setOnClickListener(v -> {
            if (accounts.state().signedIn()) HistoryActivity.open(requireContext());
            else if (!accounts.state().restoring()) LoginActivity.open(v.getContext());
        });
        binding.browse.setOnClickListener(v -> {
            if (requireActivity() instanceof MainActivity main) main.openTab(R.id.discover);
        });
        binding.switchAccount.setOnClickListener(v -> {
            accounts.logout();
            LoginActivity.open(v.getContext());
        });
        accounts.changes().observe(getViewLifecycleOwner(), account -> {
            String nickname = store.profile() == null ? "" : store.profile().nickname();
            binding.eyebrow.setText(account.signedIn() ? R.string.library_synced : R.string.guest_title);
            binding.nickname.setText(account.signedIn() ? Json.or(nickname, getString(R.string.account_ready)) : "");
            // Remote avatars require an approved host and an account-scoped, memory-only loader.
            boolean hasName = account.signedIn() && !nickname.isEmpty();
            binding.avatar.setBackgroundResource(hasName ? R.drawable.bg_avatar_circle : R.drawable.library_guest_avatar);
            binding.avatar.setText(hasName ? UiStyle.monogram(nickname) : "");
            binding.avatar.setEnabled(!account.restoring());
            binding.avatar.setContentDescription(getString(account.signedIn() ? R.string.history_title : R.string.login));
            show(binding.member, account.signedIn());
            show(binding.favoritesPanel, account.signedIn());
            show(binding.welcomeCard, !account.signedIn());
            binding.intro.setText(Json.or(account.notice(), getString(account.restoring()
                    ? R.string.restoring : R.string.guest_intro)));
            binding.login.setEnabled(!account.restoring());
            show(binding.retry, account.retryRestore());
            if (!account.signedIn()) binding.getRoot().scrollTo(0, 0);
        });
        accounts.favoriteChanges().observe(getViewLifecycleOwner(), value -> render(binding, value, actions));
        accounts.basketChanges().observe(getViewLifecycleOwner(), names -> render(binding, store, actions));
    }

    private static void usage(LinearProgressIndicator bar, Usage usage) {
        boolean known = usage != null && usage.limit() > 0;
        show(bar, known);
        bar.setProgressCompat(known ? (int) Math.round(100 * Math.min(1d,
                (double) usage.used() / usage.limit())) : 0, false);
    }

    private static void languages(FragmentGuestBinding b, Favorites store) {
        var counts = new LinkedHashMap<String, Long>();
        for (String name : store.names()) {
            String language = store.language(name);
            if (!language.isEmpty() && store.entry(name).saved()) counts.merge(language, 1L, Long::sum);
        }
        b.languages.submit(counts, null);
        show(b.languages, !counts.isEmpty());
        b.languageHint.setText(store.profile() == null ? R.string.library_language_guest
                : store.page() == 0 ? R.string.library_language_prompt
                : counts.isEmpty() ? R.string.library_language_none
                : store.pages() > 1 ? R.string.library_language_page : R.string.library_language_all);
    }

    private void render(FragmentGuestBinding b, Favorites store, FavoriteActions actions) {
        b.favoriteRows.removeAllViews();
        b.favoriteCount.setText(R.string.library_unavailable);
        b.chatUsage.setText(R.string.library_unavailable);
        b.compareUsage.setText(R.string.library_unavailable);
        b.quotaUsage.setText("");
        b.quotaError.setText(store.quotaError());
        b.favoritesStatus.setText("");
        b.pageNumber.setText("");
        languages(b, store);
        var quota = store.profile() == null ? null : store.profile().quota();
        usage(b.chatBar, quota == null ? null : quota.chat());
        usage(b.compareBar, quota == null ? null : quota.compare());
        if (store.profile() == null) return;
        if (quota == null) b.quotaUsage.setText(R.string.quota_empty);
        else {
            b.chatUsage.setText(getString(R.string.library_quota_metric, quota.chat().used(), quota.chat().limit()));
            b.compareUsage.setText(getString(R.string.library_quota_metric, quota.compare().used(), quota.compare().limit()));
            b.quotaUsage.setText(getString(R.string.quota_used,
                    quota.resetAt().format(DateTimeFormatter.ofPattern("MM-dd HH:mm xxx"))));
        }
        show(b.quotaError, !store.quotaError().isEmpty());
        b.refreshQuota.setEnabled(!store.refreshingQuota());
        b.refreshQuota.setText(store.refreshingQuota() ? R.string.rank_refreshing : R.string.quota_refresh);
        b.refreshFavorites.setEnabled(!store.loadingPage());
        b.refreshFavorites.setText(!store.pageError().isEmpty() ? R.string.retry
                : store.requested() == 0 ? R.string.favorites_open : R.string.favorites_refresh);
        boolean failed = !store.pageError().isEmpty();
        boolean loaded = store.page() > 0 && !store.loadingPage() && !failed;
        // Favorites exposes only the current page. Never label a partial list as a total.
        if (loaded && store.pages() == 1 && store.names().stream().allMatch(name -> store.entry(name).saved())) {
            b.favoriteCount.setText(NumberFormat.getIntegerInstance().format(store.names().size()));
        }
        show(b.empty, loaded && store.names().isEmpty());
        show(b.loading, store.loadingPage() && store.names().isEmpty());
        if (store.loadingPage()) b.favoritesStatus.setText(R.string.favorites_loading);
        else if (failed) b.favoritesStatus.setText(store.pageError());
        else if (!loaded) b.favoritesStatus.setText(R.string.library_favorites_intro);
        b.favoritesStatus.setTextColor(requireContext().getColor(failed ? R.color.gs_err : R.color.gs_sub));
        b.favoritesStatus.setBackgroundResource(failed ? R.drawable.bg_pill_err : R.drawable.bg_card_subtle);
        show(b.favoritesStatus, b.favoritesStatus.length() > 0);
        show(b.pages, store.pages() > 1);
        b.pageNumber.setText(getString(R.string.favorites_page, store.page(), store.pages()));
        b.previous.setEnabled(!store.loadingPage() && store.page() > 1);
        b.next.setEnabled(!store.loadingPage() && store.page() < store.pages());
        long generation = store.generation();
        for (String name : store.names()) {
            var entry = store.entry(name);
            if (entry.status() != null && !entry.saved()) continue;
            var row = ItemFavoriteBinding.inflate(getLayoutInflater(), b.favoriteRows, false);
            row.monogram.setText(UiStyle.monogram(name));
            row.monogram.setBackgroundTintList(ColorStateList.valueOf(UiStyle.avatarBackground(requireContext(), name)));
            row.monogram.setTextColor(UiStyle.avatarForeground(requireContext(), name));
            row.favoriteLanguage.setText(store.language(name));
            show(row.favoriteLanguage, row.favoriteLanguage.length() > 0);
            row.repoName.setText(name);
            row.favoriteDescription.setText(store.summary(name));
            show(row.favoriteDescription, row.favoriteDescription.length() > 0);
            row.repoName.setOnClickListener(v -> {
                if (store.generation() == generation) RepoDetailActivity.open(requireContext(), name);
            });
            actions.render(row.actions, name, FavoriteActions.Place.LIST);
            row.actions.favoriteNote.setBackgroundResource(R.drawable.library_note);
            row.actions.favoriteNote.setTextColor(requireContext().getColor(R.color.gs_sub));
            BasketButton.bind(row.favoriteCompare, store.repoId(name), name, null);
            b.favoriteRows.addView(row.getRoot());
        }
    }
}
