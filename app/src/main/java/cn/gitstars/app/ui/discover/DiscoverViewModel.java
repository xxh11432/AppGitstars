package cn.gitstars.app.ui.discover;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.SavedStateHandle;

import cn.gitstars.app.data.repo.Rank;
import cn.gitstars.app.data.repo.RankRepository;

public final class DiscoverViewModel extends AndroidViewModel {
    private static final String SELECTION = "discover.rank";
    private final SavedStateHandle saved;
    private final MutableLiveData<RankRepository.State> state = new MutableLiveData<>();
    private final RankRepository repository;
    private Rank selected;

    public DiscoverViewModel(@NonNull Application app, SavedStateHandle saved) {
        super(app);
        this.saved = saved;
        repository = RankRepository.create(app, state::setValue);
        select(Rank.from(saved.get(SELECTION)));
    }

    LiveData<RankRepository.State> state() { return state; }

    void resume() { repository.refreshIfStale(); }

    void select(Rank rank) {
        if (selected == rank) return;
        selected = rank;
        saved.set(SELECTION, rank.type);
        repository.load(rank, false);
    }

    void refresh() {
        if (!state.getValue().loading()) repository.load(selected, true);
    }

    @Override protected void onCleared() {
        repository.close();
    }
}
