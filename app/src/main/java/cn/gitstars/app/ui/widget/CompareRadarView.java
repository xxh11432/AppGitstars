package cn.gitstars.app.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import cn.gitstars.app.R;

/** Five 0–100 axes, clockwise from the top. Scores must be supplied by the caller. */
public final class CompareRadarView extends View {
    private static final String[] LABELS = {"离线能力", "上手成本", "社区活跃", "许可友好", "跨端同步"};
    private static final String EMPTY = "暂无完整的五维对比数据";
    private final Path grid = new Path();
    private final Path outline = new Path();
    private final Path[] polygons = {new Path(), new Path(), new Path(), new Path()};
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix scaleRing = new Matrix();
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint legend = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final int[] colors;
    private final float[] axisX = new float[5], axisY = new float[5];
    private final float[] keyX = new float[4], keyY = new float[4];
    private final String[] keys = new String[4];
    private final float dp;
    private String[] names;
    private int[][] values;
    private float cx, cy, emptyBaseline, markerWidth, legendGap, legendOffset;
    private boolean drawable;

    public CompareRadarView(Context context) { this(context, null); }

    public CompareRadarView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        dp = getResources().getDisplayMetrics().density;
        colors = new int[]{context.getColor(R.color.gs_gold), context.getColor(R.color.gs_ok),
                context.getColor(R.color.gs_link), context.getColor(R.color.gs_err)};
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(dp);
        gridPaint.setColor(context.getColor(R.color.gs_hair));
        outlinePaint.set(gridPaint);
        outlinePaint.setColor(context.getColor(R.color.gs_hair_strong));
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeJoin(Paint.Join.ROUND);
        border.setStrokeWidth(2 * dp);
        text.setColor(context.getColor(R.color.gs_sub));
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setTextAlign(Paint.Align.CENTER);
        legend.setTypeface(Typeface.MONOSPACE);
        legend.setColor(context.getColor(R.color.gs_ink));
        setContentDescription(EMPTY);
    }

    /** One row per name in the order 离线能力、上手成本、社区活跃、许可友好、跨端同步. */
    public void setData(@Nullable String[] repositories, @Nullable int[][] scores) {
        if (!valid(repositories, scores)) {
            names = null;
            values = null;
            setContentDescription(EMPTY);
        } else {
            names = repositories.clone();
            values = new int[names.length][];
            StringBuilder description = new StringBuilder("五维对比，满分 100");
            for (int i = 0; i < names.length; i++) {
                values[i] = scores[i].clone();
                description.append("。").append(names[i]);
                for (int j = 0; j < LABELS.length; j++) {
                    description.append("，").append(LABELS[j]).append(' ').append(values[i][j]);
                }
            }
            setContentDescription(description);
        }
        requestLayout();
        rebuild();
        invalidate();
    }

    static boolean valid(String[] names, int[][] scores) {
        if (names == null || scores == null || scores.length != names.length
                || names.length < 2 || names.length > 4) return false;
        for (int i = 0; i < names.length; i++) {
            if (names[i] == null || names[i].trim().isEmpty()
                    || scores[i] == null || scores[i].length != LABELS.length) return false;
            for (int score : scores[i]) if (score < 0 || score > 100) return false;
        }
        return true;
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = Math.round(264 * dp) + getPaddingLeft() + getPaddingRight();
        int height = Math.round(190 * dp) + getPaddingTop() + getPaddingBottom();
        if (names != null) {
            height += (int) Math.ceil((getResources().getDimension(R.dimen.gs_text_tag) * 1.5f
                    + 6 * dp) * ((names.length + 1) / 2));
        }
        setMeasuredDimension(resolveSize(width, widthSpec), resolveSize(height, heightSpec));
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) { rebuild(); }

    private void rebuild() {
        drawable = false;
        float w = getWidth() - getPaddingLeft() - getPaddingRight();
        float h = getHeight() - getPaddingTop() - getPaddingBottom();
        if (w <= 0 || h <= 0) return;
        cx = getPaddingLeft() + w / 2;
        cy = getPaddingTop() + h / 2;
        float font = getResources().getDimension(R.dimen.gs_text_tag);
        if (names == null) {
            text.setTextSize(Math.min(font, h / 2));
            float width = text.measureText(EMPTY);
            if (width > w) text.setTextSize(text.getTextSize() * w / width);
            emptyBaseline = cy - (text.ascent() + text.descent()) / 2;
            drawable = true;
            return;
        }

        // Reserve two columns for a wrapping legend and measured space around the outer pentagon.
        float size = Math.min(font, Math.min(w / 16, h / 13));
        float gap = Math.min(6 * dp, size / 2);
        text.setTextSize(size);
        legend.setTextSize(size);
        float rowHeight = legend.descent() - legend.ascent() + gap;
        float plotHeight = h - rowHeight * ((names.length + 1) / 2);
        cy = getPaddingTop() + plotHeight / 2;
        float labelWidth = 0;
        for (String label : LABELS) labelWidth = Math.max(labelWidth, text.measureText(label));
        float labelHeight = text.descent() - text.ascent();
        float r = Math.min(w / 2 - labelWidth - 2 * gap, plotHeight / 2 - labelHeight - 2 * gap);
        if (r <= 0) return;
        float offset = -(text.ascent() + text.descent()) / 2;
        grid.rewind();
        outline.rewind();
        for (Path polygon : polygons) polygon.rewind();
        for (int j = 0; j < LABELS.length; j++) {
            double angle = j * Math.PI * 2 / LABELS.length - Math.PI / 2;
            float dx = r * (float) Math.cos(angle), dy = r * (float) Math.sin(angle);
            grid.moveTo(cx, cy);
            grid.lineTo(cx + dx, cy + dy);
            vertex(outline, j, dx, dy);
            axisX[j] = cx + dx;
            axisY[j] = cy + dy + offset;
            if (j == 1 || j == 4) {
                axisX[j] += Math.copySign(labelWidth / 2 + gap, dx);
            } else {
                axisY[j] += Math.copySign(labelHeight / 2 + gap, dy);
                if (j != 0) axisX[j] = cx + Math.copySign(Math.max(Math.abs(dx), labelWidth / 2 + gap), dx);
            }
            for (int i = 0; i < names.length; i++) {
                float scale = values[i][j] / 100f;
                vertex(polygons[i], j, dx * scale, dy * scale);
            }
        }
        outline.close();
        for (int ring = 1; ring <= 2; ring++) {
            scaleRing.setScale(ring / 3f, ring / 3f, cx, cy);
            grid.addPath(outline, scaleRing);
        }
        markerWidth = Math.min(8 * dp, size);
        legendGap = markerWidth + gap;
        legendOffset = -(legend.ascent() + legend.descent()) / 2;
        for (int i = 0; i < names.length; i++) {
            polygons[i].close();
            keyX[i] = getPaddingLeft() + i % 2 * w / 2 + gap;
            keyY[i] = getPaddingTop() + plotHeight + (i / 2 + .5f) * rowHeight;
            keys[i] = TextUtils.ellipsize(names[i], legend, w / 2 - 2 * gap - legendGap,
                    TextUtils.TruncateAt.END).toString();
        }
        drawable = true;
    }

    private void vertex(Path path, int index, float dx, float dy) {
        if (index == 0) path.moveTo(cx + dx, cy + dy);
        else path.lineTo(cx + dx, cy + dy);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!drawable) return;
        if (names == null) {
            canvas.drawText(EMPTY, cx, emptyBaseline, text);
            return;
        }
        canvas.drawPath(grid, gridPaint);
        canvas.drawPath(outline, outlinePaint);
        for (int i = 0; i < names.length; i++) {
            fill.setColor(ColorUtils.setAlphaComponent(colors[i], 41));
            border.setColor(colors[i]);
            canvas.drawPath(polygons[i], fill);
            canvas.drawPath(polygons[i], border);
            float x = keyX[i], y = keyY[i];
            canvas.drawLine(x, y, x + markerWidth, y, border);
            canvas.drawText(keys[i], x + legendGap, y + legendOffset, legend);
        }
        for (int i = 0; i < LABELS.length; i++) canvas.drawText(LABELS[i], axisX[i], axisY[i], text);
    }
}
