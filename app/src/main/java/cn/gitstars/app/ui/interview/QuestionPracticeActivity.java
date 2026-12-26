package cn.gitstars.app.ui.interview;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;

import cn.gitstars.app.R;
import cn.gitstars.app.data.detail.SafeLinks;
import cn.gitstars.app.data.interview.InterviewBank;
import cn.gitstars.app.data.interview.InterviewQuestion;
import cn.gitstars.app.data.interview.InterviewRepository;
import cn.gitstars.app.data.interview.LocalInterviewRepository;
import cn.gitstars.app.data.interview.Mastery;
import cn.gitstars.app.data.interview.QuestionProgress;
import cn.gitstars.app.databinding.ActivityQuestionPracticeBinding;
import cn.gitstars.app.databinding.SheetQuestionIndexBinding;
import cn.gitstars.app.ui.Views;
import cn.gitstars.app.ui.detail.RepoDetailActivity;
import cn.gitstars.app.ui.widget.ObservatoryGridDrawable;

import static cn.gitstars.app.ui.Views.show;

public final class QuestionPracticeActivity extends AppCompatActivity {
    private ActivityQuestionPracticeBinding b;
    private InterviewRepository repository;
    private InterviewBank bank;
    private InterviewQuestion question;
    private QuestionProgress status;
    private BottomSheetDialog sheet;
    private boolean test;
    private boolean revealed;
    private int index;

    static void open(Context context, InterviewQuestion item, boolean test) {
        context.startActivity(new Intent(context, QuestionPracticeActivity.class)
                .putExtra("bank", item.bankId()).putExtra("question", item.id()).putExtra("test", test));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        repository = new LocalInterviewRepository(this);
        bank = repository.bank(getIntent().getStringExtra("bank"));
        String id = state == null ? getIntent().getStringExtra("question") : state.getString("question");
        if (bank == null) { finish(); return; }
        while (index < bank.questions().size() && !bank.questions().get(index).id().equals(id)) index++;
        if (index == bank.questions().size()) { finish(); return; }
        test = state == null ? getIntent().getBooleanExtra("test", false) : state.getBoolean("test");
        b = ActivityQuestionPracticeBinding.inflate(getLayoutInflater());
        Views.content(this, b.getRoot());
        ViewCompat.setAccessibilityHeading(b.title, true);
        b.back.setOnClickListener(v -> finish());
        b.spoiler.setForeground(new ObservatoryGridDrawable(this));
        b.spoiler.setClipToOutline(true);
        b.solutionTab.setOnClickListener(v -> { test = false; panels(); });
        b.testTab.setOnClickListener(v -> { test = true; panels(); });
        b.reveal.setOnClickListener(v -> { revealed = true; panels(); });
        b.hideAnswer.setOnClickListener(v -> { revealed = false; panels(); });
        b.saveQuestion.setOnClickListener(v -> save(status.toggleSaved()));
        b.markQuestion.setOnClickListener(v -> save(status.toggleMarked()));
        b.forgot.setOnClickListener(v -> rate(Mastery.FORGOT));
        b.unsure.setOnClickListener(v -> rate(Mastery.UNSURE));
        b.mastered.setOnClickListener(v -> rate(Mastery.MASTERED));
        if (getResources().getConfiguration().fontScale > 1.2f) {
            b.ratings.setOrientation(LinearLayout.VERTICAL);
            for (int i = 0; i < b.ratings.getChildCount(); i++) {
                b.ratings.getChildAt(i).setLayoutParams(new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            }
        }
        b.previous.setOnClickListener(v -> jump(index - 1));
        b.next.setOnClickListener(v -> jump(index + 1));
        b.directory.setOnClickListener(v -> directory());
        jump(index);
        if (state != null && state.getBoolean("revealed")) { revealed = true; panels(); }
    }

    private void jump(int next) {
        int size = bank.questions().size();
        if (next < 0 || next >= size) return;
        index = next;
        question = bank.questions().get(next);
        repository.visit(question);
        status = repository.progress(question);
        revealed = false;
        b.heading.setText(getString(R.string.iq_position, index + 1, size));
        b.title.setText(question.title());
        b.topic.setText(bank.name());
        InterviewViews.difficulty(b.level, question, true);
        show(b.featured, question.isFeatured());
        b.directory.setText(getString(R.string.iq_directory, bank.name(), index + 1, size));
        b.progress.setMax(size);
        b.progress.setProgressCompat(index + 1, false);
        b.previous.setEnabled(index > 0);
        b.next.setEnabled(index + 1 < size);
        b.next.setAlpha(b.next.isEnabled() ? 1f : .45f);
        b.answer.setText(question.answer());
        b.points.setText(String.join("\n\n", question.points()));
        b.followUp.setText(question.followUp());
        show(b.codePanel, !question.code().isEmpty());
        b.code.setText(question.code());
        b.codePanel.scrollTo(0, 0);
        show(b.source, SafeLinks.validName(question.fullName()));
        b.source.setText(getString(R.string.iq_source, question.fullName()));
        b.source.setOnClickListener(v -> RepoDetailActivity.open(this, question.fullName()));
        b.checks.removeAllViews();
        for (int i = 0; i < question.checks().size(); i++) {
            int position = i;
            var box = new CheckBox(this);
            box.setText(question.checks().get(i));
            box.setTextColor(getColor(R.color.gs_ink));
            box.setMinHeight(getResources().getDimensionPixelSize(R.dimen.gs_touch_min));
            box.setChecked(status.checked(i));
            box.setOnClickListener(v -> save(status.toggleCheck(position)));
            b.checks.addView(box);
        }
        renderProgress();
        panels();
        b.scroll.scrollTo(0, 0);
    }

    private void panels() {
        b.testTab.setSelected(test);
        b.solutionTab.setSelected(!test);
        show(b.spoiler, !test && !revealed);
        show(b.solution, !test && revealed);
        show(b.selfTest, test);
    }

    private void rate(Mastery value) {
        save(status.rate(status.mastery() == value ? Mastery.UNRATED : value));
    }

    private void save(QuestionProgress next) {
        status = next;
        repository.save(question, next);
        renderProgress();
    }

    private void renderProgress() {
        b.saveQuestion.setText(status.saved() ? R.string.iq_saved : R.string.iq_save);
        b.markQuestion.setText(status.marked() ? R.string.iq_marked : R.string.iq_mark);
        InterviewViews.tint(b.saveQuestion, status.saved() ? R.color.gs_gold_bg : R.color.gs_surface,
                status.saved() ? R.color.gs_gold_text : R.color.gs_ink);
        InterviewViews.tint(b.markQuestion, status.marked() ? R.color.gs_navy_bg : R.color.gs_surface,
                status.marked() ? R.color.gs_navy_fg : R.color.gs_ink);
        b.checkTitle.setText(getString(R.string.iq_checklist, Integer.bitCount(status.checks()), question.checks().size()));
        for (int i = 0; i < b.checks.getChildCount(); i++) {
            View box = b.checks.getChildAt(i);
            box.setBackgroundResource(status.checked(i) ? R.drawable.bg_pill_ok : R.drawable.bg_card_subtle);
        }
        rating(b.forgot, Mastery.FORGOT, R.color.gs_err_bg, R.color.gs_err);
        rating(b.unsure, Mastery.UNSURE, R.color.gs_gold_bg, R.color.gs_gold_text);
        rating(b.mastered, Mastery.MASTERED, R.color.gs_ok_bg, R.color.gs_ok);
    }

    private void rating(MaterialButton button, Mastery value, int background, int ink) {
        boolean active = status.mastery() == value;
        button.setText(getResources().getStringArray(R.array.iq_ratings)[value.ordinal()]);
        button.setSelected(active);
        InterviewViews.tint(button, active ? ink : background, active ? background : ink);
        button.setStrokeColor(ColorStateList.valueOf(getColor(ink)));
        button.setStrokeWidth(active ? getResources().getDimensionPixelSize(R.dimen.compare_stroke) : 0);
    }

    private void directory() {
        sheet = new BottomSheetDialog(this);
        var content = SheetQuestionIndexBinding.inflate(getLayoutInflater());
        content.name.setText(bank.name());
        for (int i = 0; i < bank.questions().size(); i++) {
            int position = i;
            var item = bank.questions().get(i);
            InterviewViews.row(content.rows, item, repository.progress(item), i + 1, i == index, () -> {
                sheet.dismiss();
                jump(position);
            });
        }
        content.close.setOnClickListener(v -> sheet.dismiss());
        sheet.setContentView(content.getRoot());
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        sheet.show();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (question != null) out.putString("question", question.id());
        out.putBoolean("test", test);
        out.putBoolean("revealed", revealed);
    }

    @Override protected void onDestroy() {
        if (sheet != null) sheet.dismiss();
        super.onDestroy();
    }
}
