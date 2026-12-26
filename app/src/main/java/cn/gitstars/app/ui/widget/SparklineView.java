package cn.gitstars.app.ui.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.ColorInt;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import cn.gitstars.app.R;

/** A small time series with optional date offsets. All geometry is cached outside onDraw. */
public final class SparklineView extends View {
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint guide = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path guides = new Path();
    private final Path line = new Path();
    private final Path area = new Path();
    private float[] values;
    private float[] offsets;
    private boolean filled;
    private boolean axes;
    private final float dp;
    private float endX;
    private float endY;

    public SparklineView(Context context) { this(context, null); }

    public SparklineView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        dp = getResources().getDisplayMetrics().density;
        guide.setColor(context.getColor(R.color.gs_hair));
        guide.setStyle(Paint.Style.STROKE);
        guide.setStrokeWidth(dp);
        guide.setPathEffect(new DashPathEffect(new float[]{3 * dp, 3 * dp}, 0));
    }

    /**
     * Supply real trend points in chronological order. Null, empty or invalid data clears
     * the chart. For a lone star count pass one sample for a subtle rule, or hide the view.
     */
    public void setData(@Nullable float[] points, @ColorInt int strokeColor, boolean fill) {
        setData(points, strokeColor, fill, false);
    }

    public void setData(@Nullable float[] points, @ColorInt int strokeColor, boolean fill, boolean showAxes) {
        offsets = null;
        update(points, strokeColor, fill, showAxes);
    }

    public void setDatedData(float[] points, float[] days, @ColorInt int strokeColor) {
        offsets = days.clone();
        update(points, strokeColor, true, true);
    }

    private void update(float[] points, int strokeColor, boolean fill, boolean showAxes) {
        values = points == null ? null : points.clone();
        stroke.setColor(strokeColor);
        axes = showAxes;
        stroke.setStrokeWidth((axes ? 2.2f : 1.9f) * dp);
        filled = fill;
        rebuild();
        invalidate();
        animate().cancel();
        if (values != null && values.length > 1 && !line.isEmpty()
                && ValueAnimator.areAnimatorsEnabled() && isShown()) {
            setAlpha(0.4f);
            animate().alpha(1f).setDuration(180).start();
        } else {
            setAlpha(1f);
        }
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        rebuild();
    }

    private void rebuild() {
        line.rewind();
        area.rewind();
        guides.rewind();
        if (values == null || values.length == 0) return;
        float pad = (axes ? 6 : 3) * dp;
        float left = getPaddingLeft() + pad;
        float top = getPaddingTop() + pad;
        float bottom = getHeight() - getPaddingBottom() - pad;
        endX = getWidth() - getPaddingRight() - pad;
        if (endX <= left || bottom <= top) return;

        float min = values[0], max = min;
        for (float v : values) {
            if (!Float.isFinite(v)) return;
            min = Math.min(min, v);
            max = Math.max(max, v);
        }
        if (axes && values.length > 1) {
            for (int i = 0; i < 3; i++) {
                float y = top + i * (bottom - top) / 2;
                guides.moveTo(left, y);
                guides.lineTo(endX, y);
            }
        }
        if (min == max) {
            endY = (top + bottom) / 2;
            line.moveTo(left, endY);
            line.lineTo(endX, endY);
            if (values.length == 1) return;
        } else {
            double span = (double) max - min;
            for (int i = 0; i < values.length; i++) {
                float fraction = offsets == null ? (float) i / (values.length - 1)
                        : offsets[i] / offsets[offsets.length - 1];
                float x = left + (endX - left) * fraction;
                endY = bottom - (float) (((double) values[i] - min) / span) * (bottom - top);
                if (i == 0) line.moveTo(x, endY);
                else line.lineTo(x, endY);
            }
        }
        if (filled) {
            area.set(line);
            area.lineTo(endX, bottom + pad);
            area.lineTo(left, bottom + pad);
            area.close();
            int color = stroke.getColor();
            shade.setShader(new LinearGradient(0, top, 0, bottom + pad,
                    ColorUtils.setAlphaComponent(color, stroke.getAlpha() / 5),
                    ColorUtils.setAlphaComponent(color, 0), Shader.TileMode.CLAMP));
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (line.isEmpty()) return;
        if (!guides.isEmpty()) canvas.drawPath(guides, guide);
        if (!area.isEmpty()) canvas.drawPath(area, shade);
        if (values.length == 1) {
            int alpha = stroke.getAlpha();
            stroke.setAlpha(alpha / 3);
            canvas.drawPath(line, stroke);
            stroke.setAlpha(alpha);
        } else {
            canvas.drawPath(line, stroke);
            stroke.setStyle(Paint.Style.FILL);
            canvas.drawCircle(endX, endY, (axes ? 3.6f : 2.4f) * dp, stroke);
            stroke.setStyle(Paint.Style.STROKE);
        }
    }
}
