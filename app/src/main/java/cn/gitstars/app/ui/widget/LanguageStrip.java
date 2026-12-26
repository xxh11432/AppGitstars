package cn.gitstars.app.ui.widget;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Map;
import java.util.function.Consumer;

import cn.gitstars.app.R;

/** A proportional bar for observed language counts. The last segment groups the long tail. */
public final class LanguageStrip extends LinearLayout {
    private static final int[] COLORS = {R.color.gs_sage_fg, R.color.gs_gold, R.color.gs_navy_fg,
            R.color.gs_clay_fg, R.color.gs_teal_fg, R.color.gs_muted};

    public LanguageStrip(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
    }

    public void submit(Map<String, Long> counts, @Nullable Consumer<String> open) {
        removeAllViews();
        var entries = new ArrayList<>(counts.entrySet());
        entries.removeIf(entry -> entry.getKey().isEmpty() || entry.getValue() <= 0);
        entries.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        if (entries.isEmpty()) return;
        Context context = getContext();
        LinearLayout bar = new LinearLayout(context);
        GradientDrawable track = new GradientDrawable();
        track.setColor(context.getColor(R.color.gs_subtle));
        track.setCornerRadius(dp(4));
        bar.setBackground(track);
        bar.setClipToOutline(true);
        addView(bar, new LayoutParams(LayoutParams.MATCH_PARENT, dp(8)));
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout legend = new LinearLayout(context);
        scroll.addView(legend);
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        NumberFormat numbers = NumberFormat.getIntegerInstance();
        for (int i = 0; i < Math.min(entries.size(), COLORS.length); i++) {
            boolean other = i == COLORS.length - 1 && entries.size() > COLORS.length;
            String name = other ? context.getString(R.string.language_other) : entries.get(i).getKey();
            long count = entries.get(i).getValue();
            if (other) for (int k = i + 1; k < entries.size(); k++) count += entries.get(k).getValue();
            int color = context.getColor(COLORS[i]);
            View segment = new View(context);
            segment.setBackgroundColor(color);
            bar.addView(segment, new LayoutParams(0, LayoutParams.MATCH_PARENT, count));
            TextView label = new TextView(context);
            label.setTextAppearance(R.style.V3Mono);
            label.setText(context.getString(R.string.language_value, name, numbers.format(count)));
            label.setGravity(Gravity.CENTER_VERTICAL);
            label.setMinHeight(dp(48));
            label.setMinWidth(dp(48));
            label.setPaddingRelative(0, 0, dp(16), 0);
            GradientDrawable dot = new GradientDrawable();
            dot.setShape(GradientDrawable.OVAL);
            dot.setColor(color);
            dot.setSize(dp(8), dp(8));
            label.setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, null, null);
            label.setCompoundDrawablePadding(dp(5));
            if (!other && open != null) label.setOnClickListener(view -> open.accept(name));
            legend.addView(label);
        }
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
}
