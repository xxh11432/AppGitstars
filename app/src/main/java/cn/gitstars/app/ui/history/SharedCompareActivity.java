package cn.gitstars.app.ui.history;

import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.lifecycle.Observer;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;

import cn.gitstars.app.R;
import cn.gitstars.app.data.history.HistoryApi.Detail;
import cn.gitstars.app.data.history.HistoryRepository;
import cn.gitstars.app.databinding.ActivitySharedCompareBinding;
import cn.gitstars.app.databinding.ItemCompareCellBinding;
import cn.gitstars.app.databinding.ItemCompareDimensionBinding;
import cn.gitstars.app.network.Work;
import cn.gitstars.app.ui.Views;
import cn.gitstars.app.ui.compare.ComparePresentation;
import cn.gitstars.app.ui.widget.ObservatoryGridDrawable;

/** Internal preview. The launching history window owns the capability, never the Intent. */
public final class SharedCompareActivity extends AppCompatActivity {
    static final String PUBLISHED = "published";
    private ActivitySharedCompareBinding b;
    private HistoryViewModel.Session session;
    private Detail target;
    private Work request;
    private boolean published;
    private final Observer<HistoryRepository> observer = store -> {
        if (target != null && target == store.detail() && published && !store.shared()) {
            clear();
            expired();
        } else if (target != null && target != store.detail()) {
            target = null;
            clear();
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        b = ActivitySharedCompareBinding.inflate(getLayoutInflater());
        b.getRoot().setSaveFromParentEnabled(false);
        if (Build.VERSION.SDK_INT >= 30) {
            b.getRoot().setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        }
        Views.content(this, b.getRoot());
        ViewCompat.setAccessibilityHeading(b.heading, true);
        ViewCompat.setAccessibilityHeading(b.title, true);
        ViewCompat.setAccessibilityHeading(b.shareDimensions, true);
        b.shareBanner.setForeground(new ObservatoryGridDrawable(this, true));
        b.shareBanner.setClipToOutline(true);
        b.back.setOnClickListener(v -> finish());
        b.refresh.setOnClickListener(v -> load());
        published = getIntent().getBooleanExtra(PUBLISHED, false);
        session = HistoryViewModel.viewing();
        if (session != null) {
            target = session.store.detail();
            session.changes.observeForever(observer);
        }
    }

    @Override protected void onStart() {
        super.onStart();
        load();
    }

    private void load() {
        clear();
        if (target == null || target != session.store.detail()) return;
        if (published && !session.store.shared()) {
            expired();
            return;
        }
        Work.Source<Detail> source = session.store.preview();
        if (source == null) return;
        b.title.setText(R.string.history_loading);
        request = Work.run(source, result -> {
            if (result.upgradeRequired()) b.title.setText(R.string.history_upgrade);
            else present(result);
            Views.show(b.refresh, published);
        }, error -> {
            if (error.status == 404) {
                expired();
                session.store.linkExpired(target);
            } else {
                b.title.setText(error.display());
                b.title.setTextColor(getColor(R.color.gs_err));
                Views.show(b.refresh, true);
            }
        });
    }

    private void expired() {
        if (session.store.revocation() == HistoryRepository.Revocation.NONE) {
            HistoryBadges.warning(b.title, R.string.share_expired);
        } else {
            HistoryBadges.visibility(b.title, session.store);
        }
    }

    // HistoryApi supplies a display-only v1 projection. Style its section boundaries without
    // interpreting snippets as markup, links, confidence scores or new recommendations.
    private void present(Detail result) {
        Views.show(b.previewStatus, true);
        if (published) HistoryBadges.badge(b.previewStatus, R.string.share_public_status,
                R.drawable.ic_globe, R.drawable.bg_pill_ok, R.color.gs_ok);
        else HistoryBadges.badge(b.previewStatus, R.string.share_preview_status,
                R.drawable.ic_lock, R.drawable.bg_pill_neutral, R.color.gs_sub);
        b.title.setBackground(null);
        b.title.setPadding(0, 0, 0, 0);
        b.title.setGravity(Gravity.START);
        b.title.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        b.title.setText(result.title());
        List<String> repos = Arrays.asList(result.title().split("、"));
        String[] sections = result.body().split("\n\n", -1);
        b.body.setText(sections[0]);
        Views.show(b.body, true);
        StringBuilder verdict = new StringBuilder();
        var rows = new HashMap<String, ItemCompareDimensionBinding>();
        ItemCompareCellBinding cell = null;
        String label = "";
        StringBuilder citations = new StringBuilder();
        for (int i = 1; i < sections.length; i++) {
            String section = sections[i];
            int end = section.indexOf('\n');
            int divider = section.indexOf(" · ");
            if (divider < 1 || end <= divider || !repos.contains(section.substring(0, divider))) {
                StringBuilder content = cell == null ? verdict : citations;
                if (content.length() > 0) content.append("\n\n");
                content.append(section);
                continue;
            }
            if (cell != null) addCitations(cell, label, citations.toString());
            citations.setLength(0);
            label = section.substring(divider + 3, end);
            var row = rows.get(label);
            if (row == null) {
                row = ItemCompareDimensionBinding.inflate(getLayoutInflater(), b.shareMatrix, true);
                rows.put(label, row);
                row.dimensionIndex.setText(getString(R.string.compare_index, rows.size()));
                row.dimensionLabel.setText(label);
                ViewCompat.setAccessibilityHeading(row.dimensionLabel, true);
            }
            cell = ItemCompareCellBinding.inflate(getLayoutInflater(), row.columns, true);
            cell.repo.setText(section.substring(0, divider));
            ComparePresentation.value(cell, section.substring(end + 1));
        }
        if (cell != null) addCitations(cell, label, citations.toString());
        Views.show(b.shareDimensions, cell != null);
        if (verdict.length() > 0) {
            int first = verdict.indexOf("\n\n");
            int caveats = verdict.indexOf(getString(R.string.compare_caveats) + "\n");
            b.shareVerdict.setText(ComparePresentation.verdict(this, verdict,
                    first < 0 ? verdict.length() : first, caveats));
            Views.show(b.shareBanner, true);
        }
    }

    private void addCitations(ItemCompareCellBinding cell, String label, String text) {
        if (text.isEmpty()) return;
        ComparePresentation.evidence(cell, label, getString(R.string.share_evidence),
                () -> ComparePresentation.citation(getLayoutInflater(), cell, text));
    }

    private void clear() {
        if (request != null) request.cancel();
        request = null;
        b.shareScroll.scrollTo(0, 0);
        Views.show(b.previewStatus, false);
        b.previewStatus.setText("");
        b.title.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, 0, 0);
        b.title.setBackgroundResource(R.drawable.bg_dotted_empty);
        int padding = getResources().getDimensionPixelSize(R.dimen.gs_space_20);
        b.title.setPadding(padding, padding, padding, padding);
        b.title.setGravity(Gravity.CENTER);
        b.title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        b.title.setTextColor(getColor(R.color.gs_ink));
        b.title.setText(R.string.share_unavailable_preview);
        b.body.setText("");
        Views.show(b.body, false);
        b.shareVerdict.setText("");
        Views.show(b.shareBanner, false);
        Views.show(b.shareDimensions, false);
        b.shareMatrix.removeAllViews();
        Views.show(b.refresh, false);
    }

    @Override protected void onStop() {
        clear();
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (session != null) session.changes.removeObserver(observer);
        super.onDestroy();
    }
}
