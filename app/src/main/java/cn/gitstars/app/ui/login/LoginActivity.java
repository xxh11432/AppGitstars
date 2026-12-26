package cn.gitstars.app.ui.login;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import cn.gitstars.app.R;
import cn.gitstars.app.databinding.ActivityLoginBinding;
import cn.gitstars.app.ui.Views;
import cn.gitstars.app.ui.widget.ObservatoryGridDrawable;

import static cn.gitstars.app.ui.Views.show;
import static cn.gitstars.app.ui.login.LoginViewModel.Mode.*;

public final class LoginActivity extends AppCompatActivity {
    private ActivityLoginBinding b;
    private LoginViewModel vm;

    public static void open(Context context) {
        context.startActivity(new Intent(context, LoginActivity.class));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        b = ActivityLoginBinding.inflate(getLayoutInflater());
        Views.content(this, b.getRoot());
        ViewCompat.setAccessibilityHeading(b.heading, true);
        vm = new ViewModelProvider(this).get(LoginViewModel.class);
        b.sky.setBackground(new ObservatoryGridDrawable(this, true));
        b.hero.setClipToOutline(true);
        b.emailTab.setOnClickListener(v -> selectMode(false));
        b.githubTab.setOnClickListener(v -> selectMode(true));
        b.consent.setChecked(vm.consent);
        Views.watch(b.email, vm::changeEmail);
        Views.watch(b.code, vm::changeCode);
        b.consent.setOnCheckedChangeListener((button, checked) -> vm.consent(checked));
        b.guest.setOnClickListener(v -> leave());
        b.send.setOnClickListener(v -> vm.send());
        b.code.setOnEditorActionListener((v, action, key) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            vm.verify();
            return true;
        });
        b.primary.setOnClickListener(v -> {
            switch (vm.mode) {
                case LOGIN -> vm.verify();
                case REGISTER -> vm.register();
                case CHECK -> vm.confirm();
            }
        });
        b.github.setOnClickListener(v -> {
            if (vm.waitingGithub()) vm.cancelGithub("已取消 GitHub 授权");
            else vm.github();
        });
        b.back.setOnClickListener(v -> vm.reset());
        b.terms.setOnClickListener(v -> dialog(R.string.terms, R.string.terms_notice));
        b.privacy.setOnClickListener(v -> dialog(R.string.privacy, R.string.privacy_notice));
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (vm.waitingGithub()) vm.cancelGithub("已取消 GitHub 授权");
                else if (vm.mode != LOGIN) vm.reset();
                else leave();
            }
        });
        vm.revision.observe(this, ignored -> render());
        vm.accounts.changes().observe(this, account -> {
            if (account.signedIn()) {
                setResult(RESULT_OK);
                finish();
            } else if (!vm.currentAccount()) leave();
        });
    }

    private void selectMode(boolean github) {
        if (vm.mode != LOGIN || vm.busy || vm.waitingGithub() || github == vm.githubTab) return;
        vm.githubTab = github;
        if (github) {
            b.email.clearFocus();
            b.code.clearFocus();
            getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .hideSoftInputFromWindow(b.getRoot().getWindowToken(), 0);
        }
        render();
    }

    private void leave() {
        vm.abandon();
        finish();
    }

    @Override protected void onResume() {
        super.onResume();
        vm.tick();
    }

    @Override protected void onPostResume() {
        super.onPostResume();
        launchGithub();
    }

    private void launchGithub() {
        if (!getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return;
        String url = vm.takeAuthorizationUrl();
        if (url.isEmpty()) return;
        GithubCallbackActivity.expect(vm);
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (ActivityNotFoundException | SecurityException ignored) {
            vm.cancelGithub("无法打开浏览器，请使用邮箱验证码登录");
        }
    }

    private void dialog(int title, int content) {
        new MaterialAlertDialogBuilder(this).setTitle(title).setMessage(content)
                .setPositiveButton(android.R.string.ok, null).show();
    }

    private void render() {
        var mode = vm.mode;
        int[] strings = switch (mode) {
            case LOGIN -> new int[]{R.string.welcome, R.string.login_lead, R.string.proceed};
            case REGISTER -> new int[]{R.string.new_account, R.string.new_intro, R.string.create};
            case CHECK -> new int[]{R.string.check_state, R.string.check_intro, R.string.check_state};
        };
        if (!b.heading.getText().toString().equals(getString(strings[0]))) b.heading.setText(strings[0]);
        b.lead.setText(strings[1]);
        b.primary.setText(strings[2]);
        show(b.agreement, mode == LOGIN);
        boolean github = vm.githubTab || vm.waitingGithub();
        show(b.loginModes, mode == LOGIN);
        b.emailTab.setSelected(!github);
        b.githubTab.setSelected(github);
        b.emailTab.setEnabled(!vm.busy && !vm.waitingGithub());
        b.githubTab.setEnabled(b.emailTab.isEnabled());
        show(b.emailForm, mode == LOGIN && !github);
        show(b.primary, mode != LOGIN || !github);
        show(b.githubHelp, mode == LOGIN && github);
        show(b.github, mode == LOGIN && github);
        show(b.back, mode != LOGIN);
        b.github.setText(vm.waitingGithub() ? R.string.github_cancel : R.string.github_login);
        String hint = vm.message;
        if (hint.isEmpty() && !vm.accounts.configured()) hint = getString(R.string.gateway_unset);
        if (!hint.contentEquals(b.message.getText())) b.message.setText(hint);
        show(b.message, !hint.isEmpty());
        show(b.progress, vm.busy);
        Views.text(b.email, vm.email);
        Views.text(b.code, vm.code);
        int remaining = vm.remaining();
        b.send.setText(remaining == 0 ? getString(R.string.send) : getString(R.string.resend, remaining));
        boolean ready = !vm.busy && !vm.waitingGithub();
        b.send.setEnabled(ready && vm.validEmail() && remaining == 0);
        b.code.setEnabled(ready);
        b.email.setEnabled(ready || vm.sending());
        b.consent.setEnabled(ready);
        b.github.setEnabled(!vm.busy);
        b.primary.setEnabled(ready && (mode != LOGIN || vm.canVerify()));
        launchGithub();
    }
}
