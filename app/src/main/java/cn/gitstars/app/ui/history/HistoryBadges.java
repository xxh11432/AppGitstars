package cn.gitstars.app.ui.history;

import android.content.res.ColorStateList;
import android.widget.TextView;

import androidx.core.widget.TextViewCompat;

import cn.gitstars.app.R;
import cn.gitstars.app.data.history.HistoryApi.Kind;
import cn.gitstars.app.data.history.HistoryRepository;

final class HistoryBadges {
    private HistoryBadges() {}

    static void category(TextView view, Kind kind) {
        int fill = switch (kind) {
            case IDEAS -> R.color.gs_amber_bg;
            case CONVERSATIONS -> R.color.gs_teal_bg;
            case COMPARISONS -> R.color.gs_navy_bg;
        };
        int ink = switch (kind) {
            case IDEAS -> R.color.gs_amber_fg;
            case CONVERSATIONS -> R.color.gs_teal_fg;
            case COMPARISONS -> R.color.gs_navy_fg;
        };
        view.setBackgroundTintList(ColorStateList.valueOf(view.getContext().getColor(fill)));
        view.setTextColor(view.getContext().getColor(ink));
    }

    static void visibility(TextView view, HistoryRepository store) {
        switch (store.revocation()) {
            case CHECKING -> warning(view, R.string.share_checking);
            case UNVERIFIED -> warning(view, R.string.share_uncertain);
            case STILL_READABLE -> warning(view, R.string.share_accessible);
            case VERIFIED -> badge(view, R.string.share_revoked, R.drawable.ic_lock,
                    R.drawable.bg_pill_ok, R.color.gs_ok);
            case NONE -> {
                if (store.shared()) badge(view, R.string.history_shared, R.drawable.ic_globe,
                        R.drawable.bg_pill_ok, R.color.gs_ok);
                else badge(view, R.string.history_private, R.drawable.ic_lock,
                        R.drawable.bg_pill_neutral, R.color.gs_sub);
            }
        }
    }

    static void warning(TextView view, int text) {
        badge(view, text, R.drawable.ic_alert, R.drawable.compare_warning, R.color.gs_gold_text);
    }

    static void badge(TextView view, int text, int icon, int background, int color) {
        view.setText(text);
        view.setBackgroundResource(background);
        view.setTextColor(view.getContext().getColor(color));
        view.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
        TextViewCompat.setCompoundDrawableTintList(view, ColorStateList.valueOf(view.getCurrentTextColor()));
    }
}
