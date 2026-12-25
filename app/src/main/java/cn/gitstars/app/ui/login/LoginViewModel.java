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

import cn.gitstars.app.BuildConfig;
import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.data.Accounts;
import cn.gitstars.app.data.LoginRepository;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Work;
import cn.gitstars.app.wxapi.WechatBridge;

public final class LoginViewModel extends AndroidViewModel implements WechatBridge.Listener {
    enum Mode { LOGIN, REGISTER, PAIR, PROOF, CHECK }
    final MutableLiveData<Integer> revision = new MutableLiveData<>(0);
    final Accounts accounts;
    interface Launcher { String launch(String state, WechatBridge.Listener listener); }
    private final Launcher launcher;
    private final String appId;
    private final LongSupplier clock;
    private final long accountGeneration;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = this::tick;
    private LoginRepository repo;
    private Work work;
    private long generation;
    private long deadline;
    private long cooldown;
    private long wxExpiry;
    private String challenge = "";
    private String ticket = "";
    private String wxState = "";
    private boolean viaWechat;
    private boolean accepted;
    private boolean sending;
    private boolean abandoned;
    boolean busy, consent;
    Mode mode = Mode.LOGIN;
    String message = "", phone = "", code = "", pairing = "", proof = "";

    public LoginViewModel(@NonNull Application app) {
        this(app, GitStarsApp.from(app).accounts(), BuildConfig.WECHAT_APP_ID,
                (state, listener) -> WechatBridge.launch(app, state, listener), SystemClock::elapsedRealtime);
    }

    LoginViewModel(Application app, Accounts accounts, String appId, Launcher launcher, LongSupplier clock) {
        super(app);
        this.accounts = accounts;
        this.appId = appId;
        this.launcher = launcher;
        this.clock = clock;
        accountGeneration = accounts.state().generation();
        repo = accounts.attempt();
    }

    private long now() { return clock.getAsLong(); }
    boolean currentAccount() { return accounts.state().generation() == accountGeneration; }
    boolean sending() { return sending; }
    int remaining() { return LoginForm.seconds(cooldown, now()); }
    boolean waitingWechat() { return !wxState.isEmpty(); }
    boolean validPhone() { return !LoginForm.normalize(phone).isEmpty(); }
    boolean canVerify() { return !challenge.isEmpty() && deadline > now() && LoginForm.validCode(code); }
    int lifetime() { return LoginForm.seconds(deadline, now()); }

    private void render() {
        if (abandoned || accepted) return;
        revision.setValue(revision.getValue() + 1);
        handler.removeCallbacks(ticker);
        if (remaining() > 0 || deadline != 0 || waitingWechat()) handler.postDelayed(ticker, 1000);
    }

    void tick() {
        if (abandoned || accepted) return;
        if (!busy && waitingWechat() && wxExpiry <= now()) {
            cancelWechat("微信授权已过期，请重试");
        } else if (!busy && deadline != 0 && deadline <= now()) {
            deadline = 0;
            challenge = code = ticket = proof = "";
            mode = Mode.LOGIN;
            message = "验证已过期，请重新获取";
        }
        render();
    }

    void changePhone(String value) {
        if (abandoned || accepted || value.equals(phone)) return;
        phone = value;
        if (mode == Mode.LOGIN) {
            if (busy || waitingWechat()) newAttempt();
            deadline = cooldown = 0;
            challenge = code = message = "";
        }
        render();
    }

    void changeCode(String value) {
        if (!value.equals(code)) { code = value; render(); }
    }

    void changePair(String value) {
        if (!value.equals(pairing)) { pairing = value; render(); }
    }

    void consent(boolean checked) { consent = checked; render(); }

    private boolean ready() {
        if (busy || waitingWechat() || abandoned || accepted || accounts.state().restoring()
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
        WechatBridge.forget(this);
        if (!accepted) repo.api.close(false);
        repo = accounts.attempt();
        busy = sending = false;
        wxState = "";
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
                    || (error.status >= 500 && !"wechat_unavailable".equals(error.code))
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
        String number = LoginForm.normalize(phone);
        if (mode != Mode.LOGIN || !ready() || number.isEmpty() || remaining() != 0) return;
        sending = true;
        challenge = code = "";
        deadline = 0;
        LoginRepository attempt = repo;
        run(() -> attempt.send(number), data -> {
            challenge = Json.str(data, "challengeId");
            code = "";
            deadline = now() + Math.max(0, Json.number(data, "expiresIn", 0)) * 1000L;
            cooldown = now() + Math.max(0, Json.number(data, "retryAfter", 0)) * 1000L;
            message = challenge.isEmpty() || deadline <= now() ? "发送结果无效，请稍后重试" : "验证码已发送";
        }, false);
    }

    void verify() {
        if (mode != Mode.LOGIN || !ready() || !canVerify()) return;
        viaWechat = false;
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
        boolean wx = viaWechat;
        run(() -> attempt.register(wx, input), this::authenticated, true);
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

    void wechat() {
        if ((mode != Mode.LOGIN && mode != Mode.PAIR) || !ready()) return;
        String input = mode == Mode.PAIR ? LoginForm.pair(pairing) : "";
        if (mode == Mode.PAIR && input.isEmpty()) return;
        if (appId.isEmpty()) {
            message = "当前环境尚未配置微信应用，可使用短信登录";
            render();
            return;
        }
        challenge = code = "";
        deadline = 0;
        LoginRepository attempt = repo;
        run(() -> attempt.startWechat(input), result -> {
            if (!appId.equals(Json.str(result, "appId"))) {
                message = "微信应用配置不匹配";
                return;
            }
            wxState = Json.str(result, "state");
            wxExpiry = now() + Math.max(0, Math.min(300, Json.number(result, "expiresIn", 0))) * 1000L;
            if (wxExpiry <= now() || !wxState.matches("[A-Za-z0-9_-]{43}")) {
                cancelWechat("授权信息无效，请重试");
                return;
            }
            String error = launcher.launch(wxState, this);
            if (!error.isEmpty()) cancelWechat(error);
            else message = "等待微信授权…";
        }, false);
    }

    @Override public void response(String state, String code, boolean cancelled) {
        if (!waitingWechat() || busy) return;
        if (cancelled) { cancelWechat("已取消微信授权"); return; }
        if (!LoginForm.callback(wxState, state, wxExpiry, now()) || code == null
                || !code.matches("[A-Za-z0-9_-]{1,256}")) {
            cancelWechat("授权信息不匹配，请重试");
            return;
        }
        wxState = "";
        WechatBridge.forget(this);
        boolean pair = mode == Mode.PAIR;
        viaWechat = true;
        LoginRepository attempt = repo;
        run(() -> attempt.exchange(state, code, pair), result -> {
            if (pair) {
                proof = LoginForm.pair(Json.str(result, "pairingCode"));
                long seconds = Json.number(result, "expiresIn", 0);
                if (proof.isEmpty() || seconds <= 0 || seconds > 300) {
                    proof = "";
                    message = "未收到配对结果，请重试";
                    return;
                }
                mode = Mode.PROOF;
                deadline = now() + seconds * 1000L;
                pairing = "";
            } else authenticated(result);
        }, !pair);
    }

    void cancelWechat(String reason) {
        wxState = "";
        WechatBridge.forget(this);
        message = reason;
        render();
    }

    void reset() {
        newAttempt();
        mode = Mode.LOGIN;
        ticket = challenge = code = message = proof = pairing = "";
        deadline = 0;
        render();
    }

    void pair() { reset(); mode = Mode.PAIR; render(); }

    @Override protected void onCleared() { abandon(); }

    void abandon() {
        if (abandoned) return;
        abandoned = true;
        generation++;
        handler.removeCallbacksAndMessages(null);
        WechatBridge.forget(this);
        if (work != null) work.cancel();
        if (!accepted) repo.api.close(false);
        phone = code = ticket = wxState = pairing = proof = challenge = "";
    }
}
