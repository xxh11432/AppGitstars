package cn.gitstars.app.wxapi;

import android.app.Activity;
import android.os.Bundle;

public final class CallbackActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        WechatBridge.handle(this, getIntent());
        finish();
    }
}
