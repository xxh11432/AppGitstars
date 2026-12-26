package cn.gitstars.app.ui.history;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import cn.gitstars.app.R;
import cn.gitstars.app.data.Accounts;
import cn.gitstars.app.data.detail.SafeLinks;
import cn.gitstars.app.data.history.AccountDeletion;
import cn.gitstars.app.data.history.HistoryApi.Detail;
import cn.gitstars.app.data.history.HistoryApi.Entry;
import cn.gitstars.app.data.history.HistoryApi.Kind;
import cn.gitstars.app.data.history.HistoryApi.Page;
import cn.gitstars.app.data.history.HistoryRepository;
import cn.gitstars.app.databinding.ActivityHistoryBinding;
import cn.gitstars.app.databinding.DialogDeleteAccountBinding;
import cn.gitstars.app.databinding.ItemHistoryEntryBinding;
import cn.gitstars.app.databinding.SheetShareActionBinding;
import cn.gitstars.app.ui.Views;
import cn.gitstars.app.ui.login.LoginActivity;
import cn.gitstars.app.ui.match.MatchActivity;

import static cn.gitstars.app.ui.Views.show;

public final class HistoryActivity extends AppCompatActivity {
    private static final String COMPARISON = "comparison";
    private static final String GENERATION = "generation";
    private ActivityHistoryBinding b;
    private HistoryViewModel.Session session;
    private HistoryRepository store;
    private final Observer<HistoryRepository> observer = ignored -> render();
    private long generation = -1;
    private Page renderedPage;
    private Detail renderedDetail;
    private boolean managing;
    private enum ShareAction { CREATE, COPY, REVOKE }
    private Dialog dialog;
    private DialogDeleteAccountBinding draft;

    public static void open(Context context) {
        Intent intent = new Intent(context, HistoryActivity.class);
        if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    public static void openComparison(Context context, long id, long generation) {
        if (id <= 0) return;
        context.startActivity(new Intent(context, HistoryActivity.class)
                .putExtra(COMPARISON, id).putExtra(GENERATION, generation));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        b = ActivityHistoryBinding.inflate(getLayoutInflater());
        privateView(b.getRoot());
        Views.content(this, b.getRoot());
        HistoryViewModel model = new ViewModelProvider(this).get(HistoryViewModel.class);
        session = model.session;
        store = session.store;
        model.start(getIntent().getLongExtra(COMPARISON, 0), getIntent().getLongExtra(GENERATION, -1));
        ViewCompat.setAccessibilityHeading(b.heading, true);
        ViewCompat.setAccessibilityHeading(b.title, true);
        b.login.setOnClickListener(v -> LoginActivity.open(this));
        b.back.setOnClickListener(v -> back());
        b.manage.setOnClickListener(v -> {
            managing = true;
            render();
            b.scroll.scrollTo(0, 0);
        });
        b.ideas.setOnClickListener(v -> store.select(Kind.IDEAS));
        b.conversations.setOnClickListener(v -> store.select(Kind.CONVERSATIONS));
        b.comparisons.setOnClickListener(v -> store.select(Kind.COMPARISONS));
        b.previous.setOnClickListener(v -> store.move(-1));
        b.next.setOnClickListener(v -> store.move(1));
        b.refresh.setOnClickListener(v -> store.refresh());
        b.remove.setOnClickListener(v -> confirmRemoval());
        b.createShare.setOnClickListener(v -> confirmSharing(ShareAction.CREATE));
        b.copyShare.setOnClickListener(v -> confirmSharing(ShareAction.COPY));
        b.revokeShare.setOnClickListener(v -> confirmSharing(ShareAction.REVOKE));
        b.previewShare.setOnClickListener(v -> {
            if (store.shareable() && !store.busy()) {
                startActivity(new Intent(this, SharedCompareActivity.class)
                        .putExtra(SharedCompareActivity.PUBLISHED, store.shared()));
            }
        });
        b.matchIdea.setOnClickListener(v -> {
            if (!store.busy() && store.kind() == Kind.IDEAS && store.detail() != null
                    && generation == session.accounts.state().generation()) {
                MatchActivity.openWithIdea(this, store.detail().id());
            }
        });
        b.logout.setOnClickListener(v -> session.accounts.logout());
        b.deleteAccount.setOnClickListener(v -> confirmAccount());
        b.verify.setOnClickListener(v -> store.verifyAccount());
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { back(); }
        });
        // Also scrub an obscured/stopped window immediately on logout or account change.
        session.changes.observeForever(observer);
    }

    private static void privateView(View root) {
        root.setSaveFromParentEnabled(false);
        if (Build.VERSION.SDK_INT >= 30) {
            root.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        }
    }

    private void back() {
        if (store.deletion().active()) finish();
        else if (managing) {
            managing = false;
            render();
        } else if (store.detail() != null && !store.busy()) store.closeDetail();
        else finish();
    }

    private void render() {
        Accounts.State account = session.accounts.state();
        if (generation != store.generation()) {
            dismiss();
            generation = store.generation();
            managing = false;
            b.scroll.scrollTo(0, 0);
        }
        boolean member = account.signedIn();
        AccountDeletion deletion = store.deletion();
        if (deletion.active()) managing = true;
        if (store.busy() || renderedDetail != store.detail()) dismiss();
        boolean list = member && !managing && store.detail() == null;
        b.heading.setText(managing ? R.string.history_manage : R.string.history_title);
        show(b.manage, list);
        show(b.login, !member && !account.restoring());
        show(b.list, list);
        show(b.detail, member && !managing && store.detail() != null);
        show(b.account, member && managing);
        show(b.accountActions, !deletion.active());
        b.deleteAccount.setEnabled(!store.busy());
        b.deleteAccount.setAlpha(store.busy() ? 0.5f : 1f);
        show(b.verification, deletion.active());
        b.verificationStatus.setText(deletion.notice());
        show(b.verify, deletion.phase() == AccountDeletion.Phase.PENDING);
        show(b.loading, account.restoring() || store.busy());
        String message = store.notice();
        if (!member) {
            message = account.notice().isEmpty() ? getString(account.restoring()
                    ? R.string.history_restoring : R.string.history_guest) : account.notice();
        } else if (deletion.active()) message = "";
        else if (store.busy() && message.isEmpty()) message = getString(R.string.history_loading);
        b.status.setText(message);
        show(b.status, !message.isEmpty());
        renderPage(store.page());
        renderDetail(store.detail());
        if (!message.isEmpty() || deletion.active()) b.scroll.scrollTo(0, 0);
        if (getLifecycle().getCurrentState() == Lifecycle.State.RESUMED) sendIfReady();
    }

    private void tab(Button button, Kind kind) {
        button.setSelected(store.kind() == kind);
        button.setEnabled(!store.busy());
    }

    private int kindLabel() {
        return switch (store.kind()) {
            case IDEAS -> R.string.history_ideas;
            case CONVERSATIONS -> R.string.history_conversations;
            case COMPARISONS -> R.string.history_comparisons;
        };
    }

    private void renderPage(Page page) {
        tab(b.ideas, Kind.IDEAS);
        tab(b.conversations, Kind.CONVERSATIONS);
        tab(b.comparisons, Kind.COMPARISONS);
        b.refresh.setEnabled(!store.busy());
        show(b.empty, page != null && page.items().isEmpty() && !store.busy());
        show(b.pages, page != null && (page.hasNext() || page.page() > 1));
        b.previous.setEnabled(!store.busy() && page != null && page.page() > 1);
        b.next.setEnabled(!store.busy() && page != null && page.hasNext());
        if (renderedPage != page) {
            renderedPage = page;
            b.scroll.scrollTo(0, 0);
            b.rows.removeAllViews();
            b.count.setText(page == null ? "" : getString(R.string.history_page, page.page(), page.total()));
            if (page != null) for (Entry item : page.items()) {
                var row = ItemHistoryEntryBinding.inflate(getLayoutInflater(), b.rows, false);
                row.typeBadge.setText(kindLabel());
                HistoryBadges.category(row.typeBadge, store.kind());
                row.title.setText(item.title());
                row.summary.setText(item.summary());
                show(row.summary, !item.summary().isEmpty());
                row.time.setText(item.time());
                show(row.time, !item.time().isEmpty());
                row.getRoot().setContentDescription(getString(R.string.history_open,
                        getString(kindLabel()), item.title(), item.summary(), item.time()));
                row.getRoot().setOnClickListener(v -> store.open(item));
                b.rows.addView(row.getRoot());
            }
        }
        for (int i = 0; i < b.rows.getChildCount(); i++) b.rows.getChildAt(i).setEnabled(!store.busy());
    }

    private void renderDetail(Detail detail) {
        show(b.sharing, store.shareable());
        boolean shared = store.shared();
        show(b.revokeShare, shared);
        show(b.copyShare, shared);
        b.copyShare.setEnabled(!store.busy());
        HistoryBadges.visibility(b.shareStatus, store);
        b.createShare.setText(shared ? R.string.share_again : R.string.share_create);
        b.previewShare.setText(shared ? R.string.share_open : R.string.share_preview);
        b.createShare.setEnabled(!store.busy());
        b.previewShare.setEnabled(!store.busy());
        b.revokeShare.setEnabled(!store.busy());
        b.revokeShare.setAlpha(store.busy() ? 0.5f : 1f);
        b.remove.setEnabled(!store.busy());
        b.remove.setAlpha(store.busy() ? 0.5f : 1f);
        b.matchIdea.setEnabled(!store.busy());
        show(b.matchIdea, detail != null && store.kind() == Kind.IDEAS && detail.id() > 0);
        if (renderedDetail == detail) return;
        renderedDetail = detail;
        b.scroll.scrollTo(0, 0);
        b.detailType.setText(kindLabel());
        HistoryBadges.category(b.detailType, store.kind());
        b.title.setText(detail == null ? "" : detail.title());
        b.body.setText(detail == null ? "" : detail.upgradeRequired()
                ? getString(R.string.history_upgrade) : detail.body());
        show(b.remove, detail != null && store.kind() != Kind.IDEAS);
        b.remove.setText(store.kind() == Kind.CONVERSATIONS
                ? R.string.history_remove_conversation : R.string.history_remove_comparison);
    }

    private void confirmSharing(ShareAction action) {
        if (!store.shareable() || store.busy() || dialog != null
                || action != ShareAction.CREATE && !store.shared()) return;
        Detail target = store.detail();
        var sheet = new BottomSheetDialog(this);
        dialog = sheet;
        var content = SheetShareActionBinding.inflate(getLayoutInflater());
        privateView(content.getRoot());
        sheet.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        sheet.setContentView(content.getRoot());
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        content.shareActionTitle.setText(switch (action) {
            case CREATE -> R.string.share_warning;
            case COPY -> R.string.share_copy;
            case REVOKE -> R.string.share_revoke;
        });
        content.shareActionText.setText(switch (action) {
            case CREATE -> R.string.share_disclosure;
            case COPY -> R.string.share_copy_warning;
            case REVOKE -> R.string.share_revoke_message;
        });
        Button confirm = content.getRoot().findViewById(android.R.id.button1);
        confirm.setText(switch (action) {
            case CREATE -> R.string.share_confirm;
            case COPY -> R.string.share_copy;
            case REVOKE -> R.string.share_revoke_confirm;
        });
        if (action == ShareAction.REVOKE) {
            confirm.setTextColor(getColor(R.color.gs_err));
            confirm.setBackgroundTintList(ColorStateList.valueOf(getColor(R.color.gs_err_bg)));
        }
        confirm.setOnClickListener(v -> {
            if (dialog != sheet || store.detail() != target) return;
            dismiss();
            switch (action) {
                case CREATE -> store.confirmShare(target);
                case COPY -> store.confirmCopy(target, this::copyLink);
                case REVOKE -> store.confirmRevoke(target);
            }
        });
        content.getRoot().findViewById(android.R.id.button2).setOnClickListener(v -> sheet.dismiss());
        sheet.setOnDismissListener(closed -> {
            if (dialog == closed) dialog = null;
        });
        sheet.show();
    }

    private void copyLink(String url) {
        if (!SafeLinks.isHttps(url) || isFinishing() || generation != store.generation()
                || !session.accounts.state().signedIn() || !getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) return;
        var clip = ClipData.newPlainText(getString(R.string.share_readonly), url);
        var options = new PersistableBundle();
        options.putBoolean("android.content.extra.IS_SENSITIVE", true);
        clip.getDescription().setExtras(options);
        try {
            getSystemService(ClipboardManager.class).setPrimaryClip(clip);
            Toast.makeText(this, R.string.share_copied, Toast.LENGTH_SHORT).show();
        } catch (SecurityException denied) {
            Toast.makeText(this, R.string.detail_copy_failed, Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onPostResume() {
        super.onPostResume();
        sendIfReady();
    }

    private void sendIfReady() {
        if (isFinishing() || !session.accounts.state().signedIn() || generation != store.generation()) return;
        String text = store.takeShareText();
        if (text == null) return;
        try {
            Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
            startActivity(Intent.createChooser(send, getString(R.string.share_chooser)));
        } catch (ActivityNotFoundException | SecurityException ignored) {
            Toast.makeText(this, R.string.share_unavailable, Toast.LENGTH_LONG).show();
        }
    }

    private void confirmRemoval() {
        Detail target = store.detail();
        if (target == null || dialog != null || store.busy()) return;
        dialog = new MaterialAlertDialogBuilder(this).setIcon(R.drawable.ic_alert).setTitle(b.remove.getText())
                .setMessage(store.kind() == Kind.CONVERSATIONS
                        ? R.string.history_confirm_conversation : R.string.history_confirm_comparison)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.history_confirm, (d, which) -> {
                    if (dialog == d) store.confirmRemoval(target);
                }).create();
        showDestructiveDialog();
    }

    private void confirmAccount() {
        if (dialog != null || store.busy() || store.deletion().active()) return;
        long confirmedGeneration = generation;
        draft = DialogDeleteAccountBinding.inflate(getLayoutInflater());
        privateView(draft.getRoot());
        dialog = new MaterialAlertDialogBuilder(this).setTitle(R.string.history_delete_account)
                .setView(draft.getRoot()).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.history_confirm, null).create();
        showDestructiveDialog();
        Button submit = ((AlertDialog) dialog).getButton(AlertDialog.BUTTON_POSITIVE);
        submit.setEnabled(false);
        Views.watch(draft.confirmation, input -> submit.setEnabled(store.deletion().canSubmit(input)));
        submit.setOnClickListener(v -> {
            if (draft == null) return;
            String input = draft.confirmation.getText().toString();
            dismiss();
            store.submitAccount(confirmedGeneration, input);
        });
    }

    private void showDestructiveDialog() {
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.getWindow().setGravity(Gravity.BOTTOM);
        dialog.getWindow().setBackgroundDrawableResource(R.drawable.bg_sheet);
        dialog.setOnDismissListener(closed -> {
            if (dialog == closed) dismiss();
        });
        dialog.show();
        int height = Math.round(48 * getResources().getDisplayMetrics().density);
        Button positive = ((AlertDialog) dialog).getButton(AlertDialog.BUTTON_POSITIVE);
        positive.setMinimumHeight(height);
        positive.setTextColor(new ColorStateList(
                new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{getColor(R.color.gs_muted), getColor(R.color.gs_err)}));
        ((AlertDialog) dialog).getButton(AlertDialog.BUTTON_NEGATIVE).setMinimumHeight(height);
    }

    private void dismiss() {
        if (draft != null) draft.confirmation.setText("");
        draft = null;
        Dialog closing = dialog;
        dialog = null;
        if (closing != null) closing.dismiss();
    }

    @Override protected void onStop() {
        dismiss();
        super.onStop();
    }

    @Override protected void onDestroy() {
        session.changes.removeObserver(observer);
        dismiss();
        super.onDestroy();
    }
}
