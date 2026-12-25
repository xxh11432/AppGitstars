package cn.gitstars.app.ui.match;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.LayoutInflater;
import android.widget.LinearLayout;
import android.widget.Toast;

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
import cn.gitstars.app.ui.detail.RepoDetailActivity;
import cn.gitstars.app.ui.compare.BasketButton;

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
            card.matchRepo.setContentDescription(item.indexed()
                    ? context.getString(R.string.match_detail, item.fullName()) : label);
            card.matchRepo.setOnClickListener(v -> {
                if (item.indexed()) RepoDetailActivity.open(context, item.fullName());
                else browse(SafeLinks.github(item.fullName()));
            });
            card.getRoot().setOnClickListener(v -> card.matchRepo.performClick());
            card.matchFit.setText(context.getString(R.string.match_fit, item.percent()));
            card.matchReasons.setText(lines(item.reasons(), R.string.match_missing));
            card.matchRisks.setText(lines(item.risks(), R.string.match_missing));
            List<String> checks = new ArrayList<>();
            for (Check check : item.conditions()) {
                int status = switch (check.status()) {
                    case HIT -> R.string.match_hit;
                    case MISS -> R.string.match_miss;
                    case UNKNOWN -> R.string.match_unknown;
                };
                checks.add(context.getString(status) + " · " + condition(check.condition()));
            }
            card.matchChecks.setText(lines(checks, R.string.match_missing));
            if (item.evidence().isEmpty()) {
                var row = ItemMatchEvidenceBinding.inflate(inflater, card.matchEvidence, true);
                row.matchSnippet.setText(R.string.match_missing);
            }
            for (Evidence evidence : item.evidence()) {
                var row = ItemMatchEvidenceBinding.inflate(inflater, card.matchEvidence, true);
                String title = Json.or(evidence.section(), "README");
                row.matchSnippet.setText(String.join("\n", title, evidence.snippet()));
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
