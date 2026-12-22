package app.pulse.screentime;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;

/**
 * GitHub-style calendar grid: one box per day, one column per week, day number inside.
 * Cells are stored column by column (7 per column).
 */
final class HeatView extends View {

    interface OnCell {
        void onCell(int index);
    }

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final float dp;

    private int cols;
    private int[] dayNum = new int[0];   // day of month, 0 = no box
    private int[] colors = new int[0];
    private String[] colLabels = new String[0];
    private String[] rowLabels = new String[7];
    private int hi = -1, sel = -1, ringColor, selColor;
    private float cell, gap, left, top;
    private OnCell listener;

    HeatView(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        gap = 3 * dp;
        left = 34 * dp;
        top = 20 * dp;
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(2.2f * dp);
        txt.setTextAlign(Paint.Align.CENTER);
        label.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 10, c.getResources().getDisplayMetrics()));
    }

    void set(int columns, int[] days, int[] cellColors, String[] colNames, String[] rowNames,
             float cellDp, int highlight, int highlightColor, int selectColor, int labelColor) {
        cols = columns;
        dayNum = days;
        colors = cellColors;
        colLabels = colNames;
        rowLabels = rowNames;
        cell = cellDp * dp;
        hi = highlight;
        ringColor = highlightColor;
        selColor = selectColor;
        label.setColor(labelColor);
        txt.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, cellDp < 26 ? 8.5f : 11,
                getResources().getDisplayMetrics()));
        requestLayout();
        invalidate();
    }

    void setOnCell(OnCell l) {
        listener = l;
    }

    void select(int index) {
        sel = index;
        invalidate();
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        setMeasuredDimension((int) (left + cols * (cell + gap)), (int) (top + 7 * (cell + gap)));
    }

    @Override
    protected void onDraw(Canvas cv) {
        label.setTextAlign(Paint.Align.LEFT);
        for (int c = 0; c < cols && c < colLabels.length; c++) {
            if (colLabels[c] != null) cv.drawText(colLabels[c], left + c * (cell + gap), top - 7 * dp, label);
        }
        for (int row = 0; row < 7; row++) {
            if (rowLabels[row] != null) {
                cv.drawText(rowLabels[row], 0, top + row * (cell + gap) + cell / 2 + 4 * dp, label);
            }
        }
        for (int c = 0; c < cols; c++) {
            for (int row = 0; row < 7; row++) {
                int i = c * 7 + row;
                if (i >= dayNum.length || dayNum[i] == 0) continue;
                float x = left + c * (cell + gap), y = top + row * (cell + gap);
                r.set(x, y, x + cell, y + cell);
                fill.setColor(colors[i]);
                cv.drawRoundRect(r, 6 * dp, 6 * dp, fill);
                txt.setColor(readable(colors[i]));
                txt.setFakeBoldText(i == hi);
                cv.drawText(String.valueOf(dayNum[i]), x + cell / 2, y + cell / 2 + txt.getTextSize() * 0.35f, txt);
                if (i == hi || i == sel) {
                    ring.setColor(i == sel ? selColor : ringColor);
                    r.inset(-1 * dp, -1 * dp);
                    cv.drawRoundRect(r, 7 * dp, 7 * dp, ring);
                }
            }
        }
    }

    /** Dark text on light boxes, white on dark ones. */
    private static int readable(int c) {
        float l = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f;
        return l > 0.6f ? 0xFF1B1B1B : 0xFFFFFFFF;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_UP && listener != null) {
            int c = (int) ((e.getX() - left) / (cell + gap));
            int row = (int) ((e.getY() - top) / (cell + gap));
            int i = c * 7 + row;
            if (c >= 0 && c < cols && row >= 0 && row < 7 && i < dayNum.length && dayNum[i] != 0) {
                performClick();
                listener.onCell(i);
            }
        }
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
