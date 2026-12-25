package cn.gitstars.app.ui.login;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.net.URI;

import cn.gitstars.app.R;
import cn.gitstars.app.databinding.ActivityLoginBinding;
import cn.gitstars.app.network.Gateway;
import cn.gitstars.app.ui.Views;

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
        vm = new ViewModelProvider(this).get(LoginViewModel.class);
        b.consent.setChecked(vm.consent);
        Views.watch(b.phone, vm::changePhone);
        Views.watch(b.code, vm::changeCode);
        Views.watch(b.pairing, vm::changePair);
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
                case PAIR -> vm.wechat();
                case PROOF -> vm.reset();
            }
        });
        b.wechat.setOnClickListener(v -> {
            if (vm.waitingWechat()) vm.cancelWechat("已取消微信授权");
            else vm.wechat();
        });
        b.link.setOnClickListener(v -> vm.pair());
        b.back.setOnClickListener(v -> vm.reset());
        b.openWeb.setOnClickListener(v -> web());
        b.terms.setOnClickListener(v -> dialog(R.string.terms, R.string.terms_notice));
        b.privacy.setOnClickListener(v -> dialog(R.string.privacy, R.string.privacy_notice));
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (vm.waitingWechat()) vm.cancelWechat("已取消微信授权");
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

    private void leave() {
        vm.abandon();
        finish();
    }

    @Override protected void onResume() {
        super.onResume();
        vm.tick();
    }

    private void web() {
        URI base = Gateway.configured();
        if (base != null && "https".equals(base.getScheme())) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(base.resolve("me#identities").toString())));
                return;
            } catch (ActivityNotFoundException | SecurityException ignored) {}
        }
        Toast.makeText(this, "请在浏览器中打开 GitStars 网页版账号设置", Toast.LENGTH_LONG).show();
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
            case PAIR -> new int[]{R.string.link_web, R.string.pair_intro, R.string.pair_authorize};
            case PROOF -> new int[]{R.string.pair_proof, R.string.pair_confirm, R.string.back_login};
        };
        if (!b.heading.getText().toString().equals(getString(strings[0]))) b.heading.setText(strings[0]);
        b.lead.setText(strings[1]);
        b.primary.setText(strings[2]);
        show(b.agreement, mode == LOGIN || mode == PAIR);
        show(b.phoneForm, mode == LOGIN);
        show(b.linkForm, mode == PAIR);
        show(b.proof, mode == PROOF);
        if (mode == PROOF && vm.proof.length() == 12) {
            String p = vm.proof;
            b.proof.setText(getString(R.string.proof_groups, p.substring(0, 4), p.substring(4, 8), p.substring(8)));
        } else b.proof.setText("");
        show(b.wechat, mode == LOGIN || vm.waitingWechat());
        show(b.link, mode == LOGIN || mode == REGISTER);
        b.link.setText(mode == LOGIN ? R.string.link_web : R.string.account_exists);
        show(b.back, mode != LOGIN && mode != PROOF);
        b.wechat.setText(vm.waitingWechat() ? R.string.wx_cancel : R.string.wx_login);
        String hint = vm.message;
        if (hint.isEmpty() && !vm.accounts.configured()) hint = getString(R.string.gateway_unset);
        if (mode == PROOF) hint = getString(R.string.proof_time, vm.lifetime());
        if (!hint.contentEquals(b.message.getText())) b.message.setText(hint);
        show(b.message, !hint.isEmpty());
        show(b.progress, vm.busy);
        Views.text(b.phone, vm.phone);
        Views.text(b.code, vm.code);
        Views.text(b.pairing, vm.pairing);
        b.send.setText(vm.remaining() == 0 ? getString(R.string.send) : getString(R.string.resend, vm.remaining()));
        boolean ready = !vm.busy && !vm.waitingWechat();
        b.send.setEnabled(ready && vm.validPhone() && vm.remaining() == 0);
        b.code.setEnabled(ready);
        b.phone.setEnabled(ready || vm.sending());
        b.pairing.setEnabled(ready);
        b.link.setEnabled(ready);
        b.consent.setEnabled(ready);
        b.wechat.setEnabled(!vm.busy);
        b.primary.setEnabled(ready && (mode != LOGIN || vm.canVerify())
                && (mode != PAIR || !LoginForm.pair(vm.pairing).isEmpty()));
    }
}
