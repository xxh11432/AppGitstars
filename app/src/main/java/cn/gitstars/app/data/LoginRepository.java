package cn.gitstars.app.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Problem;
import okhttp3.Cookie;

import static cn.gitstars.app.network.Json.*;

public final class LoginRepository {
    public final Api api;
    private Cookie anonymous;

    public LoginRepository(Api api) { this.api = api; }

    public JsonElement send(String phone) throws Problem {
        JsonElement sent = api.post("auth/phone/send", body("phoneE164", phone), 202);
        if (str(sent, "challengeId").isEmpty() || number(sent, "expiresIn", 0) <= 0
                || number(sent, "expiresIn", 0) > 86400 || number(sent, "retryAfter", -1) < 0
                || number(sent, "retryAfter", -1) > 86400) throw Problem.format();
        return sent;
    }

    public JsonElement verify(String id, String code) throws Problem {
        anonymous = api.cookies().session();
        return result(api.post("auth/phone/verify", body("challengeId", id, "code", code)), false);
    }

    public JsonElement register(boolean wechat, String ticket) throws Problem {
        anonymous = api.cookies().session();
        return result(api.post("auth/" + (wechat ? "wechat" : "phone") + "/register",
                body("registrationTicket", ticket), 201), true);
    }

    public JsonElement startWechat(String pairingCode) throws Problem {
        return pairingCode.isEmpty() ? api.post("auth/wechat/start", new JsonObject())
                : api.post("auth/wechat/pair/start", body("pairingCode", pairingCode));
    }

    public JsonElement exchange(String state, String code, boolean pair) throws Problem {
        JsonObject data = body("state", state, "code", code);
        if (pair) return api.post("auth/wechat/pair/exchange", data);
        anonymous = api.cookies().session();
        return result(api.post("auth/wechat/exchange", data), false);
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
