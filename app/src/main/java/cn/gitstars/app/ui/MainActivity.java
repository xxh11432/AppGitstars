package cn.gitstars.app.ui;

import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.navigation.ui.NavigationUI;

import cn.gitstars.app.R;
import cn.gitstars.app.databinding.ActivityMainBinding;

public final class MainActivity extends AppCompatActivity {
    private ActivityMainBinding binding;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        Views.content(this, binding.getRoot());
        NavHostFragment host = (NavHostFragment) getSupportFragmentManager()
                .findFragmentById(R.id.host);
        if (host == null) throw new IllegalStateException("Missing navigation host");
        NavController nav = host.getNavController();
        NavigationUI.setupWithNavController(binding.navigation, nav);
        binding.navigation.setOnItemReselectedListener(item -> {
            if (nav.getCurrentDestination() != null && nav.getCurrentDestination().getParent() != null
                    && nav.getCurrentDestination().getParent().getId() == item.getItemId()) {
                nav.popBackStack(nav.getCurrentDestination().getParent().getStartDestinationId(), false);
            }
        });
    }

    public void openTab(int id) {
        binding.navigation.setSelectedItemId(id);
    }
}
