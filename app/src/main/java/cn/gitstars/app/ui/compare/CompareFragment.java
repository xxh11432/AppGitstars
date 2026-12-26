package cn.gitstars.app.ui.compare;

import android.content.res.ColorStateList;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.ViewCompat;
import androidx.core.widget.TextViewCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import cn.gitstars.app.R;
import cn.gitstars.app.data.compare.CompareBasket;
import cn.gitstars.app.data.compare.CompareRepository;
import cn.gitstars.app.data.compare.CompareState;
import cn.gitstars.app.data.compare.CompareState.Phase;
import cn.gitstars.app.databinding.FragmentCompareBinding;
import cn.gitstars.app.databinding.ItemCompareRepoBinding;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.ui.MainActivity;
import cn.gitstars.app.ui.Views;
import cn.gitstars.app.ui.widget.ObservatoryGridDrawable;
import cn.gitstars.app.ui.detail.RepoDetailActivity;
import cn.gitstars.app.ui.history.HistoryActivity;
import cn.gitstars.app.ui.login.LoginActivity;
import cn.gitstars.app.ui.widget.UiStyle;

import static cn.gitstars.app.ui.Views.show;

public final class CompareFragment extends Fragment {
    private FragmentCompareBinding b;
    private CompareViewModel vm;
    private CompareMatrix matrix;
    private RadarPanel radar;
    private AlertDialog confirmation;
    private final Observer<CompareState> observer = this::render;
    private long generation = -1;

    public CompareFragment() { super(R.layout.fragment_compare); }

    @Override public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        b = FragmentCompareBinding.bind(view);
        view.setSaveFromParentEnabled(false);
        if (Build.VERSION.SDK_INT >= 30) {
            view.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        }
        ViewCompat.setAccessibilityHeading(b.basketCount, true);
        ViewCompat.setAccessibilityHeading(b.verdictLabel, true);
        ViewCompat.setAccessibilityHeading(b.matrixTitle, true);
        var nav = NavHostFragment.findNavController(this);
        var owner = nav.getBackStackEntry(R.id.compare);
        b.compareBack.setOnClickListener(v -> {
            requireContext().getSystemService(InputMethodManager.class).hideSoftInputFromWindow(v.getWindowToken(), 0);
            nav.popBackStack(R.id.compare, true, true);
        });
        vm = new ViewModelProvider(owner).get(CompareViewModel.class);
        matrix = new CompareMatrix(b.compareMatrix);
        radar = new RadarPanel(requireActivity().getApplication(), b);
        b.compareBanner.setForeground(new ObservatoryGridDrawable(requireContext(), true));
        b.compareBanner.setClipToOutline(true);
        b.basketAdd.setOnClickListener(v -> ((MainActivity) requireActivity()).openTab(R.id.explore));
        b.basketClear.setOnClickListener(v -> {
            long expected = generation;
            confirmation = new MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.compare_confirm)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.compare_clear, (dialog, which) -> {
                        if (generation == expected) vm.accounts.basket().clear();
                    }).show();
        });
        b.compareSuggest.setOnClickListener(v -> {
            var request = vm.accounts.suggestion().getValue();
            if (request != null) vm.compare.useIdea(generation, request.rawText(), request.ideaId());
        });
        Views.watch(b.compareInput, text -> {
            vm.compare.edit(text);
            controls();
        });
        b.compareSend.setOnClickListener(v -> {
            if (!vm.compare.ready()) return;
            if (!vm.accounts.state().signedIn()) {
                LoginActivity.open(requireContext());
                return;
            }
            requireContext().getSystemService(InputMethodManager.class).hideSoftInputFromWindow(v.getWindowToken(), 0);
            b.compareInput.clearFocus();
            vm.compare.send();
        });
        b.compareStop.setOnClickListener(v -> vm.compare.stop());
        b.compareHistory.setOnClickListener(v -> HistoryActivity.open(requireContext()));
        b.compareSavedDetail.setOnClickListener(v -> {
            CompareState state = vm.compare.state();
            var account = vm.accounts.state();
            if (account.signedIn() && account.generation() == state.generation() && state.saved()) {
                HistoryActivity.openComparison(requireContext(), state.comparisonId(), state.generation());
            }
        });
        b.compareDiff.setOnCheckedChangeListener((v, checked) -> renderMatrix(vm.compare.state()));
        b.compareExpand.setOnCheckedChangeListener((v, checked) -> renderMatrix(vm.compare.state()));
        // A logout must scrub even a stopped view behind another Activity.
        vm.state.observeForever(observer);
        vm.accounts.basketChanges().observe(getViewLifecycleOwner(), this::basket);
        vm.accounts.changes().observe(getViewLifecycleOwner(), account -> controls());
        vm.accounts.suggestion().observe(getViewLifecycleOwner(), suggestion -> controls());
        vm.accounts.favoriteChanges().observe(getViewLifecycleOwner(), favorites -> quota());
    }

    private void basket(List<String> names) {
        b.basketCount.setText(getString(R.string.compare_studio, names.size()));
        b.basketClear.setEnabled(!names.isEmpty());
        b.basketClear.setAlpha(names.isEmpty() ? 0.5f : 1f);
        show(b.basketEmpty, names.isEmpty());
        show(b.basketStrip, !names.isEmpty());
        show(b.basketAdd, names.size() < CompareBasket.MAX);
        show(b.basketFull, names.size() >= CompareBasket.MAX);
        if (vm.compare.state().plan() == null) radar.bind(names);
        b.basketRows.removeAllViews();
        for (String name : names) {
            var row = ItemCompareRepoBinding.inflate(getLayoutInflater(), b.basketRows, true);
            row.monogram.setText(UiStyle.monogram(name));
            row.monogram.setBackgroundTintList(ColorStateList.valueOf(UiStyle.avatarBackground(requireContext(), name)));
            row.monogram.setTextColor(UiStyle.avatarForeground(requireContext(), name));
            row.openRepo.setText(name);
            row.openRepo.setContentDescription(getString(R.string.match_detail, name));
            row.openRepo.setOnClickListener(v -> RepoDetailActivity.open(requireContext(), name));
            row.removeRepo.setContentDescription(getString(R.string.compare_action, name, getString(R.string.compare_remove)));
            row.removeRepo.setOnClickListener(v -> vm.accounts.basket().remove(name));
        }
        controls();
    }

    private void controls() {
        var compare = vm.compare;
        var account = vm.accounts.state();
        var state = compare.state();
        boolean busy = state.busy();
        b.compareInput.setEnabled(!busy);
        show(b.compareSuggest, !busy && vm.accounts.suggestion().getValue() != null);
        show(b.compareReuse, compare.reusing());
        show(b.compareSend, !busy);
        show(b.compareStop, busy);
        b.compareSend.setEnabled(compare.ready() && !account.restoring());
        b.compareSend.setText(!account.signedIn() ? R.string.compare_login : switch (state.phase()) {
            case DONE -> R.string.compare_again;
            case IDLE, RUNNING -> R.string.compare_send;
            default -> R.string.compare_retry;
        });
        b.compareCount.setText(getString(R.string.compare_chars, compare.length()));
        b.compareCount.setTextColor(requireContext().getColor(
                compare.length() > CompareRepository.MAX_CHARS ? R.color.gs_err : R.color.gs_muted));
        List<String> tips = new ArrayList<>();
        if (!vm.accounts.basket().ready()) tips.add(getString(R.string.compare_selection));
        if (compare.length() > CompareRepository.MAX_CHARS) tips.add(getString(R.string.compare_limit));
        else if (!compare.hasRequirement()) tips.add(getString(R.string.compare_need));
        if (!account.signedIn()) tips.add(Json.or(account.notice(),
                getString(account.restoring() ? R.string.restoring : R.string.compare_guest)));
        set(b.compareValidation, String.join("\n", tips));
    }

    private void quota() {
        var favorites = vm.accounts.favorites();
        var profile = favorites.profile();
        String text = "";
        if (!favorites.quotaError().isEmpty()) text = getString(R.string.match_quota_failure);
        else if (profile != null && profile.quota() != null) {
            var quota = profile.quota();
            text = getString(R.string.compare_quota, quota.compare().used(), quota.compare().limit(),
                    quota.resetAt().format(DateTimeFormatter.ofPattern("MM-dd HH:mm xxx")));
        }
        set(b.compareQuota, text);
    }

    private void render(CompareState state) {
        if (generation != state.generation()) {
            if (confirmation != null) confirmation.dismiss();
            generation = state.generation();
            b.compareScroll.scrollTo(0, 0);
            basket(vm.accounts.basket().snapshot());
            quota();
        }
        Views.text(b.compareInput, vm.compare.draft());
        controls();
        show(b.compareBanner, true);
        radar.bind(state.plan() == null ? vm.accounts.basket().snapshot() : state.plan().repos());
        List<String> lines = new ArrayList<>();
        switch (state.phase()) {
            case RUNNING -> lines.add(getString(R.string.compare_running));
            case DONE -> {
                String status = getString(state.saved() ? R.string.compare_saved : R.string.compare_unsaved);
                lines.add(state.incomplete() ? status + "\n" + getString(R.string.compare_partial) : status);
                if (!state.generatedAt().isEmpty()) lines.add(getString(R.string.compare_time, state.generatedAt()));
            }
            case INTERRUPTED -> lines.add(getString(R.string.compare_interrupted));
            case FAILED -> lines.add(getString("quota_exceeded".equals(state.error().code)
                    ? R.string.compare_exhausted : R.string.compare_failed));
            case CANCELLED -> lines.add(getString(R.string.compare_cancelled));
            case IDLE -> { }
        }
        set(b.compareStatus, lines.isEmpty() ? "" : lines.remove(0));
        boolean complete = state.saved() && !state.incomplete();
        boolean failed = state.phase() == Phase.FAILED;
        b.compareStatus.setBackgroundResource(complete ? R.drawable.bg_pill_ok
                : failed ? R.drawable.bg_pill_err : state.busy() ? R.drawable.bg_pill_neutral : R.drawable.bg_pill_gold);
        b.compareStatus.setTextColor(requireContext().getColor(complete ? R.color.gs_ok
                : failed ? R.color.gs_err : state.busy() ? R.color.gs_sub : R.color.gs_gold_text));
        b.compareStatus.setCompoundDrawablesRelativeWithIntrinsicBounds(complete ? R.drawable.ic_check
                : state.busy() ? R.drawable.ic_compare : R.drawable.ic_alert, 0, 0, 0);
        TextViewCompat.setCompoundDrawableTintList(b.compareStatus,
                ColorStateList.valueOf(b.compareStatus.getCurrentTextColor()));
        if (state.error() != null) lines.add(state.error().display());
        if (state.cached()) lines.add(getString(R.string.compare_cache));
        if (state.plan() != null) lines.add(getString(R.string.compare_progress, state.cells().size(), state.plan().size()));
        set(b.compareNotes, String.join("\n", lines));
        show(b.compareHistory, state.phase() == Phase.INTERRUPTED || state.phase() == Phase.CANCELLED);
        show(b.compareSavedDetail, state.saved());
        renderVerdict(state);
        if (state.plan() == null) {
            b.compareDiff.setChecked(false);
            b.compareExpand.setChecked(false);
        }
        renderMatrix(state);
    }

    private void renderVerdict(CompareState state) {
        var verdict = state.verdict();
        show(b.verdictHint, verdict == null);
        b.verdictHint.setText(state.phase() == Phase.IDLE ? R.string.compare_intro : R.string.compare_pending_verdict);
        if (verdict == null) {
            set(b.compareVerdict, "");
            return;
        }
        var text = new StringBuilder(verdict.recommended().isEmpty()
                ? getString(R.string.compare_none) : String.join("、", verdict.recommended()));
        int headlineEnd = text.length();
        int caveats = -1;
        if (!verdict.reasons().isEmpty()) text.append("\n• ").append(String.join("\n• ", verdict.reasons()));
        if (!verdict.caveats().isEmpty()) {
            caveats = text.length();
            text.append("\n").append(getString(R.string.compare_caveats)).append("\n• ")
                    .append(String.join("\n• ", verdict.caveats()));
        }
        b.compareVerdict.setText(ComparePresentation.verdict(requireContext(), text, headlineEnd, caveats));
        show(b.compareVerdict, true);
    }

    private void renderMatrix(CompareState state) {
        show(b.matrixHeader, state.plan() != null);
        if (state.plan() != null) {
            int count = state.plan().dimensions().size();
            b.matrixTitle.setText(count == 8 ? getString(R.string.compare_dimensions)
                    : getString(R.string.compare_dimension_count, count));
        }
        show(b.compareGuide, state.plan() != null);
        b.compareGuide.setText(matrix.render(state, b.compareDiff.isChecked(), b.compareExpand.isChecked())
                ? R.string.compare_scroll : R.string.compare_identical);
    }

    private static void set(TextView view, String text) {
        if (!text.contentEquals(view.getText())) view.setText(text);
        show(view, !text.isEmpty());
    }

    @Override public void onDestroyView() {
        vm.state.removeObserver(observer);
        if (confirmation != null) confirmation.dismiss();
        confirmation = null;
        matrix = null;
        radar.close();
        radar = null;
        b = null;
        super.onDestroyView();
    }
}
