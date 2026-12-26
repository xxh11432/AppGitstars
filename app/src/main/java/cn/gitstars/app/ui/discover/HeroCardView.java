package cn.gitstars.app.ui.discover;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.Canvas;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;

import java.text.NumberFormat;

import cn.gitstars.app.R;
import cn.gitstars.app.ui.widget.RepoAvatarLoader;
import cn.gitstars.app.data.repo.Repo;
import cn.gitstars.app.ui.detail.RepoDetailActivity;
import cn.gitstars.app.ui.widget.UiStyle;
import cn.gitstars.app.ui.widget.ObservatoryGridDrawable;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static cn.gitstars.app.network.Json.or;

/** One fixed-height slide. Only the summary consumes remaining vertical space. */
@SuppressLint("ViewConstructor") // Built only by HeroStackView with a repository and a reveal action.
final class HeroCardView extends LinearLayout {
    private static final int[] THEMES = {R.color.gs_hero_obsidian, R.color.gs_hero_navy,
            R.color.gs_hero_pine, R.color.gs_hero_espresso};
    private static final int[] ACCENTS = {R.color.gs_hero_gold, R.color.discover_ice,
            R.color.discover_mint, R.color.discover_amber};

    private final Repo repo;
    private final MaterialButton compare;
    private boolean front;
    private final ObservatoryGridDrawable grid;

    HeroCardView(Context context, Repo repo, int index, String label, Runnable reveal) {
        super(context);
        this.repo = repo;
        grid = new ObservatoryGridDrawable(context, true);
        setWillNotDraw(false);
        setOrientation(VERTICAL);
        setPadding(dp(18), dp(14), dp(18), dp(6));
        int radius = getResources().getDimensionPixelSize(R.dimen.gs_radius_hero);
        var surface = RepoPresentation.rounded(context.getColor(THEMES[index]), radius);
        surface.setStroke(dp(1), 0x20FFFFFF);
        setBackground(surface);
        setClipToOutline(true);
        setOnClickListener(v -> {
            if (front) RepoDetailActivity.open(context, repo.fullName());
            else reveal.run();
        });

        LinearLayout kicker = new LinearLayout(context);
        kicker.setGravity(Gravity.CENTER_VERTICAL);
        kicker.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        String rank = context.getString(R.string.repo_rank, index + 1);
        String category = or(repo.category(), context.getString(R.string.discover_section));
        kicker.addView(text(context.getString(R.string.discover_kicker, category), 11, R.color.gs_hero_sub),
                new LayoutParams(0, WRAP_CONTENT, 1));
        // No historical deltas in the rank response. Highlight the real heat score or rank.
        String metric = repo.heatScore() == null ? rank : context.getString(R.string.discover_heat,
                NumberFormat.getIntegerInstance().format(repo.heatScore()));
        TextView accent = text(metric, 11.5f, ACCENTS[index]);
        accent.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        UiStyle.tabular(accent);
        kicker.addView(accent, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        addView(kicker, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        LinearLayout identity = new LinearLayout(context);
        identity.setGravity(Gravity.CENTER_VERTICAL);
        identity.setBaselineAligned(false);
        TextView avatar = text("", 14, R.color.gs_hero_ink);
        avatar.setGravity(Gravity.CENTER);
        LayoutParams avatarParams = new LayoutParams(dp(40), dp(40));
        avatarParams.setMarginEnd(dp(10));
        identity.addView(avatar, avatarParams);
        RepoAvatarLoader.bind(avatar, repo.fullName(), false);
        LinearLayout names = new LinearLayout(context);
        names.setOrientation(VERTICAL);
        identity.addView(names, new LayoutParams(0, WRAP_CONTENT, 1));
        TextView owner = text(RepoPresentation.owner(repo) + "/", 11, R.color.gs_hero_sub);
        owner.setTypeface(Typeface.MONOSPACE);
        owner.setTextDirection(TEXT_DIRECTION_LTR);
        LayoutParams ownerParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        ownerParams.topMargin = dp(12);
        addView(identity, ownerParams);
        names.addView(owner);
        TextView title = text(RepoPresentation.name(repo), 21, R.color.gs_hero_ink);
        title.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        title.setLetterSpacing(-0.025f);
        title.setTextDirection(TEXT_DIRECTION_LTR);
        names.addView(title, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        String description = or(repo.summary(), context.getString(R.string.repo_no_summary));
        TextView summary = text(description, 12.5f, R.color.gs_hero_sub);
        summary.setMaxLines(getResources().getConfiguration().fontScale > 1.3f ? 1 : 2);
        summary.setLineSpacing(dp(3), 1);
        LayoutParams flexible = new LayoutParams(MATCH_PARENT, 0, 1);
        flexible.topMargin = dp(8);
        addView(summary, flexible);

        View line = new View(context);
        line.setBackgroundColor(0x24FFFFFF);
        addView(line, new LayoutParams(MATCH_PARENT, dp(1)));
        LinearLayout footer = new LinearLayout(context);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setBaselineAligned(false);
        String language = or(repo.language(), context.getString(R.string.repo_no_language));
        String meta = context.getString(R.string.discover_meta, RepoPresentation.stars(repo.stars()), language);
        TextView stats = text(meta, 11.5f, R.color.gs_hero_sub);
        UiStyle.tabular(stats);
        footer.addView(stats, new LayoutParams(0, WRAP_CONTENT, 1));
        compare = button();
        compare.setStrokeWidth(dp(1));
        refreshBasket();
        footer.addView(compare, actionParams());
        MaterialButton detail = button();
        detail.setText(R.string.discover_detail);
        detail.setContentDescription(context.getString(R.string.compare_action, repo.fullName(), detail.getText()));
        detail.setBackgroundTintList(ColorStateList.valueOf(context.getColor(R.color.gs_hero_ink)));
        detail.setTextColor(context.getColor(R.color.gs_hero_obsidian));
        detail.setOnClickListener(v -> RepoDetailActivity.open(context, repo.fullName()));
        footer.addView(detail, actionParams());
        addView(footer, new LayoutParams(MATCH_PARENT, dp(48)));
        setContentDescription(String.join("，", label, metric, description, meta));
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        grid.setBounds(0, 0, w, h);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        grid.draw(canvas);
    }

    void refreshBasket() { RepoPresentation.bindCompare(compare, repo, true); }

    void setFront(boolean active) {
        front = active;
        setImportantForAccessibility(active ? IMPORTANT_FOR_ACCESSIBILITY_YES
                : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        setDescendantFocusability(active ? FOCUS_AFTER_DESCENDANTS : FOCUS_BLOCK_DESCENDANTS);
        setFocusable(active);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        // A peeking slide is one tap target. Never activate one of its covered controls.
        return !front || super.onInterceptTouchEvent(event);
    }

    private TextView text(String value, float size, int color) {
        TextView view = new TextView(getContext());
        view.setText(value);
        view.setTextColor(getContext().getColor(color));
        view.setTextSize(size);
        view.setIncludeFontPadding(false);
        view.setMaxLines(1);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }

    private MaterialButton button() {
        MaterialButton button = new MaterialButton(getContext());
        button.setStateListAnimator(null);
        button.setElevation(0);
        button.setCornerRadius(dp(24));
        button.setInsetTop(dp(10));
        button.setInsetBottom(dp(10));
        button.setMinWidth(dp(48));
        button.setMinHeight(dp(48));
        button.setPaddingRelative(dp(9), 0, dp(9), 0);
        button.setTextSize(12);
        button.setAllCaps(false);
        button.setIncludeFontPadding(false);
        button.setLetterSpacing(0);
        button.setSingleLine(true);
        return button;
    }

    private LayoutParams actionParams() {
        LayoutParams params = new LayoutParams(WRAP_CONTENT, dp(48));
        params.setMarginStart(dp(6));
        return params;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
