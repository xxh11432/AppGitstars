package cn.gitstars.app.ui.history;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.data.Accounts;
import cn.gitstars.app.data.history.HistoryRepository;
import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Problem;

public final class HistoryViewModel extends AndroidViewModel {
    // One deletion latch for every window using the same app account. Keep it across
    // leaving and reopening the screen, but release all rows as the last viewer leaves.
    private static Session active;
    final Session session;
    private boolean started;

    static Session viewing() { return active; }

    public HistoryViewModel(@NonNull Application application) {
        super(application);
        Accounts accounts = GitStarsApp.from(application).accounts();
        if (active == null || active.accounts != accounts) active = new Session(accounts);
        session = active;
        if (++session.viewers == 1 && !session.store.deletion().active()) {
            accounts.changes().observeForever(session.observer);
        }
    }

    void start(long id, long generation) {
        if (started) return;
        started = true;
        if (id > 0 && generation == session.store.generation()) session.store.openComparison(id);
        else if (session.viewers == 1) session.store.refresh();
    }

    @Override protected void onCleared() {
        if (--session.viewers == 0) session.store.releasePage();
    }

    static final class Session implements HistoryRepository.Session {
        final Accounts accounts;
        final MutableLiveData<HistoryRepository> changes = new MutableLiveData<>();
        final HistoryRepository store = new HistoryRepository(this, this::publish);
        final Observer<Accounts.State> observer = this::bind;
        int viewers;

        Session(Accounts accounts) { this.accounts = accounts; }

        private void bind(Accounts.State state) {
            // The first load belongs to start(), which knows the requested comparison.
            boolean switched = store.generation() >= 0 && state.generation() != store.generation();
            store.bind(state.generation(), state.id(), state.signedIn() ? accounts.api() : null);
            if (switched && state.signedIn() && viewers > 0) store.refresh();
            else publish();
        }

        private void publish() {
            changes.setValue(store);
            if (viewers == 0 && !store.deletion().active()) {
                accounts.changes().removeObserver(observer);
                if (active == this) active = null;
            }
        }

        @Override public void expired(Api snapshot, Problem error) {
            accounts.expired(snapshot, error);
        }

        @Override public void clear(Api snapshot, String notice) {
            if (accounts.current(snapshot)) accounts.clear(notice);
        }
    }
}
