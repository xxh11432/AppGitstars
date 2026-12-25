package cn.gitstars.app.ui.match;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.data.Accounts;
import cn.gitstars.app.data.favorites.Favorites;
import cn.gitstars.app.data.match.MatchRepository;
import cn.gitstars.app.data.match.MatchRequest;
import cn.gitstars.app.data.match.MatchState;
import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Work;

public final class MatchViewModel extends AndroidViewModel {
    final Accounts accounts;
    final MatchRepository match;
    final MutableLiveData<MatchState> state = new MutableLiveData<>();
    private final Observer<Accounts.State> observer = this::bind;
    private Work loading;
    private String loadError = "";

    public MatchViewModel(@NonNull Application application) {
        super(application);
        accounts = GitStarsApp.from(application).accounts();
        Handler main = new Handler(Looper.getMainLooper());
        match = new MatchRepository(main::post, state::setValue, accounts::expired,
                () -> refreshQuota(accounts));
        accounts.changes().observeForever(observer);
    }

    // Favorites coalesces concurrent GETs. A read started before this terminal may be stale.
    private static void refreshQuota(Accounts accounts) {
        Favorites store = accounts.favorites();
        if (!store.refreshingQuota()) {
            store.refreshQuota();
            return;
        }
        long generation = store.generation();
        accounts.favoriteChanges().observeForever(new Observer<>() {
            @Override public void onChanged(Favorites current) {
                if (generation == current.generation() && current.refreshingQuota()) return;
                accounts.favoriteChanges().removeObserver(this);
                if (generation == current.generation()) current.refreshQuota();
            }
        });
    }

    private void bind(Accounts.State account) {
        if (account.generation() != match.state().generation()) {
            if (loading != null) loading.cancel();
            loading = null;
            loadError = "";
        }
        match.bind(account.generation(), account.signedIn() ? accounts.api() : null);
    }

    boolean loading() { return loading != null; }
    String loadError() { return loadError; }

    void loadIdea(long id) {
        Api snapshot = accounts.api();
        if (id <= 0 || !accounts.current(snapshot) || loading != null) return;
        long generation = accounts.state().generation();
        loading = Work.run(() -> MatchRequest.load(snapshot, id), request -> {
            if (generation != accounts.state().generation() || !accounts.current(snapshot)) return;
            loading = null;
            match.useIdea(generation, request);
        }, error -> {
            if (generation != accounts.state().generation() || !accounts.current(snapshot)) return;
            loading = null;
            if (error.status == 401) accounts.expired(snapshot, error);
            else {
                loadError = error.display();
                state.setValue(match.state());
            }
        });
    }

    @Override protected void onCleared() {
        accounts.changes().removeObserver(observer);
        if (loading != null) loading.cancel();
        match.close();
    }
}
