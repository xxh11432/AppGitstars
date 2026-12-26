package cn.gitstars.app.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import cn.gitstars.app.R;

/** Weekly strip or week-by-day matrix, oldest week first. Only supplied observations are drawn. */
public final class CommitHeatmapView extends View {
    private static final String EMPTY = "暂无提交活跃度数据";
    private static final int DAYS = 7;
    private final Paint cell = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint caption = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int[] colors;
    private final float dp;
    private int[] levels;
    private int columns, rows;
    private float[] boxes;
    private float radius, centerX, baseline;

    public CommitHeatmapView(Context context) { this(context, null); }

    public CommitHeatmapView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        dp = getResources().getDisplayMetrics().density;
        int ok = context.getColor(R.color.gs_ok);
        colors = new int[]{context.getColor(R.color.gs_subtle), ColorUtils.setAlphaComponent(ok, 56),
                ColorUtils.setAlphaComponent(ok, 112), ColorUtils.setAlphaComponent(ok, 173), ok};
        caption.setColor(context.getColor(R.color.gs_sub));
        caption.setTextAlign(Paint.Align.CENTER);
        clearData();
    }

    /** One intensity per week, 0–4. Negative values represent missing weeks. */
    public void setData(@Nullable int[] weekly) {
        bind(weekly == null ? null : weekly.clone(), 1);
    }

    /** Each column contains seven daily intensities (0–4). Null or short weeks leave gaps. */
    public void setData(@Nullable int[][] weeks) {
        if (weeks == null || weeks.length == 0) {
            clearData();
            return;
        }
        int[] daily = new int[weeks.length * DAYS];
        for (int i = 0; i < daily.length; i++) {
            int[] week = weeks[i / DAYS];
            int day = i % DAYS;
            daily[i] = week == null || day >= week.length ? -1 : week[day];
        }
        bind(daily, DAYS);
    }

    public void clearData() { bind(null, DAYS); }

    private void bind(@Nullable int[] data, int rowCount) {
        int observed = 0, active = 0;
        if (data != null) {
            for (int level : data) {
                if (level >= 0) observed++;
                if (level > 0) active++;
            }
        }
        levels = observed == 0 ? null : data;
        rows = levels == null ? DAYS : rowCount;
        columns = levels == null ? 12 : levels.length / rows;
        String unit = rows == 1 ? "周" : "天";
        setContentDescription(levels == null ? EMPTY : "提交活跃度，已记录 " + observed + unit
                + "，其中 " + active + unit + "有提交");
        requestLayout();
        rebuild();
        invalidate();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = Math.round(264 * dp) + getPaddingLeft() + getPaddingRight();
        int height = Math.round((rows == 1 ? 20 : 88) * dp) + getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(resolveSize(width, widthSpec), resolveSize(height, heightSpec));
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) { rebuild(); }

    private void rebuild() {
        float width = getWidth() - getPaddingLeft() - getPaddingRight();
        float height = getHeight() - getPaddingTop() - getPaddingBottom();
        boxes = null;
        if (width <= 0 || height <= 0) return;
        float gap = Math.min(3 * dp, Math.min(width / columns, height / rows) / 4);
        float dx = (width + gap) / columns, dy = (height + gap) / rows;
        radius = Math.min(2.5f * dp, (Math.min(dx, dy) - gap) / 3);
        centerX = getPaddingLeft() + width / 2;
        float centerY = getPaddingTop() + height / 2;
        caption.setTextSize(Math.min(getResources().getDimension(R.dimen.gs_text_meta), height * .75f));
        if (caption.measureText(EMPTY) > width) {
            caption.setTextSize(caption.getTextSize() * width / caption.measureText(EMPTY));
        }
        baseline = centerY - (caption.ascent() + caption.descent()) / 2;
        boxes = new float[columns * rows * 4];
        for (int i = 0; i < columns * rows; i++) {
            float left = getPaddingLeft() + (i / rows) * dx;
            float top = getPaddingTop() + (i % rows) * dy;
            boxes[4 * i] = left;
            boxes[4 * i + 1] = top;
            boxes[4 * i + 2] = left + dx - gap;
            boxes[4 * i + 3] = top + dy - gap;
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (boxes == null) return;
        for (int p = 0; p < boxes.length; p += 4) {
            int level = levels == null ? 0 : levels[p / 4];
            if (level < 0) continue;
            cell.setColor(colors[Math.min(4, level)]);
            if (levels == null) cell.setAlpha(95);
            canvas.drawRoundRect(boxes[p], boxes[p + 1], boxes[p + 2], boxes[p + 3], radius, radius, cell);
        }
        if (levels == null) canvas.drawText(EMPTY, centerX, baseline, caption);
    }
}
