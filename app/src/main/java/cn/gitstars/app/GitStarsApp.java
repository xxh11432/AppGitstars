package cn.gitstars.app;

import android.app.Application;
import android.content.Context;

import java.net.URI;

import cn.gitstars.app.data.Accounts;
import cn.gitstars.app.data.interview.EcosystemSync;
import cn.gitstars.app.data.repo.PublicCache;
import cn.gitstars.app.network.Work;
import cn.gitstars.app.network.AndroidVault;
import cn.gitstars.app.network.Gateway;

public class GitStarsApp extends Application {
    private Accounts accounts;
    private PublicCache database;
    private EcosystemSync sync;

    public EcosystemSync sync() { return sync; }

    public PublicCache database() { return database; }

    protected String databaseName() { return PublicCache.FILE; }

    @Override public void onCreate() {
        super.onCreate();
        database = new PublicCache(this, databaseName());
        Work.run(database::getWritableDatabase, ignored -> {}, ignored -> {});
        accounts = createAccounts();
        sync = new EcosystemSync(this);
        accounts.restore();
        if (getClass() == GitStarsApp.class) accounts.changes().observeForever(sync::accountChanged);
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
