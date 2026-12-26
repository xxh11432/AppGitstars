package cn.gitstars.app.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import cn.gitstars.app.R;

/** Transparent overlay. Pass true for a permanently dark hero, even in light mode. */
public final class ObservatoryGridDrawable extends Drawable {
    private final Paint dots = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint accent = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint orbit = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path trace = new Path();
    private final float dp;
    private float[] points = new float[0];
    private int alpha = 255;

    public ObservatoryGridDrawable(Context context) { this(context, false); }

    public ObservatoryGridDrawable(Context context, boolean darkCard) {
        dp = context.getResources().getDisplayMetrics().density;
        dots.setColor(context.getColor(darkCard ? R.color.gs_hero_ink : R.color.gs_ink));
        dots.setStrokeWidth(2 * dp);
        dots.setStrokeCap(Paint.Cap.ROUND);
        accent.setColor(context.getColor(darkCard ? R.color.gs_hero_gold : R.color.gs_gold));
        accent.setStrokeWidth(dp);
        orbit.set(accent);
        orbit.setStyle(Paint.Style.STROKE);
        orbit.setPathEffect(new DashPathEffect(new float[]{3 * dp, 5 * dp}, 0));
        setAlpha(255);
    }

    @Override protected void onBoundsChange(@NonNull Rect bounds) {
        float step = 18 * dp;
        int cols = (int) Math.ceil(bounds.width() / step);
        int rows = (int) Math.ceil(bounds.height() / step);
        points = new float[2 * cols * rows];
        int i = 0;
        for (int x = 0; x < cols; x++) {
            for (int y = 0; y < rows; y++) {
                points[i++] = bounds.left + 2 * dp + x * step;
                points[i++] = bounds.top + 2 * dp + y * step;
            }
        }
        trace.rewind();
        trace.moveTo(bounds.right - 140 * dp, bounds.top + 18 * dp);
        trace.lineTo(bounds.right - 78 * dp, bounds.top + 64 * dp);
        trace.lineTo(bounds.right - 22 * dp, bounds.top + 32 * dp);
    }

    @Override public void draw(@NonNull Canvas canvas) {
        Rect b = getBounds();
        if (b.isEmpty()) return;
        int save = canvas.save();
        canvas.clipRect(b);
        canvas.drawPoints(points, dots);
        float x = b.right - 45 * dp, y = b.top + 48 * dp;
        accent.setStyle(Paint.Style.FILL);
        accent.setAlpha(alpha * 20 / 255);
        canvas.drawCircle(x, y, 88 * dp, accent);
        canvas.drawCircle(x, y, 118 * dp, orbit);
        accent.setStyle(Paint.Style.STROKE);
        accent.setAlpha(alpha * 29 / 255);
        canvas.drawPath(trace, accent);
        accent.setStyle(Paint.Style.FILL);
        accent.setAlpha(alpha * 53 / 255);
        canvas.drawCircle(b.right - 78 * dp, b.top + 64 * dp, 3 * dp, accent);
        canvas.restoreToCount(save);
    }

    @Override public void setAlpha(int alpha) {
        this.alpha = Math.max(0, Math.min(255, alpha));
        dots.setAlpha(this.alpha * 23 / 255);
        orbit.setAlpha(this.alpha * 23 / 255);
        invalidateSelf();
    }

    @Override public int getAlpha() { return alpha; }

    @Override public void setColorFilter(@Nullable ColorFilter filter) {
        dots.setColorFilter(filter);
        accent.setColorFilter(filter);
        orbit.setColorFilter(filter);
        invalidateSelf();
    }

    @Deprecated @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
