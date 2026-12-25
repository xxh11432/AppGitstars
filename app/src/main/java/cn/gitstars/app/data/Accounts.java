package cn.gitstars.app.data;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import com.google.gson.JsonElement;

import java.net.URI;
import java.util.Collections;
import java.util.List;

import cn.gitstars.app.data.compare.CompareBasket;
import cn.gitstars.app.data.favorites.Favorites;
import cn.gitstars.app.data.match.MatchRequest;
import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Problem;
import cn.gitstars.app.network.SessionVault;
import cn.gitstars.app.network.Work;
import okhttp3.Cookie;
import okhttp3.HttpUrl;

/** Main-thread account boundary. Workers hold a snapshot, never a pointer to the next account. */
public final class Accounts {
    public record State(long generation, long id, JsonElement me, boolean restoring, String notice, boolean retryRestore) {
        private State(long generation, long id, JsonElement me, boolean restoring, String notice) {
            this(generation, id, me, restoring, notice, false);
        }
        public boolean signedIn() { return id > 0; }
        @Override public String toString() { return "AccountState[generation=" + generation + "]"; }
    }

    private final URI base;
    private final SessionVault vault;
    private final MutableLiveData<State> changes = new MutableLiveData<>(new State(0, 0, null, false, ""));
    private final MutableLiveData<Favorites> favoriteChanges = new MutableLiveData<>();
    private final Favorites favorites = new Favorites(this::expired, this::notifyFavorites);
    private final MutableLiveData<List<String>> basketChanges = new MutableLiveData<>(Collections.emptyList());
    private final CompareBasket basket = new CompareBasket(basketChanges::setValue);
    private final MutableLiveData<MatchRequest> suggestion = new MutableLiveData<>();
    private Api api;
    private Work restore;
    private Api restoringApi;

    public Accounts(URI base, SessionVault vault) {
        this.base = base;
        this.vault = vault;
    }

    public LiveData<State> changes() { return changes; }
    public Favorites favorites() { return favorites; }
    public CompareBasket basket() { return basket; }
    public LiveData<List<String>> basketChanges() { return basketChanges; }
    public LiveData<MatchRequest> suggestion() { return suggestion; }
    public void suggest(long generation, MatchRequest request) {
        if (state().signedIn() && generation == state().generation()) suggestion.setValue(request);
    }

    // A query in flight before an AI terminal may return stale usage.
    public void refreshAfterAi() {
        if (!favorites.refreshingQuota()) {
            favorites.refreshQuota();
            return;
        }
        long generation = favorites.generation();
        favoriteChanges.observeForever(new Observer<>() {
            @Override public void onChanged(Favorites current) {
                if (generation == current.generation() && current.refreshingQuota()) return;
                favoriteChanges.removeObserver(this);
                if (generation == current.generation()) current.refreshQuota();
            }
        });
    }
    public LiveData<Favorites> favoriteChanges() { return favoriteChanges; }
    private void notifyFavorites() { favoriteChanges.setValue(favorites); }

    private void changeAccount(State next) {
        suggestion.setValue(null);
        if (!next.signedIn()) basket.clear();
        favorites.bind(next.generation(), api, next.me());
        changes.setValue(next);
    }
    public State state() { return changes.getValue(); }
    public boolean configured() { return base != null; }
    public Api api() { return api; }
    public boolean current(Api snapshot) { return snapshot != null && api == snapshot && state().signedIn(); }
    public LoginRepository attempt() { return new LoginRepository(new Api(base)); }

    public void restore() {
        if (base == null || state().signedIn() || state().restoring()) return;
        long generation = state().generation();
        changes.setValue(new State(generation, 0, null, true, ""));
        Api candidate = restoringApi = new Api(base);
        restore = Work.run(() -> {
            if (!candidate.cookies().restore(vault)) return null;
            return new LoginRepository(candidate).confirm();
        }, me -> {
            restoringApi = null;
            if (generation != state().generation()) { candidate.close(false); return; }
            if (me != null && accept(generation, candidate, me)) return;
            candidate.close(false);
            vault.clear();
            changes.setValue(new State(generation, 0, null, false, ""));
        }, error -> {
            restoringApi = null;
            candidate.close(false);
            if (generation == state().generation()) {
                if (error.status == 401) vault.clear();
                changes.setValue(new State(generation, 0, null, false, error.status == 401
                        ? "登录已过期，请重新登录" : "暂时无法确认账号，请检查网络后重试", error.status != 401));
            }
        });
    }

    public boolean accept(long generation, Api candidate, JsonElement me) {
        if (state().generation() != generation || state().signedIn()
                || restoringApi != null && restoringApi != candidate) {
            if (api != candidate) candidate.close(false);
            return false;
        }
        long id = Json.number(me, "id", 0);
        if (id <= 0 || candidate.cookies() == null || candidate.cookies().session() == null) {
            candidate.close(false);
            return false;
        }
        cancelRestore();
        if (!state().restoring()) vault.clear();
        api = candidate;
        Work.run(() -> { candidate.cookies().persistAfterConfirmation(vault); return true; },
                done -> {}, ignored -> {});
        changeAccount(new State(state().generation() + 1, id, me, false, ""));
        return true;
    }

    public void expired(Api candidate, Problem failure) {
        if (current(candidate) && failure.status == 401) clear("登录已过期，请重新登录");
    }

    /** Revoke using a detached snapshot. A late response cannot write into a new jar or vault. */
    public void logout() {
        Cookie session = api == null ? null : api.cookies().session();
        clear("");
        if (session == null) return;
        long generation = state().generation();
        Api revoke = new Api(base);
        revoke.cookies().saveFromResponse(HttpUrl.get(base.toString()), Collections.singletonList(session));
        Work.run(() -> {
            try { return revoke.post("auth/logout", Json.body()); }
            finally { revoke.close(false); }
        }, ignored -> {}, error -> {
            if (generation == state().generation() && !state().restoring() && error.status != 401) {
                changes.setValue(new State(generation, 0, null, false, "已退出本机，服务端退出未确认"));
            }
        });
    }

    private void cancelRestore() {
        if (restore != null) restore.cancel();
        if (restoringApi != null) restoringApi.close(false);
        restoringApi = null;
        restore = null;
    }

    public void clear(String notice) {
        cancelRestore();
        if (api != null) api.close(false);
        api = null;
        vault.clear();
        changeAccount(new State(state().generation() + 1, 0, null, false, notice));
    }
}
