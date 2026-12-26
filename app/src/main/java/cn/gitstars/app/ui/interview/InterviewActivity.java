package cn.gitstars.app.ui.interview;

import android.os.Bundle;
import android.util.TypedValue;
import android.widget.LinearLayout;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.widget.TextViewCompat;

import com.google.android.material.button.MaterialButton;

import cn.gitstars.app.R;
import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.data.interview.InterviewBank;
import cn.gitstars.app.data.interview.InterviewRepository;
import cn.gitstars.app.data.interview.InterviewRepository.Tab;
import cn.gitstars.app.data.interview.LocalInterviewRepository;
import cn.gitstars.app.databinding.ActivityInterviewBinding;
import cn.gitstars.app.databinding.ItemInterviewBankBinding;
import cn.gitstars.app.ui.Views;

import static cn.gitstars.app.ui.Views.show;

public final class InterviewActivity extends AppCompatActivity {
    private ActivityInterviewBinding b;
    private InterviewRepository repository;
    private Tab tab = Tab.GRID;
    private int category;
    private boolean expanded;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        repository = new LocalInterviewRepository(this);
        b = ActivityInterviewBinding.inflate(getLayoutInflater());
        Views.content(this, b.getRoot());
        b.heading.setText(R.string.eco_interview);
        ViewCompat.setAccessibilityHeading(b.heading, true);
        ViewCompat.setAccessibilityHeading(b.listTitle, true);
        b.back.setOnClickListener(v -> finish());
        if (state != null) {
            tab = Tab.values()[state.getInt("tab")];
            category = state.getInt("category");
            expanded = state.getBoolean("expanded");
        }
        b.gridTab.setOnClickListener(v -> switchTab(Tab.GRID));
        b.basicsTab.setOnClickListener(v -> switchTab(Tab.FUNDAMENTALS));
        b.casesTab.setOnClickListener(v -> switchTab(Tab.SCENARIOS));
        b.clearSearch.setOnClickListener(v -> b.search.setText(""));
        Views.watch(b.search, value -> refresh());
        var sync = GitStarsApp.from(this).sync();
        sync.changes().observe(this, ignored -> {
            repository = new LocalInterviewRepository(this);
            render();
        });
        sync.refreshCatalog();
        b.dismiss.setOnClickListener(v -> {
            repository.dismissReminder();
            show(b.reminder, false);
        });
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", tab.ordinal());
        out.putInt("category", category);
        out.putBoolean("expanded", expanded);
    }

    @Override protected void onResume() {
        super.onResume();
        render();
    }

    private void switchTab(Tab next) {
        tab = next;
        refresh();
    }

    private void refresh() {
        b.scroll.scrollTo(0, 0);
        render();
    }

    private void render() {
        boolean grid = tab == Tab.GRID;
        b.gridTab.setSelected(grid);
        b.basicsTab.setSelected(tab == Tab.FUNDAMENTALS);
        b.casesTab.setSelected(tab == Tab.SCENARIOS);
        String search = b.search.getText().toString().trim();
        show(b.clearSearch, b.search.length() > 0);
        show(b.categories, grid);
        String[] choices = getResources().getStringArray(R.array.iq_categories);
        if (grid) pills(choices);
        String selected = grid ? choices[category] : "";
        b.count.setText(getString(R.string.iq_counts, repository.mastered(), repository.total()));
        show(b.reminder, grid && search.isEmpty() && repository.reminderVisible());
        var last = repository.last();
        if (last != null) {
            b.resume.setText(getString(R.string.iq_resume, repository.bank(last.bankId()).name(), last.title()));
            b.resume.setOnClickListener(v -> QuestionPracticeActivity.open(this, last, false));
        }
        b.banks.removeAllViews();
        if (grid) {
            LinearLayout line = null;
            int i = 0;
            for (var bank : repository.banks(selected, search)) {
                if (i++ % 4 == 0) line = line(b.banks);
                tile(line, bank);
            }
        }
        boolean quick = grid && search.isEmpty();
        b.listTitle.setText(quick ? R.string.iq_hot : grid ? R.string.iq_results
                : tab == Tab.FUNDAMENTALS ? R.string.iq_basics : R.string.iq_cases);
        b.questions.removeAllViews();
        var questions = repository.search(quick ? Tab.SCENARIOS : tab, selected, search);
        int number = 0;
        for (var q : questions) {
            if (quick && !q.isFeatured()) continue;
            InterviewViews.row(b.questions, q, repository.progress(q), ++number, false,
                    () -> QuestionPracticeActivity.open(this, q, false));
            if (quick && number == 5) break;
        }
        show(b.listTitle, number > 0);
        show(b.scenarioHint, number > 0 && (quick || tab == Tab.SCENARIOS));
        show(b.questions, number > 0);
        show(b.empty, number == 0 && b.banks.getChildCount() == 0);
    }

    private LinearLayout line(LinearLayout parent) {
        LinearLayout row = new LinearLayout(this);
        row.setWeightSum(4);
        row.setBaselineAligned(false);
        parent.addView(row, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        return row;
    }

    private void tile(LinearLayout parent, InterviewBank bank) {
        var tile = ItemInterviewBankBinding.inflate(getLayoutInflater(), parent, true);
        int mastered = repository.mastered(bank), count = bank.questions().size();
        InterviewViews.icon(tile.icon, bank.id());
        String name = bank.name();
        boolean large = getResources().getConfiguration().fontScale > 1.2f;
        if (large) {
            // Keep words together in narrow four-column cells.
            int space = name.indexOf(' ');
            if (space > 0) name = name.substring(0, space) + "\n" + name.substring(space + 1);
            tile.name.setTextSize(11);
            tile.name.setLineSpacing(0, 1);
        }
        tile.name.setText(name);
        tile.stats.setText(getString(R.string.iq_tile_count, mastered, count));
        tile.getRoot().setContentDescription(getString(R.string.iq_tile_desc, bank.name(), mastered, count));
        tile.getRoot().setOnClickListener(v -> BankDetailActivity.open(this, bank.id()));
    }

    private void pills(String[] choices) {
        b.categories.removeAllViews();
        int inset = getResources().getDimensionPixelSize(R.dimen.gs_space_4);
        int gap = inset / (getResources().getConfiguration().fontScale > 1.2f ? 4 : 2);
        LinearLayout row = null;
        for (int i = 0; i < (expanded ? choices.length + 1 : 8); i++) {
            if (i % 4 == 0) row = line(b.categories);
            boolean more = i == 7;
            int index = i < 7 ? i : i - 1;
            boolean on = !more && index == category;
            MaterialButton button = new MaterialButton(this);
            button.setAllCaps(false);
            button.setMaxLines(1);
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(button, 10, 12, 1, TypedValue.COMPLEX_UNIT_SP);
            button.setLetterSpacing(0);
            button.setPadding(inset, 0, inset, 0);
            button.setMinHeight(getResources().getDimensionPixelSize(R.dimen.gs_touch_min));
            button.setMinimumHeight(getResources().getDimensionPixelSize(R.dimen.gs_touch_min));
            button.setElevation(0);
            button.setStateListAnimator(null);
            button.setText(more ? getString(expanded ? R.string.iq_less : R.string.iq_more) : choices[index]);
            button.setSelected(on);
            InterviewViews.tint(button, on ? R.color.gs_gold_bright : R.color.gs_subtle,
                    on ? R.color.gs_on_gold_bright : R.color.gs_ink);
            button.setOnClickListener(v -> {
                if (more) {
                    expanded = !expanded;
                    if (!expanded && category >= 7) category = 0;
                } else category = index;
                refresh();
            });
            var params = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
            params.setMargins(gap, 0, gap, 0);
            row.addView(button, params);
        }
    }
}
