package cn.gitstars.app;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.runner.AndroidJUnitRunner;

import cn.gitstars.app.data.Accounts;
import cn.gitstars.app.data.interview.LocalInterviewRepository;
import cn.gitstars.app.data.skills.SkillBookmarks;

/** Instrumentation must never restore an installed account or use a configured gateway. */
public final class IsolatedRunner extends AndroidJUnitRunner {
    @Override public Application newApplication(ClassLoader loader, String name, Context context)
            throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        return super.newApplication(TestApp.class.getClassLoader(), TestApp.class.getName(), context);
    }

    public static final class TestApp extends GitStarsApp implements cn.gitstars.app.data.explore.ExploreRepository.Loopback {
        // A single in-memory database shared by the isolated activities in this test process.
        @Override protected String databaseName() { return null; }
        public volatile int explorePort;
        @Override public int explorePort() { return explorePort; }
        public Accounts isolated;

        @Override public SharedPreferences getSharedPreferences(String name, int mode) {
            if (SkillBookmarks.FILE.equals(name) || LocalInterviewRepository.FILE.equals(name)) {
                name = "instrumentation_" + name;
            }
            return super.getSharedPreferences(name, mode);
        }

        @Override protected Accounts createAccounts() { return new Accounts(null, new AuthFixture.Memory()); }
        @Override public Accounts accounts() { return isolated == null ? super.accounts() : isolated; }
    }
}
