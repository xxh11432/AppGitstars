package cn.gitstars.app.ui;

import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.navigation.NavDestination;
import androidx.navigation.fragment.NavHostFragment;

import cn.gitstars.app.R;
import cn.gitstars.app.databinding.FragmentEntryBinding;

/** Navigation scaffolding, replaced as each feature is delivered. */
public final class EntryFragment extends Fragment {
    public EntryFragment() {
        super(R.layout.fragment_entry);
    }

    @Override public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        NavDestination destination = NavHostFragment.findNavController(this).getCurrentDestination();
        if (destination != null) FragmentEntryBinding.bind(view).title.setText(destination.getLabel());
    }
}
