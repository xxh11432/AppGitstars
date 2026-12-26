package cn.gitstars.app.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.ColorInt;
import androidx.annotation.Nullable;

import cn.gitstars.app.R;

/** Static 0–100 score or mastery percentage. A missing score is never rendered as zero. */
public final class ScoreRingView extends View {
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds = new RectF();
    private String label;
    private float sweep, baseline;

    public ScoreRingView(Context context) { this(context, null); }

    public ScoreRingView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        track.setColor(context.getColor(R.color.gs_subtle_2));
        track.setStyle(Paint.Style.STROKE);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeCap(Paint.Cap.ROUND);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        text.setFontFeatureSettings("tnum");
        setColor(context.getColor(R.color.gs_ok));
        setScore(null);
    }

    public void setColor(@ColorInt int color) {
        arc.setColor(color);
        text.setColor(color);
        invalidate();
    }

    public void setScore(@Nullable Integer score) {
        boolean valid = score != null && score >= 0 && score <= 100;
        label = valid ? score.toString() : "—";
        sweep = valid ? 360f * score / 100 : 0;
        setContentDescription(valid ? "评分 " + label + "，满分 100" : "暂无评分");
        invalidate();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int size = getResources().getDimensionPixelSize(R.dimen.gs_touch_min);
        setMeasuredDimension(resolveSize(size + getPaddingLeft() + getPaddingRight(), widthSpec),
                resolveSize(size + getPaddingTop() + getPaddingBottom(), heightSpec));
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        float width = w - getPaddingLeft() - getPaddingRight();
        float height = h - getPaddingTop() - getPaddingBottom();
        float size = Math.max(0, Math.min(width, height));
        float cx = getPaddingLeft() + width / 2, cy = getPaddingTop() + height / 2;
        float r = size * .4f;
        bounds.set(cx - r, cy - r, cx + r, cy + r);
        track.setStrokeWidth(size * .08f);
        arc.setStrokeWidth(size * .08f);
        text.setTextSize(size * 11.5f / 40);
        baseline = cy - (text.ascent() + text.descent()) / 2;
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bounds.isEmpty()) return;
        canvas.drawOval(bounds, track);
        if (sweep > 0) canvas.drawArc(bounds, -90, sweep, false, arc);
        canvas.drawText(label, bounds.centerX(), baseline, text);
    }
}
