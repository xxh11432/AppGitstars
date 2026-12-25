package cn.gitstars.app.ui.history;

import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.lifecycle.Observer;

import cn.gitstars.app.R;
import cn.gitstars.app.data.history.HistoryApi.Detail;
import cn.gitstars.app.data.history.HistoryRepository;
import cn.gitstars.app.databinding.ActivitySharedCompareBinding;
import cn.gitstars.app.network.Work;
import cn.gitstars.app.ui.Views;

/** Internal preview. The launching history window owns the capability, never the Intent. */
public final class SharedCompareActivity extends AppCompatActivity {
    static final String PUBLISHED = "published";
    private ActivitySharedCompareBinding b;
    private HistoryViewModel.Session session;
    private Detail target;
    private Work request;
    private boolean published;
    private final Observer<HistoryRepository> observer = store -> {
        if (target != null && target != store.detail()) {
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
            b.title.setText(R.string.share_expired);
            return;
        }
        Work.Source<Detail> source = session.store.preview();
        if (source == null) return;
        b.title.setText(R.string.history_loading);
        request = Work.run(source, result -> {
            if (result.upgradeRequired()) b.title.setText(R.string.history_upgrade);
            else {
                b.title.setText(result.title());
                b.body.setText(result.body());
            }
            Views.show(b.refresh, published);
        }, error -> {
            b.title.setText(error.display());
            if (error.status == 404) session.store.linkExpired(target);
            else Views.show(b.refresh, true);
        });
    }

    private void clear() {
        if (request != null) request.cancel();
        request = null;
        b.title.setText(R.string.share_unavailable_preview);
        b.body.setText("");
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
