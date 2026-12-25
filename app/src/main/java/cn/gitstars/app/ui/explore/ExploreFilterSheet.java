package cn.gitstars.app.ui.explore;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;

import cn.gitstars.app.R;
import cn.gitstars.app.data.explore.ExploreQuery;
import cn.gitstars.app.data.explore.ExploreQuery.Filter;
import cn.gitstars.app.data.explore.Meta;
import cn.gitstars.app.databinding.SheetExploreFilterBinding;
import cn.gitstars.app.ui.Views;

public final class ExploreFilterSheet extends BottomSheetDialogFragment {
    public static final class Draft extends ViewModel {
        ExploreQuery value;
    }

    private AlertDialog picker;

    static int title(Filter key) {
        return switch (key) {
            case CATEGORY -> R.string.explore_category;
            case LANGUAGE -> R.string.explore_language;
            case TOPIC -> R.string.explore_topic;
            case PLATFORM -> R.string.explore_platform;
            case LICENSE -> R.string.explore_license;
        };
    }

    @NonNull @Override public View onCreateView(@NonNull LayoutInflater inflater,
                                               @Nullable ViewGroup parent, @Nullable Bundle state) {
        SheetExploreFilterBinding sheet = SheetExploreFilterBinding.inflate(inflater, parent, false);
        ExploreViewModel model = ExploreViewModel.from(requireParentFragment());
        var repository = model.repository;
        Draft draft = new ViewModelProvider(this).get(Draft.class);
        if (draft.value == null) draft.value = repository.query();

        Views.text(sheet.exploreLicense, draft.value.filters().getOrDefault(Filter.LICENSE, ""));
        Views.watch(sheet.exploreLicense, input -> draft.value = draft.value.change(Filter.LICENSE, input));
        sheet.exploreCancel.setOnClickListener(v -> dismiss());
        sheet.exploreApply.setOnClickListener(v -> {
            repository.apply(repository.query().withFilters(draft.value.filters()));
            dismiss();
        });

        sheet.sheetMeta.exploreMetaRetry.setOnClickListener(v -> repository.loadMeta(true));
        repository.loadMeta(false);
        model.filters.observe(getViewLifecycleOwner(), value -> {
            Views.show(sheet.sheetLoading, value.loading());
            Views.show(sheet.sheetMeta.getRoot(), !value.error().isEmpty());
            bind(sheet.exploreCategory, Filter.CATEGORY, draft, value.meta());
            bind(sheet.exploreLanguage, Filter.LANGUAGE, draft, value.meta());
            bind(sheet.exploreTopic, Filter.TOPIC, draft, value.meta());
            bind(sheet.explorePlatform, Filter.PLATFORM, draft, value.meta());
        });
        return sheet.getRoot();
    }

    private void bind(Button button, Filter key, Draft draft, Meta meta) {
        String value = draft.value.filters().getOrDefault(key, "");
        String any = getString(R.string.explore_unlimited);
        String label = value.isEmpty() ? any : meta == null ? value : meta.label(key, value);
        button.setText(getString(R.string.explore_choice, getString(title(key)), label));
        button.setEnabled(meta != null && (!meta.options(key).isEmpty() || !value.isEmpty()));
        if (meta == null) return;
        button.setOnClickListener(v -> {
            List<Meta.Facet> options = meta.options(key);
            String[] labels = new String[options.size() + 1];
            labels[0] = any;
            int checked = value.isEmpty() ? 0 : -1;
            for (int i = 0; i < options.size(); i++) {
                Meta.Facet option = options.get(i);
                labels[i + 1] = getString(R.string.explore_count, option.name(), option.count());
                if (option.value(key).equals(value)) checked = i + 1;
            }
            picker = new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(title(key))
                    .setSingleChoiceItems(labels, checked, (dialog, index) -> {
                        String selected = index == 0 ? "" : options.get(index - 1).value(key);
                        draft.value = draft.value.change(key, selected);
                        bind(button, key, draft, meta);
                        dialog.dismiss();
                    })
                    .setNegativeButton(R.string.explore_cancel, null).show();
        });
    }

    @Override public void onStart() {
        super.onStart();
        ((BottomSheetDialog) requireDialog()).getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
    }

    @Override public void onDestroyView() {
        if (picker != null) picker.dismiss();
        picker = null;
        super.onDestroyView();
    }
}
