package cn.gitstars.app.ui.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;

import java.util.List;

import cn.gitstars.app.R;

/** One accessible action for the entire basket, including its visual CTA. */
public final class CompareDockView extends LinearLayout {
    private final TextView[] avatars = new TextView[3];
    private final TextView counter;

    public CompareDockView(Context context) { this(context, null); }

    public CompareDockView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setBaselineAligned(false);
        setMinimumHeight(dp(48));
        setBackgroundResource(R.drawable.bg_dock);
        setPaddingRelative(dp(10), dp(7), dp(8), dp(7));
        setClipToOutline(true);
        setForeground(new RippleDrawable(ColorStateList.valueOf(0x30AAAAAA), null, null));
        setFocusable(true);
        setClickable(true);

        for (int i = 0; i < avatars.length; i++) {
            TextView avatar = label(11);
            avatar.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            avatar.setBackgroundResource(R.drawable.bg_avatar_circle);
            avatar.setAutoSizeTextTypeUniformWithConfiguration(8, 11, 1, TypedValue.COMPLEX_UNIT_DIP);
            avatar.setVisibility(GONE);
            LayoutParams params = new LayoutParams(dp(26), dp(26));
            if (i > 0) params.setMarginStart(-dp(7));
            addView(avatar, params);
            avatars[i] = avatar;
        }

        counter = label(12.5f);
        counter.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        UiStyle.tabular(counter);
        LayoutParams space = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
        space.setMarginStart(dp(9));
        space.setMarginEnd(dp(4));
        addView(counter, space);

        TextView action = label(12);
        action.setText(R.string.compare_dock_cta);
        action.setTextColor(0xFF141413);
        action.setPaddingRelative(dp(12), dp(7), dp(12), dp(7));
        action.setBackgroundResource(R.drawable.bg_dock);
        action.setBackgroundTintList(ColorStateList.valueOf(context.getColor(R.color.gs_gold)));
        var arrow = AppCompatResources.getDrawable(context, R.drawable.ic_arrow_right).mutate();
        arrow.setTint(action.getCurrentTextColor());
        arrow.setBounds(0, 0, dp(15), dp(15));
        action.setCompoundDrawablesRelative(null, null, arrow, null);
        action.setCompoundDrawablePadding(dp(4));
        addView(action, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
    }

    private TextView label(float size) {
        TextView text = new TextView(getContext());
        text.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        text.setGravity(Gravity.CENTER);
        text.setIncludeFontPadding(false);
        text.setTextSize(size);
        text.setTextColor(getContext().getColor(R.color.gs_dock_ink));
        text.setTypeface(Typeface.DEFAULT_BOLD);
        return text;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override public CharSequence getAccessibilityClassName() { return Button.class.getName(); }

    public void bind(List<String> names) {
        counter.setText(getResources().getString(R.string.compare_dock_count, names.size()));
        setContentDescription(getResources().getString(R.string.compare_dock_description, names.size()));
        for (int i = 0; i < avatars.length; i++) {
            TextView avatar = avatars[i];
            avatar.setVisibility(i < names.size() ? VISIBLE : GONE);
            if (i >= names.size()) continue;
            String key = names.get(i);
            avatar.setText(UiStyle.monogram(key));
            avatar.setTextColor(UiStyle.avatarForeground(key));
            GradientDrawable circle = (GradientDrawable) avatar.getBackground().mutate();
            circle.setColor(UiStyle.avatarBackground(key));
            circle.setStroke(dp(2), getContext().getColor(R.color.gs_dock));
        }
    }
}
