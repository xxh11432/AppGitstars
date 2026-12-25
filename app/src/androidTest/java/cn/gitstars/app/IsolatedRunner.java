package cn.gitstars.app;

import android.app.Application;
import android.content.Context;

import androidx.test.runner.AndroidJUnitRunner;

import cn.gitstars.app.data.Accounts;

/** Instrumentation must never restore an installed account or use a configured gateway. */
public final class IsolatedRunner extends AndroidJUnitRunner {
    @Override public Application newApplication(ClassLoader loader, String name, Context context)
            throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        return super.newApplication(TestApp.class.getClassLoader(), TestApp.class.getName(), context);
    }

    public static final class TestApp extends GitStarsApp {
        public Accounts isolated;

        @Override protected Accounts createAccounts() { return new Accounts(null, new AuthFixture.Memory()); }
        @Override public Accounts accounts() { return isolated == null ? super.accounts() : isolated; }
    }
}
