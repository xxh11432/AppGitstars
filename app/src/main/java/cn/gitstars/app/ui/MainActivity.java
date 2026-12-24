package cn.gitstars.app.ui;

import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.navigation.ui.NavigationUI;

import cn.gitstars.app.R;
import cn.gitstars.app.databinding.ActivityMainBinding;

public final class MainActivity extends AppCompatActivity {
    private ActivityMainBinding binding;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (view, insets) -> {
            Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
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
