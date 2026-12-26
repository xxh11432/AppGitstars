package cn.gitstars.app.ui.discover;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

import cn.gitstars.app.R;
import cn.gitstars.app.data.explore.ExploreQuery;
import cn.gitstars.app.data.explore.ExploreQuery.Filter;
import cn.gitstars.app.data.explore.ExploreRepository;
import cn.gitstars.app.databinding.SheetCollectionBinding;
import cn.gitstars.app.ui.Views;
import cn.gitstars.app.ui.detail.RepoDetailActivity;

/** A curated query against the public catalog. Each open sheet owns and cancels its own request. */
public final class CollectionSheet extends BottomSheetDialogFragment {
    enum Topic {
        AGENT(R.string.collection_agent, "agent", R.color.gs_sage_bg, R.color.gs_sage_fg),
        BACKEND(R.string.collection_backend, "backend", R.color.gs_navy_bg, R.color.gs_navy_fg),
        FULLSTACK(R.string.collection_fullstack, "fullstack", R.color.gs_clay_bg, R.color.gs_clay_fg),
        SKILL(R.string.collection_skill, "", R.color.gs_teal_bg, R.color.gs_teal_fg);

        final int title, bg, fg;
        final String track;

        Topic(int title, String track, int bg, int fg) {
            this.title = title;
            this.track = track;
            this.bg = bg;
            this.fg = fg;
        }

        ExploreQuery query() {
            return ExploreQuery.DEFAULT.change(Filter.POOL, this == SKILL ? "skill" : "learnable")
                    .change(Filter.TRACK, track);
        }
    }

    private ExploreRepository catalog;

    static CollectionSheet create(Topic topic) {
        var sheet = new CollectionSheet();
        Bundle args = new Bundle();
        args.putString("topic", topic.name());
        sheet.setArguments(args);
        return sheet;
    }

    @Override public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup parent,
                                       @Nullable Bundle state) {
        var b = SheetCollectionBinding.inflate(inflater, parent, false);
        Topic topic = Topic.valueOf(requireArguments().getString("topic"));
        b.title.setText(topic.title);
        b.close.setOnClickListener(v -> dismiss());
        var cards = new RepoCardAdapter(false, repo -> RepoDetailActivity.open(requireContext(), repo.fullName()));
        cards.bindFavorites(requireContext(), getViewLifecycleOwner());
        b.rows.setLayoutManager(new LinearLayoutManager(requireContext()));
        b.rows.setItemAnimator(null);
        b.rows.setAdapter(cards);
        catalog = ExploreRepository.create(requireActivity().getApplication(), result -> {
            cards.submitRepos(result.items());
            boolean failed = !result.error().isEmpty();
            boolean empty = result.items().isEmpty();
            Views.show(b.status, failed || result.loading() || empty);
            b.status.setBackgroundResource(failed ? R.drawable.bg_pill_err : R.drawable.bg_card_subtle);
            b.status.setTextColor(requireContext().getColor(failed ? R.color.gs_err : R.color.gs_sub));
            b.status.setCompoundDrawablesRelativeWithIntrinsicBounds(failed ? R.drawable.ic_alert : 0, 0, 0, 0);
            b.status.setText(failed ? result.error() : getString(result.loading()
                    ? R.string.explore_loading : R.string.explore_empty));
            Views.show(b.more, !result.loading() && (failed || result.more()));
            b.more.setText(failed ? R.string.retry : R.string.explore_more);
            b.more.setOnClickListener(v -> {
                if (failed) catalog.retry();
                else catalog.next();
            });
        }, ignored -> {});
        catalog.apply(topic.query());
        return b.getRoot();
    }

    @Override public void onStart() {
        super.onStart();
        BottomSheetDialog dialog = (BottomSheetDialog) requireDialog();
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
    }

    @Override public void onDestroyView() {
        catalog.close();
        super.onDestroyView();
    }
}
