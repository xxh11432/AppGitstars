package cn.gitstars.app.ui.explore;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.TextViewCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.Chip;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.Collections;

import cn.gitstars.app.R;
import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.ui.EcosystemRoutes;
import cn.gitstars.app.data.explore.ExploreQuery.Filter;
import cn.gitstars.app.data.explore.ExploreQuery;
import cn.gitstars.app.data.explore.ExploreRepository;
import cn.gitstars.app.data.explore.Meta;
import cn.gitstars.app.databinding.FragmentExploreBinding;
import cn.gitstars.app.databinding.ItemExploreControlsBinding;
import cn.gitstars.app.databinding.ItemExploreStatusBinding;
import cn.gitstars.app.ui.Views;
import cn.gitstars.app.ui.MainActivity;
import cn.gitstars.app.ui.detail.RepoDetailActivity;
import cn.gitstars.app.ui.discover.RepoCardAdapter;
import cn.gitstars.app.ui.match.MatchActivity;

import static cn.gitstars.app.ui.Views.show;

public final class ExploreFragment extends Fragment {
    private AlertDialog sortPicker;
    private ExploreRepository.Results rendered;
    private Meta meta;

    public ExploreFragment() { super(R.layout.fragment_explore); }

    public static void openLanguage(Fragment source, String language) {
        Bundle args = new Bundle();
        args.putString("language", language);
        source.getParentFragmentManager().setFragmentResult("catalogLanguage", args);
        ((MainActivity) source.requireActivity()).openTab(R.id.explore);
    }

    @Override public void onStart() {
        super.onStart();
        ExploreViewModel.from(this).repository.loadMeta(false);
    }

    @Override public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        FragmentExploreBinding binding = FragmentExploreBinding.bind(view);
        ExploreViewModel model = ExploreViewModel.from(this);
        ExploreRepository repository = model.repository;
        RecyclerView list = binding.exploreList;
        LinearLayoutManager layout = new LinearLayoutManager(requireContext());
        list.setLayoutManager(layout);
        list.setItemAnimator(null);
        LayoutInflater inflater = getLayoutInflater();
        var header = ItemExploreControlsBinding.inflate(inflater, list, false);
        // Pin the heading with the search field while scenarios and sorts scroll with results.
        header.getRoot().removeView(header.exploreHeading);
        binding.exploreTop.addView(header.exploreHeading);
        var footer = ItemExploreStatusBinding.inflate(inflater, list, false);
        RepoCardAdapter cards = new RepoCardAdapter(false, repo -> {
            if (repo != null) RepoDetailActivity.open(requireContext(), repo.fullName());
        });
        cards.bindFavorites(requireContext(), getViewLifecycleOwner());
        list.setAdapter(new ConcatAdapter(new Row(header.getRoot()), cards, new Row(footer.getRoot())));
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(@NonNull RecyclerView view, int dx, int dy) {
                if (dy > 0 && layout.findLastVisibleItemPosition() >= cards.getItemCount() - 2) {
                    repository.next();
                }
            }
        });

        var input = binding.exploreInput;
        Views.text(input, repository.query().keyword());
        getParentFragmentManager().setFragmentResultListener("catalogLanguage", getViewLifecycleOwner(),
                (key, args) -> {
                    repository.apply(ExploreQuery.DEFAULT.change(ExploreQuery.Filter.LANGUAGE, args.getString("language")));
                    Views.text(input, "");
                    layout.scrollToPositionWithOffset(0, 0);
                });
        show(binding.exploreClear, input.length() > 0);
        Views.watch(input, text -> {
            show(binding.exploreClear, !text.isEmpty());
            repository.edit(text);
        });
        binding.exploreClear.setOnClickListener(v -> input.setText(""));
        binding.exploreSubmit.setOnClickListener(v -> {
            hideKeyboard(input);
            repository.submit();
        });
        input.setOnEditorActionListener((v, action, event) -> {
            if (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER) {
                if (event.getAction() == KeyEvent.ACTION_UP) binding.exploreSubmit.performClick();
                return true;
            }
            return action == EditorInfo.IME_ACTION_SEARCH && binding.exploreSubmit.performClick();
        });

        for (String keyword : new String[]{"Agent", "MCP", "RAG", "Spring Boot", "Go"}) {
            hot(header, keyword, v -> {
                hideKeyboard(input);
                repository.apply(repository.query().search(keyword));
                Views.text(input, keyword);
            });
        }
        hot(header, getString(R.string.eco_skills), v -> EcosystemRoutes.skills(v.getContext()));
        hot(header, getString(R.string.eco_interview), v -> EcosystemRoutes.interview(v.getContext()));
        GitStarsApp.from(requireContext()).accounts().basketChanges().observe(getViewLifecycleOwner(), names -> {
            show(header.basketPreview, !names.isEmpty());
            header.basketPreview.setText(names.isEmpty() ? "" : getString(R.string.explore_preview,
                    String.join("  ·  ", names)));
            header.basketPreview.setOnClickListener(v -> ((MainActivity) requireActivity()).openTab(R.id.compare));
        });
        bento(header, binding, repository);
        header.exploreFilter.setOnClickListener(v -> {
            hideKeyboard(input);
            if (getChildFragmentManager().findFragmentByTag("filters") == null) {
                new ExploreFilterSheet().show(getChildFragmentManager(), "filters");
            }
        });
        header.exploreReset.setOnClickListener(v ->
                repository.apply(repository.query().withFilters(Collections.emptyMap())));
        header.exploreSort.setOnClickListener(v -> {
            hideKeyboard(input);
            sortPicker = new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.explore_sort)
                    .setSingleChoiceItems(R.array.explore_sorts, repository.query().sort().ordinal(),
                            (dialog, index) -> {
                                ExploreQuery query = repository.query();
                                repository.apply(query.sorted(ExploreQuery.Sort.values()[index], query.ascending()));
                                dialog.dismiss();
                            })
                    .setNegativeButton(R.string.explore_cancel, null).show();
        });
        header.exploreOrder.setOnClickListener(v -> {
            ExploreQuery query = repository.query();
            repository.apply(query.sorted(query.sort(), !query.ascending()));
        });
        header.exploreMeta.exploreMetaRetry.setOnClickListener(v -> repository.loadMeta(true));
        model.filters.observe(getViewLifecycleOwner(), value -> {
            header.exploreMeta.exploreMetaMessage.setText(value.error());
            show(header.exploreMeta.getRoot(), !value.error().isEmpty());
            if (meta != value.meta()) {
                meta = value.meta();
                bento(header, binding, repository);
                chips(header, repository);
            }
        });
        model.results.observe(getViewLifecycleOwner(), value -> {
            if (rendered == null || !value.query().equals(rendered.query())) {
                show(header.exploreScenarios, value.query().keyword().isEmpty() && value.query().filters().isEmpty());
                String sort = getResources().getStringArray(R.array.explore_sorts)[value.query().sort().ordinal()];
                header.exploreSort.setText(sort);
                header.exploreSort.setContentDescription(getString(R.string.explore_sort_label, sort));
                String order = getString(value.query().ascending() ? R.string.explore_asc : R.string.explore_desc);
                header.exploreOrder.setText(order);
                header.exploreOrder.setContentDescription(getString(R.string.explore_toggle, order));
                if (rendered == null || !rendered.query().filters().equals(value.query().filters())) {
                    chips(header, repository);
                }
            }
            if (rendered == null || value.items() != rendered.items()) {
                if (value.items().isEmpty()) cards.submitList(null);
                else cards.submitRepos(value.items());
            }
            if (rendered != null && value.loading() && value.items().isEmpty()) {
                layout.scrollToPositionWithOffset(0, 0);
            }
            status(footer, value, repository, binding);
            rendered = value;
        });
    }

    private void hot(ItemExploreControlsBinding header, String label, View.OnClickListener listener) {
        Chip chip = new Chip(requireContext());
        ExploreFilterSheet.styleChip(chip, false);
        chip.setText(label);
        chip.setOnClickListener(listener);
        header.hotQueries.addView(chip);
    }

    private void bento(ItemExploreControlsBinding h, FragmentExploreBinding b, ExploreRepository repository) {
        record Tile(View view, TextView count, Filter filter, String value) {}
        Tile[] tiles = {
            new Tile(h.explorePrivacy, h.countPrivacy, Filter.LANGUAGE, getString(R.string.bento_privacy)),
            new Tile(h.exploreAndroid, h.countAndroid, Filter.LANGUAGE, getString(R.string.bento_android)),
            new Tile(h.exploreAgent, h.countAgent, Filter.CATEGORY, getString(R.string.bento_agent)),
            new Tile(h.exploreServer, h.countServer, Filter.CATEGORY, getString(R.string.bento_server)),
            new Tile(h.exploreCli, h.countCli, Filter.POOL, "skill"),
            new Tile(h.exploreWeb, h.countWeb, Filter.CATEGORY, getString(R.string.bento_web))
        };
        for (Tile tile : tiles) {
            tile.view.setOnClickListener(v -> {
                hideKeyboard(b.exploreInput);
                repository.apply(repository.query().change(tile.filter, tile.value));
            });
            show(tile.count, false);
            if (meta == null) continue;
            Filter key = tile.filter;
            if (key == Filter.POOL && meta.options(key).isEmpty()) key = Filter.CATEGORY;
            String value = key == tile.filter ? tile.value : getString(R.string.bento_cli);
            for (var facet : meta.options(key)) {
                if (!facet.value(key).equals(value)) continue;
                tile.count.setText(getString(R.string.bento_count, facet.count()));
                show(tile.count, true);
                break;
            }
        }
    }

    private void hideKeyboard(View input) {
        WindowCompat.getInsetsController(requireActivity().getWindow(), input).hide(WindowInsetsCompat.Type.ime());
        input.clearFocus();
    }

    private void chips(ItemExploreControlsBinding header, ExploreRepository repository) {
        var group = header.exploreChips;
        group.removeAllViews();
        repository.query().filters().forEach((key, value) -> {
            String label = ExploreFilterSheet.label(requireContext(), meta, key, value);
            String condition = getString(R.string.explore_choice, getString(ExploreFilterSheet.title(key)), label);
            Chip chip = new Chip(requireContext());
            chip.setCheckable(false);
            ExploreFilterSheet.styleChip(chip, false);
            chip.setText(getString(R.string.explore_chip, condition));
            chip.setEllipsize(TextUtils.TruncateAt.END);
            chip.setContentDescription(getString(R.string.explore_remove, condition));
            chip.setOnClickListener(v -> repository.apply(repository.query().change(key, "")));
            group.addView(chip);
        });
        show(group, group.getChildCount() > 0);
        show(header.exploreReset, group.getChildCount() > 0);
    }

    private void status(ItemExploreStatusBinding footer, ExploreRepository.Results value,
                        ExploreRepository repository, FragmentExploreBinding binding) {
        boolean failed = !value.error().isEmpty();
        boolean loading = value.loading();
        boolean empty = !loading && !failed && value.items().isEmpty();
        boolean skeleton = loading && value.items().isEmpty();
        show(footer.exploreSkeleton, skeleton);
        footer.getRoot().setBackgroundResource(failed ? R.drawable.bg_pill_err
                : empty ? R.drawable.bg_dotted_empty : skeleton ? R.drawable.bg_card : 0);
        var message = footer.exploreMessage;
        show(message, loading || failed || !value.more());
        int color = requireContext().getColor(failed ? R.color.gs_err : R.color.gs_sub);
        message.setTextColor(color);
        TextViewCompat.setCompoundDrawableTintList(message, ColorStateList.valueOf(color));
        message.setCompoundDrawablesRelativeWithIntrinsicBounds(0,
                failed ? R.drawable.ic_alert : empty ? R.drawable.ic_search : 0, 0, 0);
        if (failed) message.setText(value.error());
        else message.setText(loading ? R.string.explore_loading
                : empty ? R.string.explore_empty : R.string.explore_end);
        boolean recover = empty && (!value.query().keyword().isEmpty() || !value.query().filters().isEmpty());
        show(footer.exploreMore, !loading && (failed || value.more() || empty));
        footer.exploreMore.setText(failed ? R.string.explore_page_retry
                : recover ? R.string.explore_recover : empty ? R.string.match_title : R.string.explore_more);
        footer.exploreMore.setOnClickListener(v -> {
            if (failed) repository.retry();
            else if (recover) {
                repository.apply(repository.query().search("").withFilters(Collections.emptyMap()));
                Views.text(binding.exploreInput, "");
            } else if (empty) MatchActivity.open(requireContext());
            else repository.next();
        });
    }

    @Override public void onDestroyView() {
        if (sortPicker != null) sortPicker.dismiss();
        sortPicker = null;
        rendered = null;
        meta = null;
        super.onDestroyView();
    }

    /** A single header or footer that scrolls with the results even on short screens. */
    private static final class Row extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private final View view;
        Row(View view) { this.view = view; }
        @Override public int getItemCount() { return 1; }
        @NonNull @Override public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            return new RecyclerView.ViewHolder(view) {};
        }
        @Override public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {}
    }
}
