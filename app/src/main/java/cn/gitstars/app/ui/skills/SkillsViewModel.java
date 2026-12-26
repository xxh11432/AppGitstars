package cn.gitstars.app.ui.skills;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;

import cn.gitstars.app.data.explore.ExploreQuery;
import cn.gitstars.app.data.explore.ExploreRepository;

public final class SkillsViewModel extends AndroidViewModel {
    final MutableLiveData<ExploreRepository.Results> results = new MutableLiveData<>();
    final ExploreRepository repository;
    String host = "";
    String kind = "";
    String search = "";
    boolean savedOnly;

    public SkillsViewModel(@NonNull Application app) {
        super(app);
        repository = ExploreRepository.create(app, results::setValue, ignored -> {});
        query();
    }

    void query() {
        if (!savedOnly) repository.apply(ExploreQuery.DEFAULT.change(ExploreQuery.Filter.POOL, "skill")
                .change(ExploreQuery.Filter.SKILL_KIND, kind).search(search));
    }

    @Override protected void onCleared() { repository.close(); }
}
