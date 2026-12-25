package cn.gitstars.app.ui.compare;

import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import cn.gitstars.app.R;
import cn.gitstars.app.data.compare.CompareRepository;
import cn.gitstars.app.data.compare.CompareState;
import cn.gitstars.app.data.compare.CompareState.Phase;
import cn.gitstars.app.databinding.FragmentCompareBinding;
import cn.gitstars.app.databinding.ItemCompareRepoBinding;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.ui.Views;
import cn.gitstars.app.ui.detail.RepoDetailActivity;
import cn.gitstars.app.ui.history.HistoryActivity;
import cn.gitstars.app.ui.login.LoginActivity;

import static cn.gitstars.app.ui.Views.show;

public final class CompareFragment extends Fragment {
    private FragmentCompareBinding b;
    private CompareViewModel vm;
    private CompareMatrix matrix;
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
        var owner = NavHostFragment.findNavController(this).getBackStackEntry(R.id.compare);
        vm = new ViewModelProvider(owner).get(CompareViewModel.class);
        matrix = new CompareMatrix(b.compareMatrix);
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
        // A logout must scrub even a stopped view behind another Activity.
        vm.state.observeForever(observer);
        vm.accounts.basketChanges().observe(getViewLifecycleOwner(), this::basket);
        vm.accounts.changes().observe(getViewLifecycleOwner(), account -> controls());
        vm.accounts.suggestion().observe(getViewLifecycleOwner(), suggestion -> controls());
        vm.accounts.favoriteChanges().observe(getViewLifecycleOwner(), favorites -> quota());
    }

    private void basket(List<String> names) {
        b.basketCount.setText(getString(R.string.compare_count, names.size()));
        b.basketClear.setEnabled(!names.isEmpty());
        b.basketRows.removeAllViews();
        for (String name : names) {
            var row = ItemCompareRepoBinding.inflate(getLayoutInflater(), b.basketRows, true);
            row.openRepo.setText(name);
            row.openRepo.setContentDescription(getString(R.string.match_detail, name));
            row.openRepo.setOnClickListener(v -> RepoDetailActivity.open(requireContext(), name));
            row.removeRepo.setContentDescription(getString(R.string.compare_action, name, row.removeRepo.getText()));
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
            b.getRoot().scrollTo(0, 0);
            basket(vm.accounts.basket().snapshot());
            quota();
        }
        Views.text(b.compareInput, vm.compare.draft());
        controls();
        List<String> lines = new ArrayList<>();
        switch (state.phase()) {
            case RUNNING -> lines.add(getString(R.string.compare_running));
            case DONE -> {
                lines.add(getString(state.saved() ? R.string.compare_saved : R.string.compare_unsaved));
                if (state.incomplete()) lines.add(getString(R.string.compare_partial));
                if (!state.generatedAt().isEmpty()) lines.add(getString(R.string.compare_time, state.generatedAt()));
            }
            case INTERRUPTED -> lines.add(getString(R.string.compare_interrupted));
            case FAILED -> lines.add(getString("quota_exceeded".equals(state.error().code)
                    ? R.string.compare_exhausted : R.string.compare_failed));
            case CANCELLED -> lines.add(getString(R.string.compare_cancelled));
            case IDLE -> { }
        }
        if (state.error() != null) lines.add(state.error().display());
        if (state.cached()) lines.add(getString(R.string.compare_cache));
        if (state.plan() != null) lines.add(getString(R.string.compare_progress, state.cells().size(), state.plan().size()));
        set(b.compareStatus, String.join("\n", lines));
        show(b.compareHistory, state.phase() == Phase.INTERRUPTED || state.phase() == Phase.CANCELLED);
        show(b.compareSavedDetail, state.saved());
        lines.clear();
        var verdict = state.verdict();
        if (verdict != null) {
            lines.add(getString(R.string.compare_verdict));
            lines.add(verdict.recommended().isEmpty() ? getString(R.string.compare_none)
                    : String.join("、", verdict.recommended()));
            if (!verdict.reasons().isEmpty()) lines.add(getString(R.string.compare_reasons)
                    + "\n• " + String.join("\n• ", verdict.reasons()));
            if (!verdict.caveats().isEmpty()) lines.add(getString(R.string.compare_caveats)
                    + "\n• " + String.join("\n• ", verdict.caveats()));
        }
        set(b.compareVerdict, String.join("\n", lines));
        if (state.plan() == null) b.compareDiff.setChecked(false);
        renderMatrix(state);
    }

    private void renderMatrix(CompareState state) {
        show(b.compareDiff, state.plan() != null);
        show(b.compareGuide, state.plan() != null);
        b.compareGuide.setText(matrix.render(state, b.compareDiff.isChecked())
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
        b = null;
        super.onDestroyView();
    }
}
