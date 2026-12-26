package cn.gitstars.app.ui.explore;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;

import java.text.DateFormat;
import java.util.Date;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.R;
import cn.gitstars.app.data.Accounts;
import cn.gitstars.app.data.explore.ExploreRepository;
import cn.gitstars.app.data.explore.Meta;

public final class ExploreViewModel extends AndroidViewModel {
    final MutableLiveData<ExploreRepository.Results> results = new MutableLiveData<>();
    final MutableLiveData<ExploreRepository.Filters> filters = new MutableLiveData<>();
    final ExploreRepository repository;
    private final Accounts accounts;
    private final Observer<Accounts.State> accountObserver;
    private Meta lastMeta;
    private String updatedAt;
    private long generation = -1;

    // Navigation retains the graph's ViewModel across tab switches without saving search text to a Bundle.
    static ExploreViewModel from(Fragment fragment) {
        var owner = NavHostFragment.findNavController(fragment).getBackStackEntry(R.id.explore);
        return new ViewModelProvider(owner).get(ExploreViewModel.class);
    }

    public ExploreViewModel(@NonNull Application app) {
        super(app);
        repository = ExploreRepository.create(app, results::setValue, this::updateFilters);
        accounts = GitStarsApp.from(app).accounts();
        accountObserver = state -> {
            if (state.generation() != generation) {
                generation = state.generation();
                repository.submit();
            }
        };
        accounts.changes().observeForever(accountObserver);
    }

    // Keep only public facet labels in memory if the ten-minute refresh fails.
    private void updateFilters(ExploreRepository.Filters next) {
        if (next.meta() != null) {
            lastMeta = next.meta();
            updatedAt = DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date());
        }
        String warning = next.error();
        if (!warning.isEmpty()) {
            warning = lastMeta == null ? getApplication().getString(R.string.explore_meta_failed)
                    : getApplication().getString(R.string.explore_cached, updatedAt);
        }
        filters.setValue(new ExploreRepository.Filters(lastMeta, next.loading(), warning));
    }

    @Override protected void onCleared() {
        accounts.changes().removeObserver(accountObserver);
        repository.close();
    }
}
