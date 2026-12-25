package cn.gitstars.app.ui.chat;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import com.google.gson.JsonElement;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.data.Accounts;
import cn.gitstars.app.data.chat.ChatRepository;
import cn.gitstars.app.data.chat.ChatStreamReducer.Phase;
import cn.gitstars.app.network.Api;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.network.Work;

/** Scoped to the assistant navigation graph, including while its tab is saved. */
public final class ChatViewModel extends AndroidViewModel {
    final MutableLiveData<ChatRepository.State> state = new MutableLiveData<>();
    final MutableLiveData<String> quota = new MutableLiveData<>("");
    final Accounts accounts;
    final ChatRepository chat;
    private final Observer<Accounts.State> observer = this::accountChanged;
    private Work refresh;

    public ChatViewModel(@NonNull Application application) {
        super(application);
        accounts = GitStarsApp.from(application).accounts();
        Handler main = new Handler(Looper.getMainLooper());
        chat = new ChatRepository(main::post, this::render, accounts::expired);
        accounts.changes().observeForever(observer);
    }

    private void accountChanged(Accounts.State account) {
        if (chat.state().generation() != account.generation()) {
            if (refresh != null) refresh.cancel();
            quota.setValue(quotaLabel(Json.child(account.me(), "quota")));
        }
        chat.bind(account.generation(), account.signedIn() ? accounts.api() : null);
    }

    private static String quotaLabel(JsonElement data) {
        JsonElement chat = Json.child(data, "chat");
        long used = Json.number(chat, "used", -1), limit = Json.number(chat, "limit", -1);
        return used < 0 || limit < 0 ? "" : "今日已用 " + used + "/" + limit;
    }

    private void render(ChatRepository.State next) {
        state.setValue(next);
        if (next.last() == null || next.last().answer().phase() != Phase.DONE) return;
        Api snapshot = accounts.api();
        if (refresh != null) refresh.cancel();
        refresh = Work.run(() -> snapshot.get("quota"), data -> {
            if (accounts.current(snapshot) && accounts.state().generation() == next.generation()) {
                quota.setValue(quotaLabel(data));
            }
        }, error -> accounts.expired(snapshot, error));
    }

    @Override protected void onCleared() {
        accounts.changes().removeObserver(observer);
        if (refresh != null) refresh.cancel();
        chat.bind(-1, null);
    }
}
