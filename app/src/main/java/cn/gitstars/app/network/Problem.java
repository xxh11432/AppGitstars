package cn.gitstars.app.network;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Never exposes raw HTTP response bodies or transport exceptions to logs or views. */
public final class Problem extends Exception {
    public final int status;
    public final String code;
    public final int waitSeconds;
    public final String reference;

    public Problem(int status, String code, String message, int waitSeconds, String reference) {
        super(message);
        this.status = status;
        this.code = code;
        this.waitSeconds = waitSeconds;
        this.reference = reference;
    }

    public static Problem local(String message) {
        return new Problem(0, "local", message, 0, "");
    }

    public static Problem offline() {
        return new Problem(0, "offline", "连接中断，请检查网络后重试", 0, "");
    }

    public static Problem format() { return local("服务返回的数据不完整，请稍后再试"); }

    public static Problem from(int status, JsonElement response, String retry, String requestId) {
        JsonObject data = Json.object(response);
        if (data.has("detail") && data.get("detail").isJsonObject()) data = Json.child(data, "detail");
        int header = 0;
        try { header = Integer.parseInt(retry); } catch (NumberFormatException ignored) {}
        int wait = (int) Math.min(86400, Math.max(0, Json.number(data, "retryAfter", header)));
        String code = Json.str(data, "code");
        if (!code.matches("[A-Za-z_0-9]{1,64}")) code = "";
        String message = switch (status) {
            case 400, 422 -> "提交的信息有误，请检查后重试";
            case 401 -> "登录已过期，请重新登录";
            case 403 -> "无法验证本次操作，请刷新后重试";
            case 404 -> "记录不可用";
            case 409 -> "登录方式已绑定，请使用原账号或联系支持";
            case 429 -> wait > 0 ? "请求过于频繁，请在 " + wait + " 秒后重试" : "请求过于频繁，请稍后再试";
            default -> "服务暂时不可用，请稍后再试";
        };
        if ("invalid_input".equals(code)) message = "验证信息有误或已过期，请检查后重新获取";
        if ("email_unavailable".equals(code)) message = "邮件发送未确认，请稍后重试";
        if ("github_unavailable".equals(code)) message = "GitHub 登录暂不可用，请稍后重试";
        if ("already_authenticated".equals(code)) message = "当前会话已登录，请返回核对账号";
        if ("auth_unavailable".equals(code)) message = "登录服务暂时不可用，请稍后重试";
        if ("recent_auth_required".equals(code)) message = "请先在网页重新验证原账号";
        String id = requestId != null && requestId.matches("[a-fA-F0-9]{8}(-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}") ? requestId : "";
        return new Problem(status, code, message, wait, id);
    }

    public String display() {
        return reference.isEmpty() ? getMessage() : getMessage() + "\n请求编号 " + reference;
    }
}
