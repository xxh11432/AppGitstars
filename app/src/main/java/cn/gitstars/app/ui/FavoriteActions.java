package cn.gitstars.app.ui;

import android.content.Context;
import android.app.Dialog;
import android.widget.Button;
import android.view.LayoutInflater;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetBehavior;

import cn.gitstars.app.R;
import cn.gitstars.app.data.Accounts;
import cn.gitstars.app.data.favorites.FavoriteApi;
import cn.gitstars.app.data.favorites.Favorites;
import cn.gitstars.app.data.favorites.Favorites.Entry;
import cn.gitstars.app.databinding.DialogFavoriteNoteBinding;
import cn.gitstars.app.databinding.FavoriteActionsBinding;
import cn.gitstars.app.ui.login.LoginActivity;

import static cn.gitstars.app.ui.Views.show;

/** UI only. Never put notes, private identifiers or pending login actions in saved state. */
public final class FavoriteActions implements DefaultLifecycleObserver {
    public enum Place { CARD, DETAIL, LIST }
    private final Accounts accounts;
    private final Favorites store;
    private Dialog dialog;
    private String editing;
    private Entry original;

    public FavoriteActions(Accounts accounts, LifecycleOwner owner) {
        this.accounts = accounts;
        this.store = accounts.favorites();
        owner.getLifecycle().addObserver(this);
        accounts.favoriteChanges().observe(owner, value -> {
            if (dialog != null && original != store.entry(editing)) dismiss();
        });
    }

    @Override public void onStop(@NonNull LifecycleOwner owner) { dismiss(); }

    public void dismiss() {
        if (dialog != null) dialog.dismiss();
        dialog = null;
        original = null;
        editing = null;
    }

    public void render(FavoriteActionsBinding b, String name, Place place) {
        Context context = b.getRoot().getContext();
        Entry entry = store.entry(name);
        boolean guest = store.profile() == null;
        boolean saved = entry != null && entry.saved();
        boolean busy = entry != null && entry.busy();
        boolean retry = !guest && (entry == null || entry.status() == null);
        String note = saved && place != Place.CARD ? entry.status().note() : "";
        String error = entry == null ? "" : entry.error();
        b.favoriteNote.setText(note);
        b.favoriteError.setText(error);
        show(b.getRoot(), name != null);
        show(b.favoriteNote, !note.isEmpty());
        show(b.favoriteError, !error.isEmpty());
        show(b.editFavorite, saved && place != Place.CARD);
        b.editFavorite.setEnabled(!busy);
        b.editFavorite.setOnClickListener(null);
        b.toggleFavorite.setOnClickListener(null);
        if (name == null) return;
        int label = busy ? (entry.writing() ? R.string.favorite_saving : R.string.favorite_checking)
                : retry ? R.string.favorite_retry : !saved ? R.string.favorite_add
                : place == Place.LIST ? R.string.favorite_remove : R.string.favorite_saved;
        b.toggleFavorite.setText(label);
        b.toggleFavorite.setIconResource(saved ? R.drawable.ic_bookmark_filled : R.drawable.ic_bookmark);
        b.toggleFavorite.setContentDescription(context.getString(R.string.favorite_button,
                context.getString(saved && !busy ? R.string.favorite_remove : label), name));
        b.toggleFavorite.setEnabled(!busy && !accounts.state().restoring());
        long generation = store.generation();
        // A pooled holder must not keep a previous account's note in its listener.
        long sequence = entry == null ? -1 : entry.sequence();
        b.toggleFavorite.setOnClickListener(v -> {
            Entry current = store.entry(name);
            if (generation != store.generation() || busy
                    || sequence != (current == null ? -1 : current.sequence())) return;
            if (guest) LoginActivity.open(context);
            else if (retry) store.check(name);
            else if (saved && !current.status().note().isEmpty()) confirm(context, name, current);
            else store.toggle(name, current);
        });
        if (saved && place != Place.CARD) {
            b.editFavorite.setOnClickListener(v -> {
                Entry current = store.entry(name);
                if (!busy && current != null && current.sequence() == sequence
                        && generation == store.generation()) edit(context, name, current);
            });
        }
    }

    private void confirm(Context context, String name, Entry entry) {
        dismiss();
        editing = name;
        original = entry;
        AlertDialog confirmation = new MaterialAlertDialogBuilder(context).setTitle(R.string.favorite_remove)
                .setMessage(R.string.favorite_confirm)
                .setNegativeButton(R.string.favorite_cancel, null)
                .setPositiveButton(R.string.favorite_remove, (d, which) -> {
                    if (original == entry) store.toggle(name, entry);
                }).show();
        dialog = confirmation;
        confirmation.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(context.getColor(R.color.gs_err));
        confirmation.setOnDismissListener(d -> {
            if (dialog == confirmation) dismiss();
        });
    }

    private void edit(Context context, String name, Entry entry) {
        dismiss();
        editing = name;
        original = entry;
        var b = DialogFavoriteNoteBinding.inflate(LayoutInflater.from(context));
        b.getRoot().setSaveFromParentEnabled(false);
        BottomSheetDialog editor = new BottomSheetDialog(context);
        editor.setContentView(b.getRoot());
        editor.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        b.noteRepo.setText(name);
        b.cancelNote.setOnClickListener(v -> editor.dismiss());
        Button save = b.getRoot().findViewById(android.R.id.button1);
        save.setOnClickListener(v -> {
            if (original == entry && b.noteInput.length() <= FavoriteApi.MAX_NOTE) {
                store.edit(name, entry, b.noteInput.getText().toString());
            }
            editor.dismiss();
        });
        dialog = editor;
        editor.setOnDismissListener(d -> {
            b.noteInput.getText().clear();
            if (dialog == editor) {
                dialog = null;
                original = null;
                editing = null;
            }
        });
        editor.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        editor.show();
        Views.watch(b.noteInput, text -> {
            boolean valid = text.length() <= FavoriteApi.MAX_NOTE;
            b.noteCount.setTextColor(context.getColor(valid ? R.color.gs_muted : R.color.gs_err));
            b.noteCount.setText(context.getString(valid ? R.string.favorite_counter
                    : R.string.favorite_limit, text.length()));
            save.setEnabled(valid);
        });
        b.noteInput.setText(entry.status().note());
        b.noteInput.setSelection(b.noteInput.length());
    }
}
