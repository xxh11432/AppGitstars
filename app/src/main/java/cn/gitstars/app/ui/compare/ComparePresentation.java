package cn.gitstars.app.ui.compare;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.View;

import androidx.core.widget.TextViewCompat;

import java.util.Locale;

import cn.gitstars.app.R;
import cn.gitstars.app.databinding.ItemCompareCellBinding;
import cn.gitstars.app.databinding.ItemMatchEvidenceBinding;
import cn.gitstars.app.ui.Views;

/** Shared typography and risk signals for streaming results and read-only previews. */
public final class ComparePresentation {
    private ComparePresentation() {}

    public static CharSequence verdict(Context context, CharSequence content, int headlineEnd, int caveats) {
        SpannableString text = new SpannableString(content);
        if (headlineEnd > 0) text.setSpan(new StyleSpan(Typeface.BOLD), 0, headlineEnd,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (caveats >= 0) {
            text.setSpan(new ForegroundColorSpan(context.getColor(R.color.gs_hero_sub)), caveats, text.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.setSpan(new RelativeSizeSpan(0.85f), caveats, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return text;
    }

    public static void value(ItemCompareCellBinding cell, String value) {
        var context = cell.getRoot().getContext();
        String text = value.toLowerCase(Locale.ROOT);
        boolean warning = text.contains(context.getString(R.string.match_missing)) || text.contains("未知")
                || text.contains("不明确") || text.contains("未确认") || text.contains("待核")
                || text.contains("需核") || text.contains("高风险") || text.contains("未见标准")
                || text.contains("受限") || text.contains("不支持") || text.contains("unknown")
                || text.contains("noassertion") || text.contains("restricted");
        cell.getRoot().setBackgroundResource(warning ? R.drawable.compare_warning : R.drawable.bg_card_subtle);
        cell.repo.setTextColor(context.getColor(warning ? R.color.gs_gold_text : R.color.gs_ink));
        cell.value.setTextColor(context.getColor(warning ? R.color.gs_gold_text : R.color.gs_sub));
        cell.repo.setCompoundDrawablesRelativeWithIntrinsicBounds(warning ? R.drawable.ic_alert : 0, 0, 0, 0);
        TextViewCompat.setCompoundDrawableTintList(cell.repo, ColorStateList.valueOf(cell.repo.getCurrentTextColor()));
        cell.value.setText(value);
    }

    public static ItemMatchEvidenceBinding citation(LayoutInflater inflater, ItemCompareCellBinding cell, String text) {
        var quote = ItemMatchEvidenceBinding.inflate(inflater, cell.evidence, true);
        // The match screen has a separate collapse control. Here the whole quote expands with the cell.
        quote.matchSnippet.setMaxLines(Integer.MAX_VALUE);
        quote.matchSnippet.setEllipsize(null);
        quote.matchSnippet.setTextColor(cell.getRoot().getContext().getColor(R.color.gs_sub));
        quote.matchSnippet.setText(text);
        return quote;
    }

    public static void evidence(ItemCompareCellBinding cell, String label, String open, Runnable inflate) {
        evidence(cell, label, open, false, inflate);
    }

    static void evidence(ItemCompareCellBinding cell, String label, String open, boolean expanded, Runnable inflate) {
        Views.show(cell.expand, true);
        if (expanded) inflate.run();
        toggle(cell, label, open, expanded);
        cell.expand.setOnClickListener(v -> {
            if (cell.evidence.getChildCount() == 0) inflate.run();
            toggle(cell, label, open, cell.evidence.getVisibility() != View.VISIBLE);
        });
    }

    private static void toggle(ItemCompareCellBinding cell, String label, String open, boolean expanded) {
        Context context = cell.getRoot().getContext();
        Views.show(cell.evidence, expanded);
        cell.expand.setText(expanded ? context.getString(R.string.compare_hide) : open);
        cell.expand.setContentDescription(context.getString(R.string.compare_evidence_label,
                label, cell.repo.getText(), cell.expand.getText()));
    }
}
