package cn.gitstars.app.ui.match;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.widget.TextViewCompat;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.R;
import cn.gitstars.app.data.favorites.Favorites;
import cn.gitstars.app.data.match.MatchRequest;
import cn.gitstars.app.data.match.MatchState;
import cn.gitstars.app.data.match.MatchState.Requirement;
import cn.gitstars.app.databinding.ActivityMatchBinding;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Problem;
import cn.gitstars.app.ui.Views;
import cn.gitstars.app.ui.widget.SelectionSteps;
import cn.gitstars.app.ui.login.LoginActivity;

import static cn.gitstars.app.ui.Views.show;

public final class MatchActivity extends AppCompatActivity {
    private static final String IDEA = "ideaId";
    private static final String GENERATION = "generation";
    private ActivityMatchBinding b;
    private MatchViewModel vm;
    private MatchAdapter adapter;
    private final Observer<MatchState> observer = this::render;

    public static void open(Context context) { openWithIdea(context, 0); }

    public static void openWithIdea(Context context, long ideaId) {
        Intent intent = new Intent(context, MatchActivity.class);
        if (ideaId > 0) {
            intent.putExtra(IDEA, ideaId);
            intent.putExtra(GENERATION, GitStarsApp.from(context).accounts().state().generation());
        }
        if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        setTitle(R.string.match_title);
        b = ActivityMatchBinding.inflate(getLayoutInflater());
        b.getRoot().setSaveFromParentEnabled(false);
        Views.content(this, b.getRoot());
        vm = new ViewModelProvider(this).get(MatchViewModel.class);
        adapter = new MatchAdapter(b.matchCandidates, () ->
                vm.accounts.suggest(vm.match.state().generation(), vm.match.submitted()));
        vm.accounts.basketChanges().observe(this, names -> adapter.bindBasket(vm.match.state().candidates()));
        if (savedInstanceState == null && getIntent().getLongExtra(GENERATION, -1) == vm.accounts.state().generation()) {
            vm.loadIdea(getIntent().getLongExtra(IDEA, 0));
        }
        getIntent().removeExtra(IDEA);
        getIntent().removeExtra(GENERATION);
        b.matchBack.setOnClickListener(v -> finish());
        b.matchLogin.setOnClickListener(v -> LoginActivity.open(this));
        b.matchStop.setOnClickListener(v -> vm.match.stop());
        SelectionSteps.suggestions(b.matchSuggestions, b.matchInput, R.array.match_suggestions);
        b.matchSend.setOnClickListener(v -> {
            if (vm.loading()) return;
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(v.getWindowToken(), 0);
            b.matchInput.clearFocus();
            vm.match.send();
        });
        Views.watch(b.matchInput, text -> {
            vm.match.edit(text);
            controls();
        });
        // Also wipe stopped views immediately if logout occurs over this screen.
        vm.state.observeForever(observer);
        vm.accounts.changes().observe(this, account -> notice());
        vm.accounts.favoriteChanges().observe(this, this::quota);
    }

    private void notice() {
        var account = vm.accounts.state();
        show(b.matchLogin, !account.signedIn() && !account.restoring());
        show(b.matchForm, account.signedIn() && !vm.loading());
        show(b.matchSteps, account.signedIn() && !vm.loading());
        String message = "";
        if (!account.signedIn()) message = Json.or(account.notice(),
                getString(account.restoring() ? R.string.restoring : R.string.match_guest));
        else if (vm.loading()) message = getString(R.string.match_loading);
        else if (!vm.loadError().isEmpty() && vm.match.state().phase() == MatchState.Phase.IDLE) {
            message = getString(R.string.match_load_failure, vm.loadError());
        }
        b.matchNotice.setText(message);
        show(b.matchWelcome, !message.isEmpty());
    }

    private void quota(Favorites favorites) {
        var profile = favorites.profile();
        String label = "";
        if (!favorites.quotaError().isEmpty()) label = getString(R.string.match_quota_failure);
        else if (profile != null && profile.quota() != null) {
            var chat = profile.quota().chat();
            label = getString(R.string.match_quota, chat.used(), chat.limit());
        }
        b.matchQuota.setText(Json.or(label, getString(R.string.match_status)));
    }

    private void controls() {
        var state = vm.match.state();
        String text = vm.match.draft();
        show(b.matchLimit, text.codePointCount(0, text.length()) > MatchRequest.MAX_CHARS);
        show(b.matchReuse, vm.match.reusing());
        show(b.matchStop, state.busy());
        show(b.matchSend, !state.busy());
        b.matchSend.setText(state.phase() == MatchState.Phase.IDLE ? R.string.match_send : R.string.match_again);
        b.matchSend.setEnabled(MatchRequest.valid(text));
        b.matchInput.setEnabled(!state.busy());
        show(b.matchSuggestions, !state.busy());
    }

    private void render(MatchState state) {
        notice();
        Views.text(b.matchInput, vm.match.draft());
        controls();
        b.matchSteps.showStep(switch (state.phase()) {
            case DONE -> 4;
            case RUNNING -> !state.candidates().isEmpty() ? 3 : switch (state.stage()) {
                case CONNECTING -> state.requirement() == null ? 1 : 2;
                case FILTERING, RETRIEVING -> 2;
                case RERANKING -> 3;
            };
            default -> 0;
        });
        String status = switch (state.phase()) {
            case IDLE -> "";
            case RUNNING -> getString(switch (state.stage()) {
                case CONNECTING -> R.string.match_connecting;
                case FILTERING -> R.string.match_filtering;
                case RETRIEVING -> R.string.match_retrieving;
                case RERANKING -> R.string.match_reranking;
            });
            case DONE -> (state.cached() ? getString(R.string.match_cached) + "\n" : "")
                    + (state.total() == 0 ? getString(R.string.match_empty) : getString(R.string.match_done, state.total()));
            case CANCELLED -> getString(R.string.match_cancelled);
            case INTERRUPTED -> getString(R.string.match_interrupted);
            case FAILED -> getString(R.string.match_failed);
        };
        Problem error = state.error();
        if (error != null) {
            if ("quota_exceeded".equals(error.code)) status = getString(R.string.match_exhausted);
            status += "\n" + error.getMessage();
        }
        String ref = error == null ? "" : error.reference;
        b.matchReference.setText(ref.isEmpty() ? "" : getString(R.string.match_reference, ref));
        show(b.matchReference, !ref.isEmpty());
        if (!status.contentEquals(b.matchProgress.getText())) {
            boolean failed = error != null || state.phase() == MatchState.Phase.INTERRUPTED
                    || state.phase() == MatchState.Phase.FAILED;
            int color = getColor(failed ? R.color.gs_err : state.cached() ? R.color.gs_gold_text : R.color.gs_ink);
            b.matchProgress.setBackgroundResource(failed ? R.drawable.bg_pill_err
                    : state.cached() ? R.drawable.bg_pill_gold : R.drawable.bg_card_subtle);
            b.matchProgress.setTextColor(color);
            TextViewCompat.setCompoundDrawableTintList(b.matchProgress, ColorStateList.valueOf(color));
            b.matchProgress.setCompoundDrawablesRelativeWithIntrinsicBounds(
                    failed ? R.drawable.ic_alert : state.cached() ? R.drawable.ic_check : 0, 0, 0, 0);
            b.matchProgress.setText(status);
        }
        show(b.matchProgress, !status.isEmpty());
        Requirement req = state.requirement();
        show(b.matchParsed, req != null);
        b.matchGoal.setText(req == null ? "" : Json.or(req.goal(), getString(R.string.match_unspecified)));
        show(b.matchDegraded, req != null && req.degraded());
        b.matchMust.setText(req == null ? "" : adapter.group(req.must()));
        b.matchShould.setText(req == null ? "" : adapter.group(req.should()));
        b.matchExclude.setText(req == null ? "" : adapter.lines(req.exclude(), R.string.match_unspecified));
        adapter.submit(state.candidates());
        if (state.phase() == MatchState.Phase.IDLE) {
            b.matchScroll.scrollTo(0, 0);
            quota(vm.accounts.favorites());
        }
    }

    @Override protected void onDestroy() {
        vm.state.removeObserver(observer);
        super.onDestroy();
    }
}
