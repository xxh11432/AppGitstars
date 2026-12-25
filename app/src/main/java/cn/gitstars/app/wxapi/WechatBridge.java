package cn.gitstars.app.wxapi;

import android.content.Context;
import android.content.Intent;

import com.tencent.mm.opensdk.modelbase.BaseReq;
import com.tencent.mm.opensdk.modelbase.BaseResp;
import com.tencent.mm.opensdk.modelmsg.SendAuth;
import com.tencent.mm.opensdk.openapi.IWXAPI;
import com.tencent.mm.opensdk.openapi.IWXAPIEventHandler;
import com.tencent.mm.opensdk.openapi.WXAPIFactory;
import com.tencent.mm.opensdk.utils.ILog;

import java.lang.ref.WeakReference;

import cn.gitstars.app.BuildConfig;

/** No storage or implicit resume after process death. All calls on the main thread. */
public final class WechatBridge {
    public interface Listener { void response(String state, String code, boolean cancelled); }

    private static WeakReference<Listener> pending = new WeakReference<>(null);
    private static IWXAPI api;
    private WechatBridge() {}

    private static IWXAPI get(Context app) {
        if (api == null) {
            com.tencent.mm.opensdk.utils.Log.setLogImpl(new ILog() {
                public void v(String key, String msg) {}
                public void d(String key, String msg) {}
                public void i(String key, String msg) {}
                public void w(String key, String msg) {}
                public void e(String key, String msg) {}
            });
            api = WXAPIFactory.createWXAPI(app.getApplicationContext(), BuildConfig.WECHAT_APP_ID, true);
        }
        return api;
    }

    public static String launch(Context app, String state, Listener listener) {
        if (BuildConfig.WECHAT_APP_ID.isEmpty()) return "当前环境尚未配置微信登录";
        try {
            IWXAPI sdk = get(app);
            if (!sdk.isWXAppInstalled()) return "未安装微信，可使用短信验证码登录";
            if (!sdk.registerApp(BuildConfig.WECHAT_APP_ID)) return "微信应用配置不可用";
            SendAuth.Req request = new SendAuth.Req();
            request.scope = "snsapi_userinfo";
            request.state = state;
            pending = new WeakReference<>(listener);
            if (sdk.sendReq(request)) return "";
        } catch (RuntimeException ignored) {
            // A missing or unsupported WeChat app should not expose SDK exception details.
        }
        pending.clear();
        return "无法启动微信，请检查微信版本和应用配置";
    }

    public static void forget(Listener listener) {
        if (pending.get() == listener) pending.clear();
    }

    static void handle(Context app, Intent intent) {
        if (pending.get() == null || BuildConfig.WECHAT_APP_ID.isEmpty()) return;
        try {
            get(app).handleIntent(intent, new IWXAPIEventHandler() {
                @Override public void onReq(BaseReq req) {}
                @Override public void onResp(BaseResp response) {
                    Listener listener = pending.get();
                    if (listener == null || !(response instanceof SendAuth.Resp auth)) return;
                    pending.clear();
                    listener.response(auth.state, auth.errCode == BaseResp.ErrCode.ERR_OK ? auth.code : null,
                            auth.errCode == BaseResp.ErrCode.ERR_USER_CANCEL);
                }
            });
        } catch (RuntimeException ignored) {
            // Ignore untrusted or malformed external intents.
        }
    }
}
