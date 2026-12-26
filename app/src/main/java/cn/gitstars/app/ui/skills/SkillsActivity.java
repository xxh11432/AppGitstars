package cn.gitstars.app.ui.skills;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.chip.Chip;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import cn.gitstars.app.R;
import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.ui.widget.RepoAvatarLoader;
import cn.gitstars.app.data.detail.RepoDetail;
import cn.gitstars.app.data.detail.SafeLinks;
import cn.gitstars.app.data.repo.Repo;
import cn.gitstars.app.data.skills.SkillBookmarks;
import cn.gitstars.app.data.skills.SkillInfo;
import cn.gitstars.app.databinding.ActivitySkillsBinding;
import cn.gitstars.app.databinding.ItemSkillBinding;
import cn.gitstars.app.databinding.ItemSkillStatusBinding;
import cn.gitstars.app.databinding.SheetSkillBinding;
import cn.gitstars.app.ui.Views;
import cn.gitstars.app.ui.detail.RepoDetailActivity;
import cn.gitstars.app.ui.discover.RepoPresentation;
import cn.gitstars.app.ui.widget.ObservatoryGridDrawable;

import static cn.gitstars.app.network.Json.or;
import static cn.gitstars.app.ui.Views.show;

public final class SkillsActivity extends AppCompatActivity {
    private ActivitySkillsBinding b;
    private SkillsViewModel vm;
    private SkillBookmarks bookmarks;
    private final Cards cards = new Cards();
    private BottomSheetDialog sheet;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        b = ActivitySkillsBinding.inflate(getLayoutInflater());
        Views.content(this, b.getRoot());
        b.back.setOnClickListener(v -> finish());
        b.heading.setText(R.string.eco_skills);
        ViewCompat.setAccessibilityHeading(b.heading, true);
        bookmarks = new SkillBookmarks(this);
        vm = new ViewModelProvider(this).get(SkillsViewModel.class);
        b.results.setLayoutManager(new LinearLayoutManager(this));
        b.results.setItemAnimator(null);
        b.results.setAdapter(cards);
        b.search.setText(vm.search);
        show(b.clearSearch, !vm.search.isEmpty());
        b.clearSearch.setOnClickListener(v -> b.search.setText(""));
        b.savedOnly.setChecked(vm.savedOnly);
        b.savedOnly.setOnCheckedChangeListener((button, checked) -> {
            vm.savedOnly = checked;
            refresh();
        });
        Views.watch(b.search, value -> {
            vm.search = value;
            show(b.clearSearch, !value.isEmpty());
            if (vm.savedOnly) render();
            else vm.repository.edit(value);
            b.results.scrollToPosition(0);
        });
        option(b.kinds, "", getString(R.string.skill_all));
        for (String key : new String[]{"skill_pack", "single_skill", "mcp_server", "coding_harness"}) {
            option(b.kinds, key, RepoPresentation.skillKind(this, key));
        }
        option(b.hosts, "", getString(R.string.skill_all_host));
        for (var host : SkillInfo.Host.values()) option(b.hosts, host.label, host.label);
        vm.results.observe(this, value -> render());
        GitStarsApp.from(this).sync().changes().observe(this, ignored -> render());
    }

    private void option(LinearLayout parent, String value, String label) {
        Chip chip = new Chip(this);
        chip.setText(label);
        chip.setTag(value);
        chip.setCheckable(true);
        chip.setEnsureMinTouchTargetSize(true);
        int target = getResources().getDimensionPixelSize(R.dimen.gs_touch_min);
        chip.setMinWidth(target);
        chip.setMinHeight(target);
        chip.setTextSize(13);
        chip.setOnClickListener(v -> {
            if (parent == b.kinds) vm.kind = value;
            else vm.host = value;
            refresh();
        });
        var params = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, target);
        params.setMarginEnd(getResources().getDimensionPixelSize(R.dimen.gs_space_4));
        parent.addView(chip, params);
    }

    private void select(LinearLayout row, String selected) {
        for (int i = 0; i < row.getChildCount(); i++) {
            Chip chip = (Chip) row.getChildAt(i);
            boolean active = selected.equals(chip.getTag());
            chip.setChecked(active);
            chip.setChipBackgroundColor(ColorStateList.valueOf(getColor(active ? R.color.gs_ink : R.color.gs_subtle)));
            chip.setTextColor(getColor(active ? R.color.gs_on_ink : R.color.gs_sub));
            chip.setCheckedIconVisible(false);
        }
    }

    private void refresh() {
        vm.query();
        render();
        b.results.scrollToPosition(0);
    }

    private void render() {
        var results = vm.results.getValue();
        if (results == null) return;
        select(b.kinds, vm.kind);
        select(b.hosts, vm.host);
        List<Repo> matches = new ArrayList<>();
        String keyword = vm.search.trim().toLowerCase(Locale.ROOT);
        for (Repo repo : vm.savedOnly ? bookmarks.all() : results.items()) {
            if (!SafeLinks.validName(repo.fullName())) continue;
            if (!vm.kind.isEmpty() && !vm.kind.equals(repo.skillKind())) continue;
            if (vm.savedOnly && !SkillInfo.searchable(repo).contains(keyword)) continue;
            if (!vm.host.isEmpty() && !SkillInfo.hosts(repo).contains(vm.host)) continue;
            matches.add(repo);
        }
        b.scope.setText(vm.savedOnly ? getString(R.string.skill_local, matches.size())
                : getString(R.string.skill_scope, results.items().size()));
        cards.submit(matches);
    }

    private void reset() {
        vm.kind = vm.host = vm.search = "";
        b.search.setText("");
        b.savedOnly.setChecked(false);
        refresh();
    }

    private String stats(Repo repo) {
        String kind = or(RepoPresentation.skillKind(this, repo.skillKind()), getString(R.string.skill_unknown_kind));
        return getString(R.string.skill_info, kind, RepoPresentation.stars(repo.stars()));
    }

    private void copy(String command) {
        if (command.isEmpty()) return;
        try {
            getSystemService(ClipboardManager.class).setPrimaryClip(
                    ClipData.newPlainText(getString(R.string.detail_clone), command));
            Toast.makeText(this, R.string.detail_copied, Toast.LENGTH_SHORT).show();
        } catch (SecurityException denied) {
            Toast.makeText(this, R.string.detail_copy_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void details(Repo repo) {
        sheet = new BottomSheetDialog(this);
        var content = SheetSkillBinding.inflate(getLayoutInflater());
        sheet.setContentView(content.getRoot());
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        RepoAvatarLoader.bind(content.avatar, repo.fullName(), false);
        content.name.setText(repo.fullName());
        content.stats.setText(stats(repo));
        content.intro.setText(or(repo.displayDescription(), getString(R.string.repo_no_summary)));
        show(content.dossier, !repo.repoSummary().isEmpty() && !repo.repoSummary().equals(repo.displayDescription()));
        content.dossier.setText(repo.repoSummary());
        content.hostText.setText(getString(R.string.skill_hosts, or(String.join("、", SkillInfo.hosts(repo)),
                getString(R.string.skill_unspecified))));
        content.topics.setText(getString(R.string.detail_topics, or(String.join(" · ", repo.topics()),
                getString(R.string.skill_tag_empty))));
        var signals = repo.localSignals();
        Boolean[] flags = signals == null ? new Boolean[6] : new Boolean[]{signals.hasDockerCompose(),
                signals.hasDockerfile(), signals.hasEnvExample(), signals.hasManifest(), signals.hasTests(),
                signals.hasReadmeSetup()};
        String[] labels = getResources().getStringArray(R.array.detail_signal_names);
        for (int i = 0; i < labels.length; i++) {
            int id = flags[i] == null ? R.string.detail_unreported
                    : flags[i] ? R.string.detail_detected : R.string.detail_absent;
            labels[i] = getString(R.string.detail_signal, getString(id), labels[i]);
        }
        content.signals.setText(String.join("\n", labels));
        String command = new RepoDetail(repo).cloneCommand();
        content.command.setText(command);
        content.copy.setOnClickListener(v -> copy(command));
        content.openRepo.setOnClickListener(v -> RepoDetailActivity.open(this, repo.fullName()));
        Runnable update = () -> {
            boolean saved = bookmarks.contains(repo.fullName());
            content.saveSkill.setText(saved ? R.string.skill_saved : R.string.skill_save);
            content.saveSkill.setBackgroundTintList(ColorStateList.valueOf(getColor(saved ? R.color.gs_gold_bg : R.color.gs_surface)));
            content.saveSkill.setTextColor(getColor(saved ? R.color.gs_gold_text : R.color.gs_ink));
        };
        update.run();
        content.saveSkill.setOnClickListener(v -> {
            bookmarks.toggle(repo);
            update.run();
            render();
        });
        sheet.show();
    }

    private void bind(ItemSkillBinding row, Repo repo, boolean hero) {
        var card = row.getRoot();
        card.setBackgroundResource(hero ? R.drawable.compare_verdict : R.drawable.bg_card);
        card.setClipToOutline(true);
        card.setForeground(hero ? new ObservatoryGridDrawable(this, true) : null);
        show(row.featured, hero);
        String name = repo.fullName();
        RepoAvatarLoader.bind(row.avatar, name, false);
        row.name.setText(name);
        row.name.setTextSize(hero ? 18 : 15);
        row.name.setTextColor(getColor(hero ? R.color.gs_hero_ink : R.color.gs_ink));
        row.summary.setText(or(repo.summary(), getString(R.string.repo_no_summary)));
        row.summary.setTextColor(getColor(hero ? R.color.gs_hero_sub : R.color.gs_sub));
        row.stats.setText(stats(repo));
        row.stats.setTextColor(getColor(hero ? R.color.gs_hero_gold : R.color.gs_gold_text));
        row.openSkill.setContentDescription(getString(R.string.skill_name, name) + "，" + row.summary.getText()
                + "，" + row.stats.getText() + "，" + row.risk.getText());
        row.openSkill.setOnClickListener(v -> details(repo));
        row.copy.setOnClickListener(v -> copy(new RepoDetail(repo).cloneCommand()));
        row.copy.setTextColor(getColor(hero ? R.color.gs_hero_gold : R.color.gs_ink));
        boolean saved = bookmarks.contains(name);
        row.save.setImageResource(saved ? R.drawable.ic_bookmark_filled : R.drawable.ic_bookmark);
        row.save.setContentDescription(getString(R.string.skill_save_name, name,
                getString(saved ? R.string.skill_saved : R.string.skill_save)));
        row.save.setOnClickListener(v -> {
            bookmarks.toggle(repo);
            render();
        });
    }

    private void footer(ItemSkillStatusBinding row) {
        var state = vm.results.getValue();
        if (state == null) return;
        boolean loading = !vm.savedOnly && state.loading();
        boolean failed = !vm.savedOnly && !state.error().isEmpty();
        boolean more = !vm.savedOnly && state.more();
        boolean empty = cards.items.isEmpty();
        show(row.message, loading || failed || empty);
        row.message.setText(failed ? state.error() : getString(loading ? R.string.skill_loading : R.string.skill_empty));
        show(row.more, !loading && (failed || more || empty));
        row.more.setText(failed ? R.string.skill_retry : more ? R.string.skill_more : R.string.skill_reset);
        row.more.setOnClickListener(v -> {
            if (failed) vm.repository.retry();
            else if (more) vm.repository.next();
            else reset();
        });
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        final ViewBinding binding;
        Holder(ViewBinding binding) { super(binding.getRoot()); this.binding = binding; }
    }

    private final class Cards extends RecyclerView.Adapter<Holder> {
        List<Repo> items = new ArrayList<>();

        @android.annotation.SuppressLint("NotifyDataSetChanged")
        void submit(List<Repo> data) {
            // Host and bookmark changes can also change the hero and footer at the same position.
            items = data;
            notifyDataSetChanged();
        }

        @Override public int getItemCount() { return items.size() + 1; }
        @Override public int getItemViewType(int position) { return position == items.size() ? 1 : 0; }

        @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            return new Holder(type == 0 ? ItemSkillBinding.inflate(getLayoutInflater(), parent, false)
                    : ItemSkillStatusBinding.inflate(getLayoutInflater(), parent, false));
        }

        @Override public void onBindViewHolder(@NonNull Holder holder, int position) {
            if (holder.binding instanceof ItemSkillBinding row) bind(row, items.get(position), position == 0 && !vm.savedOnly);
            else footer((ItemSkillStatusBinding) holder.binding);
        }
    }

    @Override protected void onDestroy() {
        if (sheet != null) sheet.dismiss();
        super.onDestroy();
    }
}
