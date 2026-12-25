package cn.gitstars.app;

import android.app.Application;
import android.content.Context;

import java.net.URI;

import cn.gitstars.app.data.Accounts;
import cn.gitstars.app.network.AndroidVault;
import cn.gitstars.app.network.Gateway;

public class GitStarsApp extends Application {
    private Accounts accounts;

    @Override public void onCreate() {
        super.onCreate();
        accounts = createAccounts();
        accounts.restore();
    }

    protected Accounts createAccounts() {
        URI base = Gateway.configured();
        return new Accounts(base, new AndroidVault(this, base == null ? "" : base.toString()));
    }

    public static GitStarsApp from(Context context) {
        return (GitStarsApp) context.getApplicationContext();
    }

    public Accounts accounts() { return accounts; }
}
