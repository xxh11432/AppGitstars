package cn.gitstars.app.ui.login;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import java.lang.ref.WeakReference;

import cn.gitstars.app.BuildConfig;

/** Only a live, consenting login attempt may accept a browser response. */
public final class GithubCallbackActivity extends Activity {
    static final String REDIRECT = BuildConfig.APPLICATION_ID + "://oauth/github";
    private static WeakReference<LoginViewModel> pending = new WeakReference<>(null);

    static void expect(LoginViewModel vm) { pending = new WeakReference<>(vm); }

    static void forget(LoginViewModel vm) {
        if (pending.get() == vm) pending.clear();
    }

    static boolean deliver(Intent intent) {
        LoginViewModel vm = pending.get();
        Uri uri = intent.getData();
        if (vm == null || !Intent.ACTION_VIEW.equals(intent.getAction()) || uri == null
                || !uri.isHierarchical() || uri.getFragment() != null
                || !REDIRECT.equals(uri.buildUpon().clearQuery().build().toString())
                || uri.getQueryParameters("state").size() != 1) return false;
        var codes = uri.getQueryParameters("code");
        var errors = uri.getQueryParameters("error");
        if (codes.size() + errors.size() != 1) return false;
        return vm.response(uri.getQueryParameter("state"), uri.getQueryParameter("code"), !errors.isEmpty());
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (deliver(getIntent())) {
            startActivity(new Intent(this, LoginActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        }
        finish();
    }
}
