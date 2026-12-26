package cn.gitstars.app.ui.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.util.AttributeSet;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import cn.gitstars.app.R;

/** A static stage indicator, updated only on actual stream transitions. */
public final class SelectionSteps extends LinearLayout {
    private static final int[] LABELS = {R.string.step_understand, R.string.step_retrieve, R.string.step_answer};
    private int rendered = -1;

    public SelectionSteps(Context context, AttributeSet attrs) {
        super(context, attrs);
        setBaselineAligned(false);
        int pad = getResources().getDimensionPixelSize(R.dimen.gs_space_4);
        for (int i = 0; i < LABELS.length; i++) {
            if (i > 0) {
                TextView arrow = new TextView(context);
                arrow.setTextAppearance(R.style.V3Mono);
                arrow.setText(" → ");
                arrow.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                addView(arrow);
            }
            TextView label = new TextView(context);
            label.setTextAppearance(R.style.V2MetricLabel);
            label.setGravity(Gravity.CENTER);
            label.setPadding(pad, pad * 2, pad, pad * 2);
            addView(label, new LayoutParams(0, LayoutParams.MATCH_PARENT, 1));
        }
        showStep(0);
    }

    /** 0 idle, 1–3 active stage, 4 finished. No assumption that a tool was called. */
    public void showStep(int step) {
        if (step == rendered) return;
        rendered = step;
        for (int i = 0; i < LABELS.length; i++) {
            TextView label = (TextView) getChildAt(i * 2);
            boolean done = step == 4 && i == 2;
            boolean active = step == i + 1;
            label.setSelected(active || done);
            label.setBackgroundResource(done ? R.drawable.bg_pill_ok
                    : active ? R.drawable.bg_pill_gold : R.drawable.bg_pill_neutral);
            label.setTextColor(getContext().getColor(done ? R.color.gs_ok
                    : active ? R.color.gs_gold_text : R.color.gs_sub));
            label.setText(getContext().getString(R.string.step_label, done ? "✓" : Integer.toString(i + 1),
                    getContext().getString(LABELS[i])));
        }
    }

    public static void suggestions(ChipGroup group, EditText input, int labels) {
        Context context = group.getContext();
        for (String text : group.getResources().getStringArray(labels)) {
            Chip chip = new Chip(context);
            chip.setEnsureMinTouchTargetSize(true);
            chip.setChipBackgroundColor(ColorStateList.valueOf(context.getColor(R.color.gs_sage_bg)));
            chip.setTextColor(context.getColor(R.color.gs_sage_fg));
            chip.setText(text);
            chip.setOnClickListener(v -> {
                if (!input.isEnabled()) return;
                input.append((input.length() == 0 ? "" : " ") + text);
                input.requestFocus();
            });
            group.addView(chip);
        }
    }
}
