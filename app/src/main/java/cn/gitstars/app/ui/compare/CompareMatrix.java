package cn.gitstars.app.ui.compare;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.LayoutInflater;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.core.view.ViewCompat;

import java.util.HashMap;
import java.util.Map;

import cn.gitstars.app.R;
import cn.gitstars.app.data.compare.CompareState;
import cn.gitstars.app.data.compare.CompareState.Cell;
import cn.gitstars.app.data.compare.CompareState.Dimension;
import cn.gitstars.app.data.compare.CompareState.Key;
import cn.gitstars.app.data.detail.SafeLinks;
import cn.gitstars.app.databinding.ItemCompareCellBinding;
import cn.gitstars.app.databinding.ItemCompareDimensionBinding;
import cn.gitstars.app.network.Json;

import static cn.gitstars.app.ui.Views.show;

/** Keep each row's scroll position and expanded evidence as unrelated cells arrive. */
final class CompareMatrix {
    private final LinearLayout parent;
    private final Context context;
    private final LayoutInflater inflater;
    private final Map<Key, ItemCompareCellBinding> columns = new HashMap<>();
    private CompareState previous;
    private boolean expandAll;

    CompareMatrix(LinearLayout parent) {
        this.parent = parent;
        context = parent.getContext();
        inflater = LayoutInflater.from(context);
    }

    boolean render(CompareState state, boolean differences, boolean expand) {
        boolean toggleAll = expandAll != expand;
        expandAll = expand;
        boolean rebuild = previous == null || previous.plan() != state.plan();
        if (rebuild) {
            parent.removeAllViews();
            columns.clear();
            if (state.plan() != null) build(state.plan());
        }
        int index = 0;
        boolean visible = false;
        if (state.plan() != null) for (Dimension dimension : state.plan().dimensions()) {
            boolean include = !differences || !state.identical(dimension);
            show(parent.getChildAt(index++), include);
            visible |= include;
            for (String repo : state.plan().repos()) {
                Key key = new Key(dimension.key(), repo);
                Cell cell = state.cells().get(key);
                if (rebuild || toggleAll || previous.cells().get(key) != cell || cell == null && previous.busy() != state.busy()) {
                    bind(columns.get(key), dimension.label(), cell, state.busy());
                }
            }
        }
        previous = state;
        return visible;
    }

    private void build(CompareState.Plan plan) {
        int number = 0;
        for (Dimension dimension : plan.dimensions()) {
            var row = ItemCompareDimensionBinding.inflate(inflater, parent, true);
            row.dimensionIndex.setText(context.getString(R.string.compare_index, ++number));
            row.dimensionLabel.setText(dimension.label());
            ViewCompat.setAccessibilityHeading(row.dimensionLabel, true);
            for (String repo : plan.repos()) {
                var column = ItemCompareCellBinding.inflate(inflater, row.columns, true);
                column.repo.setText(repo);
                columns.put(new Key(dimension.key(), repo), column);
            }
        }
    }

    private void bind(ItemCompareCellBinding column, String label, Cell cell, boolean busy) {
        column.evidence.removeAllViews();
        show(column.evidence, false);
        show(column.expand, false);
        show(column.confidence, cell != null && cell.sufficient());
        column.expand.setOnClickListener(null);
        column.expand.setContentDescription(null);
        if (cell == null) {
            ComparePresentation.value(column, context.getString(busy ? R.string.compare_wait : R.string.match_missing));
            return;
        }
        ComparePresentation.value(column, cell.display());
        column.confidence.setText(cell.sufficient()
                ? context.getString(R.string.compare_confidence, Math.round(cell.confidence() * 100)) : "");
        if (cell.evidence().isEmpty()) return;
        String open = context.getString(R.string.compare_evidence, cell.evidence().size());
        ComparePresentation.evidence(column, label, open, expandAll, () -> {
            for (var source : cell.evidence()) {
                var row = ComparePresentation.citation(inflater, column,
                        String.join("\n", Json.or(source.section(), "README"), source.snippet()));
                String url = source.sourceUrl();
                if (!SafeLinks.isHttps(url)) continue;
                show(row.matchSource, true);
                row.matchSource.setText(context.getString(R.string.match_source, Uri.parse(url).getHost()));
                row.matchSource.setOnClickListener(button -> {
                    try {
                        context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                .addCategory(Intent.CATEGORY_BROWSABLE));
                    } catch (ActivityNotFoundException | SecurityException unavailable) {
                        Toast.makeText(context, R.string.match_no_browser, Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });
    }
}
