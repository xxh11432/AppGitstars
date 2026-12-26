package cn.gitstars.app.ui.discover;

import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.text.DateFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.R;
import cn.gitstars.app.ui.widget.RepoAvatarLoader;
import cn.gitstars.app.data.explore.ExploreQuery.Filter;
import cn.gitstars.app.data.repo.Rank;
import cn.gitstars.app.data.repo.RankRepository.State;
import cn.gitstars.app.data.repo.Repo;
import cn.gitstars.app.databinding.FragmentDiscoverBinding;
import cn.gitstars.app.databinding.ItemCollectionBinding;
import cn.gitstars.app.databinding.ItemSkillPreviewBinding;
import cn.gitstars.app.ui.EcosystemRoutes;
import cn.gitstars.app.ui.FavoriteActions;
import cn.gitstars.app.ui.MainActivity;
import cn.gitstars.app.ui.Views;
import cn.gitstars.app.ui.detail.RepoDetailActivity;
import cn.gitstars.app.ui.discover.DiscoverViewModel.Scenario;
import cn.gitstars.app.ui.explore.ExploreFragment;

public final class DiscoverFragment extends Fragment {
    @Override public void onStart() {
        super.onStart();
        new ViewModelProvider(this).get(DiscoverViewModel.class).resume();
    }

    @NonNull @Override public View onCreateView(@NonNull LayoutInflater inflater,
                                               @Nullable ViewGroup parent, @Nullable Bundle state) {
        RecyclerView list = new RecyclerView(requireContext());
        list.setId(R.id.rankList);
        if (!ValueAnimator.areAnimatorsEnabled()) list.setItemAnimator(null);
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        // Scroll the controls with the list so they cannot crowd out cards on short or zoomed displays.
        FragmentDiscoverBinding header = FragmentDiscoverBinding.inflate(inflater, list, false);
        DiscoverViewModel model = new ViewModelProvider(this).get(DiscoverViewModel.class);
        RepoCardAdapter cards = new RepoCardAdapter(true, repo -> {
            if (repo != null) RepoDetailActivity.open(requireContext(), repo.fullName());
        });
        cards.bindFavorites(requireContext(), getViewLifecycleOwner());
        list.setAdapter(new ConcatAdapter(new Header(header.getRoot()), cards));
        LocalDate today = LocalDate.now();
        header.eyebrow.setText(getString(R.string.discover_date, today.getMonthValue(), today.getDayOfMonth()));
        ViewCompat.setAccessibilityHeading(header.rankTitle, true);
        header.discoverSearch.setOnClickListener(view -> {
            if (getActivity() instanceof MainActivity main) main.openTab(R.id.explore);
        });
        header.discoverAccount.setOnClickListener(view -> {
            if (getActivity() instanceof MainActivity main) main.openTab(R.id.profile);
        });
        header.hero.setup(header.heroProgress, model::slide);
        dashboard(header, model);
        GitStarsApp.from(requireContext()).accounts().basketChanges().observe(getViewLifecycleOwner(),
                names -> header.hero.refreshBasket());
        header.refresh.setOnClickListener(view -> model.refresh());
        header.rankRetry.setOnClickListener(view -> model.refresh());
        for (Rank rank : Rank.values()) {
            View tab = header.rankGroup.getChildAt(rank.ordinal());
            tab.setOnClickListener(view -> model.select(rank));
        }
        for (Scenario scenario : Scenario.values()) {
            header.scenarios.getChildAt(scenario.ordinal()).setOnClickListener(v -> {
                model.filter(scenario);
                filter(header, cards, model.state().getValue(), scenario);
            });
        }
        header.resetScenario.setOnClickListener(v -> {
            header.filterAll.performClick();
            header.filterScroll.scrollTo(0, 0);
        });
        list.addOnItemTouchListener(new PullToRefresh(header, model));
        model.state().observe(getViewLifecycleOwner(), value -> {
            render(header, value, model.slide());
            filter(header, cards, value, model.scenario());
        });
        return list;
    }

    private void dashboard(FragmentDiscoverBinding header, DiscoverViewModel model) {
        var context = requireContext();
        header.ecosystem.skills.setOnClickListener(v -> EcosystemRoutes.skills(context));
        header.ecosystem.interview.setOnClickListener(v -> EcosystemRoutes.interview(context));
        header.allSkills.setOnClickListener(v -> EcosystemRoutes.skills(context));
        model.languages.observe(getViewLifecycleOwner(), filters -> {
            if (filters.meta() == null) {
                Views.show(header.pulse, false);
                return;
            }
            var counts = new LinkedHashMap<String, Long>();
            for (var facet : filters.meta().options(Filter.LANGUAGE)) {
                if (facet.count() > 0) counts.put(facet.value(Filter.LANGUAGE), facet.count());
            }
            Views.show(header.pulse, !counts.isEmpty());
            header.languageStrip.submit(counts, language -> ExploreFragment.openLanguage(this, language));
        });
        for (var topic : CollectionSheet.Topic.values()) {
            var tile = ItemCollectionBinding.inflate(getLayoutInflater(), header.collections, false);
            tile.title.setText(topic.title);
            tile.title.setTextColor(context.getColor(topic.fg));
            tile.open.setTextColor(context.getColor(topic.fg));
            tile.getRoot().setBackgroundTintList(ColorStateList.valueOf(context.getColor(topic.bg)));
            tile.getRoot().setOnClickListener(v -> {
                if (getChildFragmentManager().findFragmentByTag("collection") == null) {
                    CollectionSheet.create(topic).show(getChildFragmentManager(), "collection");
                }
            });
            header.collections.addView(tile.getRoot());
        }
        var accounts = GitStarsApp.from(context).accounts();
        var actions = new FavoriteActions(accounts, getViewLifecycleOwner());
        var previews = new LinkedHashMap<String, ItemSkillPreviewBinding>();
        accounts.favoriteChanges().observe(getViewLifecycleOwner(), ignored ->
                previews.forEach((key, b) -> actions.render(b.actions, key, FavoriteActions.Place.CARD)));
        accounts.changes().observe(getViewLifecycleOwner(), state -> {
            if (state.signedIn()) accounts.favorites().checkCards(new ArrayList<>(previews.keySet()));
        });
        model.skills.observe(getViewLifecycleOwner(), results -> {
            if (results.loading()) return;
            header.skillPreview.removeAllViews();
            previews.clear();
            for (Repo repo : results.items()) {
                if (previews.size() == 8) break;
                var tile = ItemSkillPreviewBinding.inflate(getLayoutInflater(), header.skillPreview, false);
                String key = repo.fullName();
                RepoAvatarLoader.bind(tile.avatar, key, false);
                tile.name.setText(RepoPresentation.name(repo));
                tile.kind.setText(RepoPresentation.skillKind(context, repo.skillKind()));
                Views.show(tile.kind, tile.kind.length() > 0);
                tile.stats.setText(getString(R.string.discover_meta, RepoPresentation.stars(repo.stars()),
                        repo.language().isEmpty() ? getString(R.string.repo_no_language) : repo.language()));
                tile.getRoot().setOnClickListener(v -> RepoDetailActivity.open(context, key));
                actions.render(tile.actions, key, FavoriteActions.Place.CARD);
                previews.put(key, tile);
                header.skillPreview.addView(tile.getRoot());
            }
            Views.show(header.skillSection, !previews.isEmpty());
            accounts.favorites().checkCards(new ArrayList<>(previews.keySet()));
        });
    }

    private void render(FragmentDiscoverBinding header, State value, int slide) {
        View selected = header.rankGroup.getChildAt(value.rank().ordinal());
        if (!selected.isSelected()) {
            for (int i = 0; i < header.rankGroup.getChildCount(); i++) {
                TextView tab = (TextView) header.rankGroup.getChildAt(i);
                tab.setSelected(tab == selected);
                tab.setTypeface(Typeface.DEFAULT, tab == selected ? Typeface.BOLD : Typeface.NORMAL);
            }
            header.rankScroll.post(() -> header.rankScroll.scrollTo(
                    (selected.getLeft() + selected.getRight() - header.rankScroll.getWidth()) / 2, 0));
        }
        header.rule.setText(switch (value.rank()) {
            case TOTAL -> R.string.rank_total_rule;
            case WEEKLY -> R.string.rank_weekly_rule;
            case MONTHLY -> R.string.rank_monthly_rule;
            case ACTIVE -> R.string.rank_active_rule;
            case NEW -> R.string.rank_new_rule;
        });
        header.refresh.setEnabled(!value.loading());
        Views.show(header.loading, value.loading());
        boolean empty = value.data() == null || value.data().items().isEmpty();
        boolean skeleton = value.loading() || (empty && value.data() != null);
        Views.show(header.heroSkeleton, skeleton);
        Views.show(header.cardSkeleton, empty && value.loading());
        header.hero.submit(empty || value.loading() ? Collections.emptyList() : value.data().items(), slide);
        boolean failed = !value.error().isEmpty();
        // Keep the weighted middle column so the refresh control always stays at the end.
        header.updated.setVisibility(!value.cached() && (value.data() != null || value.loading())
                ? View.VISIBLE : View.INVISIBLE);
        Views.show(header.status, value.cached() || (failed && value.data() != null));
        if (value.cached()) {
            String time = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                    .format(new Date(value.data().fetchedAt()));
            String stamp = getString(failed ? R.string.rank_offline : R.string.rank_cached, time);
            if (failed) stamp += "\n" + getString(R.string.rank_failed, value.error());
            if (value.loading()) stamp = getString(R.string.rank_refreshing) + " · " + stamp;
            header.status.setText(stamp);
        } else if (value.data() != null) {
            String time = DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(value.data().fetchedAt()));
            header.updated.setText(getString(R.string.rank_time, time));
            header.status.setText(value.error());
        } else {
            header.updated.setText(R.string.rank_loading);
        }
    }

    private void filter(FragmentDiscoverBinding header, RepoCardAdapter cards, State value, Scenario scenario) {
        for (int i = 0; i < header.scenarios.getChildCount(); i++) {
            TextView chip = (TextView) header.scenarios.getChildAt(i);
            boolean selected = i == scenario.ordinal();
            chip.setSelected(selected);
            chip.setTextColor(requireContext().getColor(selected ? R.color.gs_on_ink : R.color.gs_sub));
        }
        List<RepoCardAdapter.Card> shown = new ArrayList<>();
        if (value.data() != null) {
            List<Repo> repos = value.data().items();
            for (int i = 0; i < repos.size(); i++) {
                Repo repo = repos.get(i);
                if (scenario.matches(repo)) shown.add(new RepoCardAdapter.Card(repo, i + 1));
            }
        }
        cards.submitList(shown.isEmpty() ? null : shown);
        boolean notice = shown.isEmpty() && !value.loading();
        Views.show(header.notice, notice);
        if (!notice) return;
        boolean failed = value.data() == null && !value.error().isEmpty();
        boolean filtered = value.data() != null && !value.data().items().isEmpty();
        Views.show(header.rankRetry, !filtered);
        Views.show(header.resetScenario, filtered);
        header.message.setTextColor(requireContext().getColor(failed ? R.color.gs_err : R.color.gs_sub));
        header.message.setText(failed ? value.error()
                : getString(filtered ? R.string.discover_no_matches : R.string.rank_empty));
    }

    private static final class Header extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private final View view;
        Header(View view) { this.view = view; }
        @Override public int getItemCount() { return 1; }
        @NonNull @Override public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            return new RecyclerView.ViewHolder(view) {};
        }
        @Override public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {}
    }

    private static final class PullToRefresh extends RecyclerView.SimpleOnItemTouchListener {
        private final FragmentDiscoverBinding header;
        private final DiscoverViewModel model;
        private final float threshold;
        private float startX, startY;
        private boolean tracking, armed;

        PullToRefresh(FragmentDiscoverBinding header, DiscoverViewModel model) {
            this.header = header;
            this.model = model;
            threshold = 80 * header.getRoot().getResources().getDisplayMetrics().density;
        }

        @Override public boolean onInterceptTouchEvent(@NonNull RecyclerView list, @NonNull MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    startX = event.getX();
                    startY = event.getY();
                    tracking = !list.canScrollVertically(-1) && header.refresh.isEnabled();
                }
                case MotionEvent.ACTION_MOVE -> {
                    float dy = event.getY() - startY;
                    boolean ready = tracking && dy > threshold && dy > Math.abs(event.getX() - startX);
                    if (armed != ready) {
                        armed = ready;
                        header.refresh.setText(armed ? R.string.rank_release : R.string.rank_refresh);
                    }
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    tracking = false;
                    if (armed) {
                        armed = false;
                        header.refresh.setText(R.string.rank_refresh);
                        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                            model.refresh();
                            return true;
                        }
                    }
                }
            }
            return false;
        }
    }
}
