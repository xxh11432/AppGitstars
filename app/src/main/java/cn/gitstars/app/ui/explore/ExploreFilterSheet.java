package cn.gitstars.app.ui.explore;

import android.content.res.ColorStateList;
import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;
import java.util.LinkedHashMap;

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
            case POOL -> R.string.explore_pool;
            case SKILL_KIND -> R.string.skill_kind;
            case TRACK -> R.string.explore_track;
            case DIFFICULTY -> R.string.explore_difficulty;
            case DEPLOY_MODE -> R.string.explore_deploy;
            case HAS_DOCKER_COMPOSE -> R.string.explore_compose;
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
            sheet.sheetMeta.exploreMetaMessage.setText(value.error());
            Views.show(sheet.sheetMeta.getRoot(), !value.error().isEmpty());
            sheet.catalogFilters.removeAllViews();
            for (Filter key : new Filter[]{Filter.POOL, Filter.TRACK, Filter.DIFFICULTY,
                    Filter.DEPLOY_MODE, Filter.HAS_DOCKER_COMPOSE}) {
                options(sheet.catalogFilters, draft, key, value.meta());
            }
            bind(sheet.exploreCategory, null, Filter.CATEGORY, draft, value.meta());
            bind(sheet.exploreLanguage, sheet.exploreLanguageOptions, Filter.LANGUAGE, draft, value.meta());
            bind(sheet.exploreTopic, null, Filter.TOPIC, draft, value.meta());
            bind(sheet.explorePlatform, sheet.explorePlatformOptions, Filter.PLATFORM, draft, value.meta());
        });
        return sheet.getRoot();
    }

    private void bind(Button button, @Nullable ViewGroup quick, Filter key, Draft draft, Meta meta) {
        String value = draft.value.filters().getOrDefault(key, "");
        String any = getString(R.string.explore_unlimited);
        String label = value.isEmpty() ? any : meta == null ? value : meta.label(key, value);
        button.setText(getString(R.string.explore_choice, getString(title(key)), label));
        button.setEnabled(meta != null && (!meta.options(key).isEmpty() || !value.isEmpty()));
        if (quick != null) {
            quick.removeAllViews();
            if (meta != null && !meta.options(key).isEmpty()) {
                // The picker keeps the full list and counts even for large facet collections.
                var facets = meta.options(key);
                for (int i = 0; i <= Math.min(5, facets.size()); i++) {
                    Meta.Facet option = i == 0 ? null : facets.get(i - 1);
                    String selection = option == null ? "" : option.value(key);
                    boolean active = selection.equals(value);
                    Chip chip = new Chip(requireContext());
                    styleChip(chip, active);
                    chip.setText(option == null ? any : option.name());
                    chip.setCheckable(true);
                    chip.setChecked(active);
                    chip.setOnClickListener(v -> {
                        draft.value = draft.value.change(key, selection);
                        bind(button, quick, key, draft, meta);
                    });
                    quick.addView(chip);
                }
            }
        }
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
                        bind(button, quick, key, draft, meta);
                        dialog.dismiss();
                    })
                    .setNegativeButton(R.string.explore_cancel, null).show();
        });
    }

    private static String[] defaults(Filter key) {
        return switch (key) {
            case POOL -> new String[]{"learnable", "skill", "trending", "frontier"};
            case TRACK -> new String[]{"agent", "backend", "fullstack"};
            case DIFFICULTY -> new String[]{"beginner", "intermediate", "advanced"};
            case DEPLOY_MODE -> new String[]{"docker-compose", "docker", "local-dev", "local-cli", "hybrid"};
            case HAS_DOCKER_COMPOSE -> new String[]{"true"};
            default -> new String[0];
        };
    }

    static String label(Context context, Meta meta, Filter key, String value) {
        if (value.isEmpty()) return context.getString(R.string.explore_unlimited);
        if (key == Filter.HAS_DOCKER_COMPOSE && value.equals("true")) {
            return context.getString(R.string.explore_compose_only);
        }
        if (key == Filter.DEPLOY_MODE || key == Filter.DIFFICULTY || key == Filter.POOL || key == Filter.TRACK) {
            return switch (value) {
                case "learnable" -> "学习项目";
                case "skill" -> "Agent Skill";
                case "trending" -> "热门风向";
                case "frontier" -> "前沿高星";
                case "agent" -> "AI Agent";
                case "backend" -> "后端";
                case "fullstack" -> "全栈";
                case "beginner" -> context.getString(R.string.card_beginner);
                case "intermediate" -> context.getString(R.string.card_intermediate);
                case "advanced" -> context.getString(R.string.card_advanced);
                case "docker-compose" -> "Docker Compose";
                case "docker" -> "Docker";
                case "local-dev" -> "本地开发";
                case "local-cli" -> "本地命令行";
                case "hybrid" -> "混合部署";
                default -> meta == null ? value : meta.label(key, value);
            };
        }
        return meta == null ? value : meta.label(key, value);
    }

    private void options(ViewGroup parent, Draft draft, Filter key, Meta meta) {
        TextView heading = new TextView(requireContext());
        heading.setTextAppearance(R.style.V3Section);
        heading.setText(title(key));
        heading.setPadding(0, getResources().getDimensionPixelSize(R.dimen.gs_space_12), 0, 0);
        parent.addView(heading);
        ChipGroup group = new ChipGroup(requireContext());
        group.setSingleSelection(true);
        group.setSelectionRequired(true);
        parent.addView(group);
        String current = draft.value.filters().getOrDefault(key, "");
        var choices = new LinkedHashMap<Integer, String>();
        var values = new java.util.LinkedHashSet<String>();
        values.add("");
        if (meta != null) for (var item : meta.options(key)) values.add(item.value(key));
        if (values.size() == 1) java.util.Collections.addAll(values, defaults(key));
        values.add(current);
        for (String value : values) {
            Chip chip = new Chip(requireContext());
            chip.setId(View.generateViewId());
            chip.setCheckable(true);
            chip.setText(label(requireContext(), meta, key, value));
            styleChip(chip, value.equals(current));
            choices.put(chip.getId(), value);
            group.addView(chip);
            chip.setChecked(value.equals(current));
        }
        group.setOnCheckedStateChangeListener((chips, ids) -> {
            if (ids.isEmpty()) return;
            draft.value = draft.value.change(key, choices.get(ids.get(0)));
            for (int i = 0; i < chips.getChildCount(); i++) {
                Chip chip = (Chip) chips.getChildAt(i);
                styleChip(chip, chip.isChecked());
            }
        });
    }

    static void styleChip(Chip chip, boolean active) {
        var context = chip.getContext();
        chip.setChipBackgroundColor(ColorStateList.valueOf(context.getColor(
                active ? R.color.gs_ok_bg : R.color.gs_subtle)));
        chip.setChipStrokeColor(ColorStateList.valueOf(context.getColor(
                active ? R.color.gs_ok_border : R.color.gs_hair)));
        chip.setChipStrokeWidth(context.getResources().getDisplayMetrics().density);
        chip.setTextColor(context.getColor(active ? R.color.gs_ok : R.color.gs_ink));
        chip.setEnsureMinTouchTargetSize(true);
    }

    @Override public void onStart() {
        super.onStart();
        BottomSheetDialog dialog = (BottomSheetDialog) requireDialog();
        // Let bg_sheet define the corners instead of drawing a second Material surface behind it.
        if (requireView().getParent() instanceof View container) container.setBackground(null);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
    }

    @Override public void onDestroyView() {
        if (picker != null) picker.dismiss();
        picker = null;
        super.onDestroyView();
    }
}
