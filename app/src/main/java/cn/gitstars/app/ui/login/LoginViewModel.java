package cn.gitstars.app.ui.login;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;

import com.google.gson.JsonElement;

import java.util.function.LongSupplier;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.data.Accounts;
import cn.gitstars.app.data.LoginRepository;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Work;

public final class LoginViewModel extends AndroidViewModel {
    enum Mode { LOGIN, REGISTER, CHECK }
    final MutableLiveData<Integer> revision = new MutableLiveData<>(0);
    final Accounts accounts;
    private String authorizationUrl = "";
    private final LongSupplier clock;
    private final long accountGeneration;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = this::tick;
    private LoginRepository repo;
    private Work work;
    private long generation;
    private long deadline;
    private long cooldown;
    private long oauthExpiry;
    private String challenge = "";
    private String ticket = "";
    private String oauthState = "";
    private boolean viaGithub;
    private boolean accepted;
    private boolean sending;
    private boolean abandoned;
    boolean busy, consent;
    boolean githubTab;
    Mode mode = Mode.LOGIN;
    String message = "", email = "", code = "";

    public LoginViewModel(@NonNull Application app) {
        this(app, GitStarsApp.from(app).accounts(), SystemClock::elapsedRealtime);
    }

    LoginViewModel(Application app, Accounts accounts, LongSupplier clock) {
        super(app);
        this.accounts = accounts;
        this.clock = clock;
        accountGeneration = accounts.state().generation();
        repo = accounts.attempt();
    }

    private long now() { return clock.getAsLong(); }
    boolean currentAccount() { return accounts.state().generation() == accountGeneration; }
    boolean sending() { return sending; }
    int remaining() { return LoginForm.seconds(cooldown, now()); }
    boolean waitingGithub() { return !oauthState.isEmpty(); }
    boolean validEmail() { return !LoginForm.normalize(email).isEmpty(); }
    boolean canVerify() { return !challenge.isEmpty() && deadline > now() && LoginForm.validCode(code); }
    int lifetime() { return LoginForm.seconds(deadline, now()); }

    private void render() {
        if (abandoned || accepted) return;
        revision.setValue(revision.getValue() + 1);
        handler.removeCallbacks(ticker);
        if (remaining() > 0 || deadline != 0 || waitingGithub()) handler.postDelayed(ticker, 1000);
    }

    void tick() {
        if (abandoned || accepted) return;
        if (!busy && waitingGithub() && oauthExpiry <= now()) {
            cancelGithub("GitHub 授权已过期，请重试");
        } else if (!busy && deadline != 0 && deadline <= now()) {
            deadline = 0;
            challenge = code = ticket = "";
            mode = Mode.LOGIN;
            message = "验证已过期，请重新获取";
        }
        render();
    }

    void changeEmail(String value) {
        if (abandoned || accepted || value.equals(email)) return;
        email = value;
        if (mode == Mode.LOGIN) {
            if (busy || waitingGithub()) newAttempt();
            deadline = cooldown = 0;
            challenge = code = message = "";
        }
        render();
    }

    void changeCode(String value) {
        if (!value.equals(code)) { code = value; render(); }
    }

    void consent(boolean checked) { consent = checked; render(); }

    private boolean ready() {
        if (busy || waitingGithub() || abandoned || accepted || accounts.state().restoring()
                || !currentAccount()) return false;
        if (!consent) { message = "请先阅读并同意用户协议和隐私政策"; render(); return false; }
        if (!accounts.configured()) {
            message = "登录服务尚未配置，可选择暂不登录";
            render();
            return false;
        }
        return true;
    }

    private void newAttempt() {
        generation++;
        if (work != null) work.cancel();
        clearGithub();
        if (!accepted) repo.api.close(false);
        repo = accounts.attempt();
        busy = sending = false;
    }

    private void run(Work.Source<JsonElement> operation, java.util.function.Consumer<JsonElement> done,
                     boolean uncertain) {
        long request = ++generation;
        busy = true;
        message = "";
        render();
        work = Work.run(operation, data -> {
            if (request != generation) return;
            busy = sending = false;
            done.accept(data);
            if (!accepted) tick();
        }, error -> {
            if (request != generation) return;
            busy = sending = false;
            if (error.waitSeconds > 0) cooldown = Math.max(cooldown, now() + error.waitSeconds * 1000L);
            boolean unknownResult = error.status == 0
                    || (error.status >= 500 && !"github_unavailable".equals(error.code))
                    || "already_authenticated".equals(error.code);
            if (uncertain && unknownResult) {
                mode = Mode.CHECK;
                message = "登录结果尚未确认，请先核对会话。";
                challenge = code = ticket = "";
                deadline = 0;
            } else {
                if (mode == Mode.REGISTER || mode == Mode.CHECK || error.status == 409 || error.status == 401) reset();
                message = error.display();
            }
            tick();
        });
    }

    void send() {
        String address = LoginForm.normalize(email);
        if (mode != Mode.LOGIN || !ready() || address.isEmpty() || remaining() != 0) return;
        sending = true;
        challenge = code = "";
        deadline = 0;
        LoginRepository attempt = repo;
        run(() -> attempt.send(address), data -> {
            challenge = Json.str(data, "challengeId");
            code = "";
            deadline = now() + Math.max(0, Json.number(data, "expiresIn", 0)) * 1000L;
            cooldown = now() + Math.max(0, Json.number(data, "retryAfter", 0)) * 1000L;
            message = challenge.isEmpty() || deadline <= now() ? "发送结果无效，请稍后重试" : "验证码已发送，请查收邮件";
        }, false);
    }

    void verify() {
        if (mode != Mode.LOGIN || !ready() || !canVerify()) return;
        viaGithub = false;
        LoginRepository attempt = repo;
        String id = challenge, submitted = code;
        code = "";
        run(() -> attempt.verify(id, submitted), this::authenticated, true);
    }

    void register() {
        if (!ready() || mode != Mode.REGISTER || ticket.isEmpty() || lifetime() == 0) return;
        String input = ticket;
        ticket = "";
        LoginRepository attempt = repo;
        boolean github = viaGithub;
        run(() -> attempt.register(github, input), this::authenticated, true);
    }

    void confirm() {
        if (mode != Mode.CHECK || !ready()) return;
        run(repo::confirm, this::authenticated, false);
    }

    private void authenticated(JsonElement data) {
        challenge = ticket = code = "";
        deadline = 0;
        if ("registration_required".equals(Json.str(data, "status"))) {
            ticket = Json.str(data, "registrationTicket");
            deadline = now() + 300_000;
            mode = Mode.REGISTER;
            return;
        }
        if (accounts.state().signedIn() || repo.api.cookies().session() == null) {
            message = "请返回核对当前账号";
            return;
        }
        accepted = accounts.accept(accountGeneration, repo.api, data);
        if (!accepted) message = "账号已切换，请返回重新登录";
    }

    void github() {
        if (mode != Mode.LOGIN || !ready()) return;
        challenge = code = "";
        deadline = 0;
        run(() -> repo.startGithub(GithubCallbackActivity.REDIRECT), result -> {
            String client = Json.str(result, "clientId");
            String pkce = Json.str(result, "codeChallenge");
            String state = Json.str(result, "state");
            long seconds = Json.number(result, "expiresIn", 0);
            if (!client.matches("[A-Za-z0-9_-]{1,128}") || !state.matches("[A-Za-z0-9_-]{43}")
                    || !pkce.matches("[A-Za-z0-9_-]{43}") || seconds <= 0 || seconds > 600
                    || !GithubCallbackActivity.REDIRECT.equals(Json.str(result, "redirectUri"))) {
                message = "GitHub 授权配置无效，请检查当前环境";
                return;
            }
            oauthState = state;
            oauthExpiry = now() + seconds * 1000L;
            authorizationUrl = new android.net.Uri.Builder().scheme("https").authority("github.com")
                    .path("/login/oauth/authorize")
                    .appendQueryParameter("client_id", client)
                    .appendQueryParameter("redirect_uri", GithubCallbackActivity.REDIRECT)
                    .appendQueryParameter("state", state)
                    .appendQueryParameter("code_challenge", pkce)
                    .appendQueryParameter("code_challenge_method", "S256")
                    .build().toString();
            message = "等待 GitHub 授权…";
        }, false);
    }

    String takeAuthorizationUrl() {
        String url = authorizationUrl;
        authorizationUrl = "";
        return url;
    }

    boolean response(String state, String value, boolean cancelled) {
        if (busy || !LoginForm.callback(oauthState, state, oauthExpiry, now())) return false;
        if (cancelled) {
            cancelGithub("已取消 GitHub 授权");
            return true;
        }
        if (value == null || !value.matches("[A-Za-z0-9_-]{1,256}")) return false;
        clearGithub();
        viaGithub = true;
        LoginRepository attempt = repo;
        run(() -> attempt.exchange(state, value), this::authenticated, true);
        return true;
    }

    private void clearGithub() {
        oauthState = authorizationUrl = "";
        GithubCallbackActivity.forget(this);
    }

    void cancelGithub(String reason) {
        clearGithub();
        message = reason;
        render();
    }

    void reset() {
        newAttempt();
        mode = Mode.LOGIN;
        ticket = challenge = code = message = "";
        deadline = 0;
        render();
    }

    @Override protected void onCleared() { abandon(); }

    void abandon() {
        if (abandoned) return;
        abandoned = true;
        generation++;
        handler.removeCallbacksAndMessages(null);
        clearGithub();
        if (work != null) work.cancel();
        if (!accepted) repo.api.close(false);
        email = code = ticket = oauthState = challenge = "";
    }
}
