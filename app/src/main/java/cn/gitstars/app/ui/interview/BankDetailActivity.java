package cn.gitstars.app.ui.interview;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import cn.gitstars.app.R;
import cn.gitstars.app.data.interview.InterviewBank;
import cn.gitstars.app.data.interview.InterviewRepository;
import cn.gitstars.app.data.interview.InterviewRepository.Filter;
import cn.gitstars.app.data.interview.InterviewRepository.Order;
import cn.gitstars.app.data.interview.LocalInterviewRepository;
import cn.gitstars.app.data.interview.Mastery;
import cn.gitstars.app.databinding.ActivityBankDetailBinding;
import cn.gitstars.app.ui.Views;

import static cn.gitstars.app.ui.Views.show;

public final class BankDetailActivity extends AppCompatActivity {
    private ActivityBankDetailBinding b;
    private InterviewRepository repository;
    private InterviewBank bank;
    private Filter filter = Filter.ALL;
    private Order order = Order.DEFAULT;
    private AlertDialog dialog;

    static void open(Context context, String id) {
        context.startActivity(new Intent(context, BankDetailActivity.class).putExtra("bank", id));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        repository = new LocalInterviewRepository(this);
        bank = repository.bank(getIntent().getStringExtra("bank"));
        if (bank == null) { finish(); return; }
        if (state != null) {
            order = Order.values()[state.getInt("order")];
            filter = Filter.values()[state.getInt("filter")];
        }
        b = ActivityBankDetailBinding.inflate(getLayoutInflater());
        Views.content(this, b.getRoot());
        b.heading.setText(bank.name());
        ViewCompat.setAccessibilityHeading(b.heading, true);
        b.back.setOnClickListener(v -> finish());
        InterviewViews.icon(b.icon, bank.id());
        b.bankName.setText(String.join(" · ", bank.categories()));
        b.distribution.setClipToOutline(true);
        distribution();
        b.order.setOnClickListener(v -> {
            order = Order.values()[(order.ordinal() + 1) % Order.values().length];
            render();
        });
        b.filter.setOnClickListener(v -> {
            dialog = new MaterialAlertDialogBuilder(this)
                    .setSingleChoiceItems(R.array.iq_filter, filter.ordinal(), (d, index) -> {
                        filter = Filter.values()[index];
                        d.dismiss();
                        render();
                    }).show();
        });
        b.reset.setOnClickListener(v -> { filter = Filter.ALL; render(); });
    }

    private void distribution() {
        int[] counts = new int[3];
        for (var q : bank.questions()) counts[q.difficulty().ordinal()]++;
        int[] colors = {R.color.gs_ok, R.color.gs_gold, R.color.gs_err};
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] == 0) continue;
            View segment = new View(this);
            segment.setBackgroundColor(getColor(colors[i]));
            b.distribution.addView(segment, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, counts[i]));
        }
        b.legend.setText(getString(R.string.iq_difficulty_total, counts[0], counts[1], counts[2]));
    }

    @Override protected void onResume() {
        super.onResume();
        if (bank != null) render();
    }

    private void render() {
        int size = bank.questions().size();
        int percent = Math.round(repository.mastered(bank) * 100f / size);
        b.stats.setText(getString(R.string.iq_bank_stats, size, percent));
        b.ring.setScore(percent);
        b.ring.setContentDescription(getString(R.string.iq_mastery_pct, percent));
        b.order.setText(getResources().getStringArray(R.array.iq_order)[order.ordinal()]);
        b.filter.setText(filter == Filter.ALL ? getString(R.string.iq_filter_all)
                : getResources().getStringArray(R.array.iq_filter)[filter.ordinal()]);
        var items = repository.questions(bank, filter, order);
        b.questions.removeAllViews();
        for (var q : items) {
            InterviewViews.row(b.questions, q, repository.progress(q), bank.questions().indexOf(q) + 1, false,
                    () -> QuestionPracticeActivity.open(this, q, false));
        }
        show(b.empty, items.isEmpty());
        show(b.reset, items.isEmpty());
        b.start.setEnabled(!items.isEmpty());
        b.resumeTest.setEnabled(!items.isEmpty());
        b.start.setAlpha(items.isEmpty() ? .5f : 1f);
        if (items.isEmpty()) return;
        var first = items.stream().filter(q -> repository.progress(q).mastery() != Mastery.MASTERED)
                .findFirst().orElse(items.get(0));
        var last = repository.resume(bank);
        b.start.setOnClickListener(v -> QuestionPracticeActivity.open(this, first, false));
        b.resumeTest.setOnClickListener(v -> QuestionPracticeActivity.open(this,
                items.contains(last) ? last : first, true));
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("filter", filter.ordinal());
        out.putInt("order", order.ordinal());
    }

    @Override protected void onDestroy() {
        if (dialog != null) dialog.dismiss();
        super.onDestroy();
    }
}
