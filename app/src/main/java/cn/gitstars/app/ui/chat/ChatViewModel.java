package cn.gitstars.app.ui.chat;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.R;
import cn.gitstars.app.data.Accounts;
import cn.gitstars.app.data.chat.ChatRepository;
import cn.gitstars.app.data.chat.ChatStreamReducer.Phase;
import cn.gitstars.app.data.compare.CompareBasket;
import cn.gitstars.app.data.detail.DetailRepository;
import cn.gitstars.app.data.detail.SafeLinks;

/** Scoped to the assistant navigation graph, including while its tab is saved. */
public final class ChatViewModel extends AndroidViewModel {
    final MutableLiveData<ChatRepository.State> state = new MutableLiveData<>();
    final Accounts accounts;
    final ChatRepository chat;
    private final Observer<Accounts.State> observer = this::accountChanged;
    final MutableLiveData<String> resolving = new MutableLiveData<>("");
    private DetailRepository lookup;

    public ChatViewModel(@NonNull Application application) {
        super(application);
        accounts = GitStarsApp.from(application).accounts();
        Handler main = new Handler(Looper.getMainLooper());
        chat = new ChatRepository(main::post, this::render, accounts::expired);
        accounts.changes().observeForever(observer);
    }

    private void accountChanged(Accounts.State account) {
        if (chat.state().generation() != account.generation()) cancelLookup();
        chat.bind(account.generation(), account.signedIn() ? accounts.api() : null);
    }

    private void render(ChatRepository.State next) {
        state.setValue(next);
        // Match and Chat consume the same allowance. Both headers observe the shared refresh.
        if (next.last() != null && next.last().answer().phase() == Phase.DONE) accounts.refreshAfterAi();
    }

    // Chat citations include a name but no repository ID. Resolve only on an explicit add.
    void compare(String name) {
        var basket = accounts.basket();
        if (lookup != null || !accounts.state().signedIn() || !SafeLinks.validName(name) || basket.contains(name)) return;
        lookup = DetailRepository.create(getApplication(), name);
        resolving.setValue(name);
        lookup.detail.load(state -> {
            if (state.loading()) return;
            cancelLookup();
            int message = R.string.chat_lookup_failed;
            if (state.data() != null) {
                var repo = state.data().repo();
                CompareBasket.Result result = basket.add(repo.id(), repo.fullName());
                if (result == CompareBasket.Result.ADDED || result == CompareBasket.Result.DUPLICATE) {
                    message = R.string.compare_added;
                } else if (result == CompareBasket.Result.FULL) message = R.string.compare_full;
            }
            Toast.makeText(getApplication(), message, Toast.LENGTH_SHORT).show();
        });
    }

    private void cancelLookup() {
        if (lookup == null) return;
        lookup.close();
        lookup = null;
        resolving.setValue("");
    }

    @Override protected void onCleared() {
        cancelLookup();
        accounts.changes().removeObserver(observer);
        chat.bind(-1, null);
    }
}
