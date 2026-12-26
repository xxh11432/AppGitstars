package cn.gitstars.app.ui.detail;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.SavedStateHandle;

import java.util.List;

import cn.gitstars.app.data.detail.DetailRepository;
import cn.gitstars.app.data.detail.DetailRepository.State;
import cn.gitstars.app.data.detail.ReadmeSummary;
import cn.gitstars.app.data.detail.RepoDetail;
import cn.gitstars.app.data.detail.StarHistory;
import cn.gitstars.app.data.repo.Repo;

public final class RepoDetailViewModel extends AndroidViewModel {
    static final String NAME = "detail.fullName";
    private final DetailRepository repository;
    final MutableLiveData<StarHistory> history = new MutableLiveData<>();

    void loadHistory(int days) { repository.history(days, history::setValue); }
    private final MutableLiveData<State<RepoDetail>> detail = new MutableLiveData<>();
    private final MutableLiveData<State<ReadmeSummary>> readme = new MutableLiveData<>();
    private final MutableLiveData<State<List<Repo>>> similar = new MutableLiveData<>();

    public RepoDetailViewModel(@NonNull Application app, SavedStateHandle saved) {
        super(app);
        repository = DetailRepository.create(app, saved.get(NAME));
        loadDetail();
        loadReadme();
        loadSimilar();
    }

    LiveData<State<RepoDetail>> detail() { return detail; }
    LiveData<State<ReadmeSummary>> readme() { return readme; }
    LiveData<State<List<Repo>>> similar() { return similar; }

    void loadDetail() { repository.detail.load(detail::setValue); }
    void loadReadme() { repository.readme.load(readme::setValue); }
    void loadSimilar() { repository.similar.load(similar::setValue); }

    @Override protected void onCleared() { repository.close(); }
}
