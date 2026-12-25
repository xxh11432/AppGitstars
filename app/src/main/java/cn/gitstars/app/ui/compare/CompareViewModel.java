package cn.gitstars.app.ui.compare;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.data.Accounts;
import cn.gitstars.app.data.compare.CompareRepository;
import cn.gitstars.app.data.compare.CompareState;

public final class CompareViewModel extends AndroidViewModel {
    final Accounts accounts;
    final CompareRepository compare;
    final MutableLiveData<CompareState> state = new MutableLiveData<>();
    private final Observer<Accounts.State> observer = this::bind;

    public CompareViewModel(@NonNull Application app) {
        super(app);
        accounts = GitStarsApp.from(app).accounts();
        Handler main = new Handler(Looper.getMainLooper());
        compare = new CompareRepository(accounts.basket(), main::post, state::setValue,
                accounts::expired, accounts::refreshAfterAi);
        accounts.changes().observeForever(observer);
    }

    private void bind(Accounts.State account) {
        compare.bind(account.generation(), account.signedIn() ? accounts.api() : null);
    }

    @Override protected void onCleared() {
        accounts.changes().removeObserver(observer);
        compare.close();
    }
}
