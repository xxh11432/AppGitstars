package cn.gitstars.app.ui.login;

import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import java.time.format.DateTimeFormatter;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.R;
import cn.gitstars.app.data.favorites.Favorites;
import cn.gitstars.app.databinding.FragmentGuestBinding;
import cn.gitstars.app.databinding.ItemFavoriteBinding;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.ui.FavoriteActions;
import cn.gitstars.app.ui.compare.BasketButton;
import cn.gitstars.app.ui.detail.RepoDetailActivity;
import cn.gitstars.app.ui.history.HistoryActivity;

import static cn.gitstars.app.ui.Views.show;

public final class GuestFragment extends Fragment {
    public GuestFragment() { super(R.layout.fragment_guest); }

    @Override public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        var binding = FragmentGuestBinding.bind(view);
        var accounts = GitStarsApp.from(view.getContext()).accounts();
        view.setSaveFromParentEnabled(false);
        Favorites store = accounts.favorites();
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
        binding.history.setOnClickListener(v -> HistoryActivity.open(requireContext()));
        binding.switchAccount.setOnClickListener(v -> {
            accounts.logout();
            LoginActivity.open(v.getContext());
        });
        accounts.changes().observe(getViewLifecycleOwner(), account -> {
            String nickname = Json.or(store.profile() == null ? "" : store.profile().nickname(),
                    getString(R.string.account_ready));
            binding.accountTitle.setText(account.signedIn() ? nickname : getString(R.string.guest_title));
            // Remote avatars require an approved host and an account-scoped, memory-only loader.
            binding.avatar.setText(account.signedIn() ? nickname.substring(0, nickname.offsetByCodePoints(0, 1)) : "");
            show(binding.avatar, account.signedIn());
            show(binding.member, account.signedIn());
            show(binding.intro, !account.signedIn());
            binding.intro.setText(Json.or(account.notice(), getString(account.restoring()
                    ? R.string.restoring : R.string.guest_intro)));
            show(binding.login, !account.signedIn());
            binding.login.setEnabled(!account.restoring());
            show(binding.retry, account.retryRestore());
            show(binding.logout, account.signedIn());
            if (!account.signedIn()) binding.getRoot().scrollTo(0, 0);
        });
        accounts.favoriteChanges().observe(getViewLifecycleOwner(), value -> render(binding, value, actions));
        accounts.basketChanges().observe(getViewLifecycleOwner(), names -> render(binding, store, actions));
    }

    private void render(FragmentGuestBinding b, Favorites store, FavoriteActions actions) {
        b.favoriteRows.removeAllViews();
        b.quotaUsage.setText("");
        b.quotaError.setText(store.quotaError());
        b.favoritesStatus.setText("");
        b.pageNumber.setText("");
        if (store.profile() == null) return;
        var quota = store.profile().quota();
        b.quotaUsage.setText(quota == null ? getString(R.string.quota_empty) :
                getString(R.string.quota_used, quota.chat().used(), quota.chat().limit(),
                        quota.compare().used(), quota.compare().limit(),
                        quota.resetAt().format(DateTimeFormatter.ofPattern("MM-dd HH:mm xxx"))));
        show(b.quotaError, !store.quotaError().isEmpty());
        b.refreshQuota.setEnabled(!store.refreshingQuota());
        b.refreshQuota.setText(store.refreshingQuota() ? R.string.rank_refreshing : R.string.quota_refresh);
        b.refreshFavorites.setEnabled(!store.loadingPage());
        b.refreshFavorites.setText(!store.pageError().isEmpty() ? R.string.retry
                : store.requested() == 0 ? R.string.favorites_open : R.string.favorites_refresh);
        if (store.loadingPage()) b.favoritesStatus.setText(R.string.favorites_loading);
        else if (!store.pageError().isEmpty()) b.favoritesStatus.setText(store.pageError());
        else if (store.page() > 0 && store.names().isEmpty()) b.favoritesStatus.setText(R.string.favorites_empty);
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
            row.repoName.setText(name);
            row.repoName.setOnClickListener(v -> {
                if (store.generation() == generation) RepoDetailActivity.open(requireContext(), name);
            });
            actions.render(row.actions, name, FavoriteActions.Place.LIST);
            BasketButton.bind(row.favoriteCompare, store.repoId(name), name, null);
            b.favoriteRows.addView(row.getRoot());
        }
    }
}
