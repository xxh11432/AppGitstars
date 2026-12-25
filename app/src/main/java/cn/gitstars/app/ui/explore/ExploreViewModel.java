package cn.gitstars.app.ui.explore;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.R;
import cn.gitstars.app.data.Accounts;
import cn.gitstars.app.data.explore.ExploreRepository;

public final class ExploreViewModel extends AndroidViewModel {
    final MutableLiveData<ExploreRepository.Results> results = new MutableLiveData<>();
    final MutableLiveData<ExploreRepository.Filters> filters = new MutableLiveData<>();
    final ExploreRepository repository;
    private final Accounts accounts;
    private final Observer<Accounts.State> accountObserver;
    private long generation = -1;

    // Navigation retains the graph's ViewModel across tab switches without saving search text to a Bundle.
    static ExploreViewModel from(Fragment fragment) {
        var owner = NavHostFragment.findNavController(fragment).getBackStackEntry(R.id.explore);
        return new ViewModelProvider(owner).get(ExploreViewModel.class);
    }

    public ExploreViewModel(@NonNull Application app) {
        super(app);
        repository = ExploreRepository.create(app, results::setValue, filters::setValue);
        accounts = GitStarsApp.from(app).accounts();
        accountObserver = state -> {
            if (state.generation() != generation) {
                generation = state.generation();
                repository.submit();
            }
        };
        accounts.changes().observeForever(accountObserver);
    }

    @Override protected void onCleared() {
        accounts.changes().removeObserver(accountObserver);
        repository.close();
    }
}
