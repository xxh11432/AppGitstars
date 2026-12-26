package cn.gitstars.app.ui.match;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.ImageSpan;
import android.view.LayoutInflater;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.appcompat.content.res.AppCompatResources;

import com.google.gson.JsonElement;

import java.util.ArrayList;
import java.util.List;

import cn.gitstars.app.R;
import cn.gitstars.app.data.detail.SafeLinks;
import cn.gitstars.app.data.match.MatchState.Candidate;
import cn.gitstars.app.data.match.MatchState.Check;
import cn.gitstars.app.data.match.MatchState.Condition;
import cn.gitstars.app.data.match.MatchState.Evidence;
import cn.gitstars.app.databinding.ItemMatchCandidateBinding;
import cn.gitstars.app.databinding.ItemMatchEvidenceBinding;
import cn.gitstars.app.network.Json;
import cn.gitstars.app.ui.compare.BasketButton;
import cn.gitstars.app.ui.detail.RepoDetailActivity;
import cn.gitstars.app.ui.widget.UiStyle;

import static cn.gitstars.app.ui.Views.show;

/** Append-only within one attempt. The protocol bounds this list to ten cards. */
final class MatchAdapter {
    private final LinearLayout parent;
    private final Context context;
    private final LayoutInflater inflater;

    private final Runnable added;

    MatchAdapter(LinearLayout parent, Runnable added) {
        this.parent = parent;
        this.added = added;
        context = parent.getContext();
        inflater = LayoutInflater.from(context);
    }

    void bindBasket(List<Candidate> candidates) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            Candidate item = candidates.get(i);
            BasketButton.bind(parent.getChildAt(i).findViewById(R.id.matchCompare),
                    item.indexed() ? item.repo().id() : 0, item.fullName(), added);
        }
    }

    void submit(List<Candidate> candidates) {
        if (candidates.isEmpty()) parent.removeAllViews();
        for (int i = parent.getChildCount(); i < candidates.size(); i++) {
            Candidate item = candidates.get(i);
            var card = ItemMatchCandidateBinding.inflate(inflater, parent, false);
            BasketButton.bind(card.matchCompare, item.indexed() ? item.repo().id() : 0, item.fullName(), added);
            String label = item.indexed() ? item.fullName() : context.getString(R.string.match_external, item.fullName());
            card.matchRepo.setText(context.getString(R.string.match_rank, i + 1, label));
            card.matchDescription.setText(item.displayDescription());
            show(card.matchDescription, !item.displayDescription().isEmpty());
            card.matchRepo.setContentDescription(item.indexed()
                    ? context.getString(R.string.match_detail, item.fullName()) : label);
            card.matchRepo.setOnClickListener(v -> {
                if (item.indexed()) RepoDetailActivity.open(context, item.fullName());
                else browse(SafeLinks.github(item.fullName()));
            });
            card.getRoot().setOnClickListener(v -> card.matchRepo.performClick());
            Integer score = item.percent();
            card.fitRing.setScore(score);
            card.fitRing.setColor(context.getColor(score == null ? R.color.gs_sub
                    : score >= 85 ? R.color.gs_ok : score >= 75 ? R.color.gs_gold_text : R.color.gs_slate_fg));
            UiStyle.tabular(card.matchFit);
            card.matchFit.setText(score == null ? context.getString(R.string.match_no_fit)
                    : context.getString(R.string.match_fit, score));
            card.matchReasons.setText(lines(item.reasons(), R.string.match_missing));
            card.matchRisks.setText(lines(item.risks(), R.string.match_missing));
            card.matchChecks.setText(checks(item.conditions()));
            if (item.evidence().isEmpty()) {
                var row = ItemMatchEvidenceBinding.inflate(inflater, card.matchEvidence, true);
                row.matchSnippet.setText(R.string.match_missing);
            }
            for (Evidence evidence : item.evidence()) {
                var row = ItemMatchEvidenceBinding.inflate(inflater, card.matchEvidence, true);
                String title = Json.or(evidence.section(), "README");
                row.matchSnippet.setText(String.join("\n", title, evidence.snippet()));
                expandable(row);
                String url = evidence.sourceUrl();
                if (!url.isEmpty()) {
                    show(row.matchSource, true);
                    row.matchSource.setText(context.getString(R.string.match_source, Uri.parse(url).getHost()));
                    row.matchSource.setOnClickListener(v -> browse(url));
                }
            }
            parent.addView(card.getRoot());
        }
    }

    private record Badge(int label, int icon, int ink, int background) {}

    private CharSequence checks(List<Check> conditions) {
        if (conditions.isEmpty()) return context.getString(R.string.match_missing);
        var rows = new SpannableStringBuilder();
        int size = context.getResources().getDimensionPixelSize(R.dimen.gs_space_16);
        for (Check check : conditions) {
            Badge badge = switch (check.status()) {
                case HIT -> new Badge(R.string.match_hit, R.drawable.ic_check, R.color.gs_ok, R.color.gs_ok_bg);
                case MISS -> new Badge(R.string.match_miss, R.drawable.ic_cross, R.color.gs_err, R.color.gs_err_bg);
                case UNKNOWN -> new Badge(R.string.match_unknown, R.drawable.ic_alert,
                        R.color.gs_gold_text, R.color.gs_gold_bg);
            };
            if (rows.length() > 0) rows.append('\n');
            int start = rows.length();
            int ink = context.getColor(badge.ink());
            var icon = AppCompatResources.getDrawable(context, badge.icon()).mutate();
            icon.setBounds(0, 0, size, size);
            icon.setTint(ink);
            rows.append("\uFFFC ").append(context.getString(badge.label())).append(' ');
            rows.setSpan(new ImageSpan(icon, ImageSpan.ALIGN_BASELINE), start, start + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            rows.setSpan(new BackgroundColorSpan(context.getColor(badge.background())),
                    start, rows.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            rows.append("  ").append(condition(check.condition()));
            rows.setSpan(new ForegroundColorSpan(ink), start, rows.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return rows;
    }

    private static void expandable(ItemMatchEvidenceBinding row) {
        var snippet = row.matchSnippet;
        int preview = snippet.getMaxLines();
        snippet.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            var layout = snippet.getLayout();
            if (layout == null || snippet.getMaxLines() != preview) return;
            int last = layout.getLineCount() - 1;
            show(row.matchExpand, last >= 0 && (layout.getEllipsisCount(last) > 0
                    || layout.getLineEnd(last) < snippet.length() || last >= preview));
        });
        row.matchExpand.setOnClickListener(v -> {
            boolean expand = snippet.getMaxLines() == preview;
            snippet.setMaxLines(expand ? Integer.MAX_VALUE : preview);
            row.matchExpand.setText(expand ? R.string.match_collapse : R.string.match_expand);
        });
    }

    String group(List<Condition> conditions) {
        List<String> text = new ArrayList<>();
        for (Condition item : conditions) text.add(condition(item));
        return lines(text, R.string.match_unspecified);
    }

    private static String condition(Condition item) {
        JsonElement value = item.value();
        String text;
        if (value.isJsonArray()) {
            List<String> parts = new ArrayList<>();
            for (JsonElement part : value.getAsJsonArray()) parts.add(part.getAsString());
            text = String.join("、", parts);
        } else text = value.getAsString();
        return item.key() + " · " + text + (item.note().isEmpty() ? "" : "（" + item.note() + "）");
    }

    String lines(List<String> items, int empty) {
        return items.isEmpty() ? context.getString(empty) : "• " + String.join("\n• ", items);
    }

    private void browse(String url) {
        if (!SafeLinks.isHttps(url)) return;
        try {
            context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(context, R.string.match_no_browser, Toast.LENGTH_SHORT).show();
        }
    }
}
