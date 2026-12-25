package cn.gitstars.app.ui.discover;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.text.DateFormat;
import java.util.Date;

import cn.gitstars.app.R;
import cn.gitstars.app.data.repo.Rank;
import cn.gitstars.app.data.repo.RankRepository.State;
import cn.gitstars.app.databinding.FragmentDiscoverBinding;
import cn.gitstars.app.ui.Views;
import cn.gitstars.app.ui.detail.RepoDetailActivity;

public final class DiscoverFragment extends Fragment {
    @Override public void onStart() {
        super.onStart();
        new ViewModelProvider(this).get(DiscoverViewModel.class).resume();
    }

    @NonNull @Override public View onCreateView(@NonNull LayoutInflater inflater,
                                               @Nullable ViewGroup parent, @Nullable Bundle state) {
        RecyclerView list = new RecyclerView(requireContext());
        list.setId(R.id.rankList);
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        // Scroll the controls with the list so they cannot crowd out cards on short or zoomed displays.
        FragmentDiscoverBinding header = FragmentDiscoverBinding.inflate(inflater, list, false);
        DiscoverViewModel model = new ViewModelProvider(this).get(DiscoverViewModel.class);
        RepoCardAdapter cards = new RepoCardAdapter(true, repo -> {
            if (repo != null) RepoDetailActivity.open(requireContext(), repo.fullName());
        });
        cards.bindFavorites(requireContext(), getViewLifecycleOwner());
        list.setAdapter(new ConcatAdapter(new Header(header.getRoot()), cards));
        header.refresh.setOnClickListener(view -> model.refresh());
        header.rankRetry.setOnClickListener(view -> model.refresh());
        for (Rank rank : Rank.values()) {
            View tab = header.rankGroup.getChildAt(rank.ordinal());
            tab.setOnClickListener(view -> model.select(rank));
        }
        list.addOnItemTouchListener(new PullToRefresh(header, model));
        model.state().observe(getViewLifecycleOwner(), value -> {
            render(header, value);
            if (value.data() == null) {
                cards.submitList(null);
            } else {
                cards.submitRepos(value.data().items());
            }
        });
        return list;
    }

    private void render(FragmentDiscoverBinding header, State value) {
        View selected = header.rankGroup.getChildAt(value.rank().ordinal());
        if (header.rankGroup.getCheckedButtonId() != selected.getId()) {
            header.rankGroup.check(selected.getId());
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
        boolean failed = !value.error().isEmpty();
        boolean cachedFailure = failed && value.cached();
        boolean empty = value.data() != null && value.data().items().isEmpty();
        Views.show(header.rankRetry, failed && value.data() == null);
        Views.show(header.message, failed || (empty && !value.loading()));
        if (failed) {
            header.message.setTextColor(ContextCompat.getColor(requireContext(), R.color.danger));
            header.message.setText(cachedFailure ? getString(R.string.rank_failed, value.error()) : value.error());
        } else if (empty) {
            header.message.setTextColor(ContextCompat.getColor(requireContext(), R.color.secondary));
            header.message.setText(R.string.rank_empty);
        }
        Views.show(header.updated, value.data() != null || value.loading());
        if (value.data() == null) {
            header.updated.setText(R.string.rank_loading);
        } else {
            String time = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                    .format(new Date(value.data().fetchedAt()));
            int format = cachedFailure ? R.string.rank_offline
                    : value.cached() ? R.string.rank_cached : R.string.rank_time;
            String stamp = getString(format, time);
            header.updated.setText(value.loading() ? getString(R.string.rank_refreshing) + " · " + stamp : stamp);
        }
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
