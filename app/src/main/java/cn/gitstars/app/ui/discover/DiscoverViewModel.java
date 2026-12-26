package cn.gitstars.app.ui.discover;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.SavedStateHandle;

import java.util.regex.Pattern;

import cn.gitstars.app.data.repo.Rank;
import cn.gitstars.app.data.repo.RankRepository;
import cn.gitstars.app.data.repo.Repo;
import cn.gitstars.app.data.explore.ExploreQuery;
import cn.gitstars.app.data.explore.ExploreRepository;

public final class DiscoverViewModel extends AndroidViewModel {
    private static final String SELECTION = "discover.rank";
    private static final String FILTER = "discover.scenario";
    private static final String SLIDE = "discover.slide";
    private final SavedStateHandle saved;
    private final MutableLiveData<RankRepository.State> state = new MutableLiveData<>();
    private final RankRepository repository;
    private Rank selected;
    final MutableLiveData<ExploreRepository.Results> skills = new MutableLiveData<>();
    final MutableLiveData<ExploreRepository.Filters> languages = new MutableLiveData<>();
    private final ExploreRepository catalog;

    public DiscoverViewModel(@NonNull Application app, SavedStateHandle saved) {
        super(app);
        this.saved = saved;
        repository = RankRepository.create(app, state::setValue);
        select(Rank.from(saved.get(SELECTION)));
        catalog = ExploreRepository.create(app, skills::setValue, languages::setValue);
        catalog.apply(ExploreQuery.DEFAULT.change(ExploreQuery.Filter.POOL, "skill"));
    }

    LiveData<RankRepository.State> state() { return state; }

    enum Scenario {
        ALL(""), ANDROID("android|安卓"), HOSTED("self[-_ ]?host|自托管|私有化部署"),
        CLI("(?<![a-z0-9])cli(?![a-z0-9])|command[-_ ]?line|terminal|命令行|终端");

        private final Pattern pattern;

        Scenario(String query) { pattern = Pattern.compile(query, Pattern.CASE_INSENSITIVE); }

        boolean matches(Repo repo) {
            if (this == ALL) return true;
            String text = String.join(" ", repo.fullName(), repo.name(), repo.description(),
                    repo.descriptionZh(), repo.repoSummary(), repo.language(), repo.platform(), repo.category(),
                    String.join(" ", repo.platforms()), String.join(" ", repo.topics()));
            return pattern.matcher(text).find();
        }
    }

    Scenario scenario() {
        String name = saved.get(FILTER);
        for (Scenario value : Scenario.values()) if (value.name().equals(name)) return value;
        return Scenario.ALL;
    }

    void filter(Scenario scenario) { saved.set(FILTER, scenario.name()); }

    int slide() {
        Integer index = saved.get(SLIDE);
        return index == null ? 0 : index;
    }

    void slide(int index) { saved.set(SLIDE, index); }

    void resume() {
        repository.refreshIfStale();
        catalog.loadMeta(false);
    }

    void select(Rank rank) {
        if (selected == rank) return;
        if (selected != null) slide(0);
        selected = rank;
        saved.set(SELECTION, rank.type);
        repository.load(rank, false);
    }

    void refresh() {
        if (!state.getValue().loading()) repository.load(selected, true);
        if (!skills.getValue().loading()) catalog.submit();
        catalog.loadMeta(true);
    }

    @Override protected void onCleared() {
        repository.close();
        catalog.close();
    }
}
