package cn.gitstars.app.ui;

import android.animation.ValueAnimator;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.view.animation.PathInterpolator;

import androidx.appcompat.app.AppCompatActivity;
import androidx.navigation.NavController;
import androidx.navigation.NavOptions;
import androidx.navigation.fragment.NavHostFragment;
import androidx.navigation.ui.NavigationUI;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.R;
import cn.gitstars.app.databinding.ActivityMainBinding;

public final class MainActivity extends AppCompatActivity {
    private ActivityMainBinding binding;
    private NavController nav;
    private boolean hasSelection;
    private boolean dockVisible;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        Views.content(this, binding.getRoot());
        NavHostFragment host = (NavHostFragment) getSupportFragmentManager()
                .findFragmentById(R.id.host);
        if (host == null) throw new IllegalStateException("Missing navigation host");
        nav = host.getNavController();
        NavigationUI.setupWithNavController(binding.navigation, nav);
        binding.navigation.setOnItemSelectedListener(this::selectTab);
        binding.navigation.setOnItemReselectedListener(this::selectTab);
        binding.compareDock.setOnClickListener(view -> openTab(R.id.compare));
        nav.addOnDestinationChangedListener((controller, destination, args) -> updateDock());
        GitStarsApp.from(this).accounts().basketChanges().observe(this, names -> {
            hasSelection = !names.isEmpty();
            if (hasSelection) binding.compareDock.bind(names);
            updateDock();
        });
    }

    private boolean selectTab(MenuItem item) {
        // Save Compare separately. Otherwise NavigationUI saves it on top of the source tab.
        if (currentPage() == R.id.compare_home) nav.popBackStack(R.id.compare, true, true);
        var destination = nav.getCurrentDestination();
        if (destination != null && destination.getParent() != null
                && destination.getParent().getId() == item.getItemId()) {
            nav.popBackStack(destination.getParent().getStartDestinationId(), false);
            return true;
        }
        return NavigationUI.onNavDestinationSelected(item, nav);
    }

    public void openTab(int id) {
        if (id == R.id.compare) {
            if (currentPage() != R.id.compare_home) {
                nav.navigate(R.id.compare, null, new NavOptions.Builder().setRestoreState(true).build());
            }
        } else {
            binding.navigation.setSelectedItemId(id);
        }
    }

    private int currentPage() {
        var destination = nav.getCurrentDestination();
        return destination == null ? 0 : destination.getId();
    }

    /** The host already reserves bottom clearance for all top-level screens. */
    public boolean isCompareDockVisible() { return dockVisible; }

    private void updateDock() {
        int id = currentPage();
        boolean visible = hasSelection && (id == R.id.discover_home || id == R.id.explore_home
                || id == R.id.assistant_home || id == R.id.profile_home);
        if (visible == dockVisible) return;
        dockVisible = visible;
        var dock = binding.compareDock;
        dock.animate().cancel();
        // A disabled but clickable dock still consumes taps as it slides across the tab bar.
        dock.setClickable(visible);
        dock.setEnabled(visible);
        int clearance = getResources().getDimensionPixelSize(R.dimen.gs_dock_clearance);
        binding.host.setPadding(0, 0, 0, visible ? clearance : 0);
        if (!ValueAnimator.areAnimatorsEnabled() || !binding.host.isLaidOut()) {
            Views.show(dock, visible);
            dock.setAlpha(1f);
            dock.setTranslationY(0f);
            return;
        }
        if (dock.getVisibility() != View.VISIBLE) {
            dock.setAlpha(0f);
            dock.setTranslationY(clearance);
            dock.setVisibility(View.VISIBLE);
        }
        dock.animate().alpha(visible ? 1f : 0f).translationY(visible ? 0 : clearance)
                .setInterpolator(new PathInterpolator(0.22f, 1f, 0.36f, 1f))
                .setDuration(visible ? 240 : 160)
                .withEndAction(() -> Views.show(dock, dockVisible)).start();
    }
}
