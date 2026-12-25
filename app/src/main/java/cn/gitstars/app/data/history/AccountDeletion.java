package cn.gitstars.app.data.history;

import java.net.URI;
import java.util.Collections;

import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Problem;
import cn.gitstars.app.network.Work;
import okhttp3.Cookie;
import okhttp3.HttpUrl;

/** Main-thread, session-scoped latch. No transition from an uncertain result back to DELETE. */
public final class AccountDeletion {
    public enum Phase { IDLE, SUBMITTING, PENDING, CHECKING }
    private Phase phase = Phase.IDLE;
    private String notice = "";
    private Cookie original;

    public Phase phase() { return phase; }
    public String notice() { return notice; }
    public boolean active() { return phase != Phase.IDLE; }

    public boolean canSubmit(String input) { return !active() && "删除".equals(input); }

    boolean begin(Api api, String input) {
        if (!canSubmit(input)) return false;
        original = api.cookies().session();
        if (original == null) return false;
        phase = Phase.SUBMITTING;
        notice = "正在删除账号，请稍候";
        return true;
    }

    void uncertain() {
        phase = Phase.PENDING;
        notice = "状态待核实。尚未确认删除结果，请手动核实旧会话。";
    }

    // A failed DELETE may already have cleared the live jar via Set-Cookie. Check the
    // actual old session, without allowing this read to replace live cookies or the vault.
    Work.Source<Boolean> verification(Api api, long userId) {
        if (phase != Phase.PENDING) return null;
        phase = Phase.CHECKING;
        notice = "正在核实旧会话";
        Cookie session = original;
        return () -> {
            HttpUrl origin = api.url("api/auth/me").resolve("/");
            Api check = new Api(URI.create(origin.toString()));
            try {
                check.cookies().saveFromResponse(origin, Collections.singletonList(session));
                if (check.cookies().session() == null) throw Problem.format();
                return Json.number(check.get("auth/me"), "id", 0) == userId;
            } finally {
                check.close(false);
            }
        };
    }

    void stillActive() {
        phase = Phase.PENDING;
        notice = "状态待核实。旧会话仍有效，暂时无法确认删除结果，请稍后再次核实。";
    }

    void reset() {
        original = null;
        phase = Phase.IDLE;
        notice = "";
    }
}
