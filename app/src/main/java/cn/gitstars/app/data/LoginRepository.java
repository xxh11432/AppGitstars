package cn.gitstars.app.data;

import com.google.gson.JsonElement;

import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Problem;
import okhttp3.Cookie;

import static cn.gitstars.app.network.Json.*;

public final class LoginRepository {
    public final Api api;
    private Cookie anonymous;

    public LoginRepository(Api api) { this.api = api; }

    public JsonElement send(String email) throws Problem {
        JsonElement sent = api.post("auth/email/send", body("email", email), 202);
        if (str(sent, "challengeId").isEmpty() || number(sent, "expiresIn", 0) <= 0
                || number(sent, "expiresIn", 0) > 86400 || number(sent, "retryAfter", -1) < 0
                || number(sent, "retryAfter", -1) > 86400) throw Problem.format();
        return sent;
    }

    public JsonElement verify(String id, String code) throws Problem {
        anonymous = api.cookies().session();
        return result(api.post("auth/email/verify", body("challengeId", id, "code", code)), false);
    }

    public JsonElement register(boolean github, String ticket) throws Problem {
        anonymous = api.cookies().session();
        return result(api.post("auth/" + (github ? "github" : "email") + "/register",
                body("registrationTicket", ticket), 201), true);
    }

    public JsonElement startGithub(String redirectUri) throws Problem {
        try {
            return api.post("auth/github/start", body("redirectUri", redirectUri));
        } catch (Problem error) {
            if (error.status != 401) throw error;
            throw new Problem(error.status, error.code, "当前服务无法发起 GitHub 登录，请稍后重试",
                    error.waitSeconds, error.reference);
        }
    }

    public JsonElement exchange(String state, String code) throws Problem {
        anonymous = api.cookies().session();
        return result(api.post("auth/github/exchange", body("state", state, "code", code)), false);
    }

    private JsonElement result(JsonElement data, boolean registration) throws Problem {
        if (!registration && "registration_required".equals(str(data, "status"))
                && !str(data, "registrationTicket").isEmpty()) return data;
        if (!"authenticated".equals(str(data, "status"))) throw Problem.format();
        return confirm();
    }

    public JsonElement confirm() throws Problem {
        api.invalidateToken();
        api.csrf();
        JsonElement me = api.get("auth/me");
        Cookie current = api.cookies().session();
        if (number(me, "id", 0) <= 0 || current == null
                || anonymous != null && anonymous.value().equals(current.value())) throw Problem.format();
        return me;
    }
}
