package app.pulse.screentime;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;

/**
 * Bar chart: value labels in a left gutter, dashed grid, bars with rounded tops sitting on a
 * solid baseline, an optional goal line, and a value bubble over the selected bar.
 */
final class ChartView extends View {

    interface OnBar {
        /** Finger is sliding across the bars: update text live, no heavy work. */
        void onScrub(int index);

        /** Finger lifted. `scrubbed` is false for a plain tap. */
        void onPick(int index, boolean scrubbed);
    }

    private static final int[] STEPS_MIN = {15, 30, 60, 120, 180, 240, 360, 480, 720, 1440};

    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint base = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubble = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubbleTxt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();
    private final float[] radii = new float[8]; // top corners only; reused so onDraw allocates nothing
    private final float dp;

    private float[] vals = new float[0]; // milliseconds
    private String[] labels = new String[0];
    private int sel = -1, skip = 1;
    private int cOn, cOff, cGrid, cText;
    private OnBar listener;
    private boolean compact;
    private int[] barColors;
    private float goalMin;
    private int goalColor;
    private float anim = 1f;
    private boolean scrubbing;
    private float downX, downY;
    private int scrubIdx = -1;
    private final int slop;
    private Runnable onLongPress;
    private boolean lpFired;
    private final Runnable lpTask = () -> {
        if (scrubbing || onLongPress == null) return;
        lpFired = true;
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        onLongPress.run();
    };

    ChartView(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        float sp11 = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11, c.getResources().getDisplayMetrics());
        txt.setTextSize(sp11);
        bubbleTxt.setTextSize(sp11);
        bubbleTxt.setTextAlign(Paint.Align.CENTER);
        bubbleTxt.setFakeBoldText(true);
        grid.setStrokeWidth(dp);
        grid.setStyle(Paint.Style.STROKE);
        grid.setPathEffect(new DashPathEffect(new float[]{4 * dp, 4 * dp}, 0));
        base.setStrokeWidth(1.5f * dp);
    }

    void setColors(int on, int off, int gridColor, int text) {
        cOn = on;
        cOff = off;
        cGrid = gridColor;
        cText = text;
    }

    /** Compact: no axis, grid or bubble (used on the Home hero card). */
    void setCompact(boolean c) {
        compact = c;
    }

    /** Optional colour per bar. */
    void setBarColors(int[] c) {
        barColors = c;
    }

    /** Dashed horizontal goal line, in minutes (0 = none). */
    void setGoal(float minutes, int color) {
        goalMin = minutes;
        goalColor = color;
    }

    /** Bars grow up from the baseline. */
    void animateIn() {
        anim = 0f;
        ValueAnimator va = ValueAnimator.ofFloat(0f, 1f);
        va.setDuration(450);
        va.setInterpolator(new DecelerateInterpolator());
        va.addUpdateListener(a -> {
            anim = (float) a.getAnimatedValue();
            invalidate();
        });
        va.start();
    }

    void setOnBar(OnBar l) {
        listener = l;
    }

    /** Called when the chart is pressed and held without sliding. */
    void setOnLongPress(Runnable r) {
        onLongPress = r;
    }

    void set(float[] v, String[] l, int selected, int labelSkip) {
        vals = v;
        labels = l;
        sel = selected;
        skip = Math.max(1, labelSkip);
        invalidate();
    }

    private float gutter() {
        return compact ? 0 : 34 * dp;
    }

    @Override
    protected void onDraw(Canvas cv) {
        int n = vals.length;
        if (n == 0) return;
        float w = getWidth(), h = getHeight();
        float left = gutter(), padB = 24 * dp, padT = compact ? 8 * dp : 30 * dp;
        float top = padT, bottom = h - padB, plotW = w - left;

        float maxMin = 0;
        for (float v : vals) maxMin = Math.max(maxMin, v / 60000f);
        if (goalMin > 0 && !compact) maxMin = Math.max(maxMin, goalMin * 1.05f);
        int step = STEPS_MIN[STEPS_MIN.length - 1];
        for (int s : STEPS_MIN) {
            if (maxMin <= s) {
                step = s;
                break;
            }
        }

        txt.setColor(cText);
        if (!compact) {
            grid.setColor(cGrid);
            txt.setTextAlign(Paint.Align.RIGHT);
            for (int g = 1; g <= 2; g++) {
                float y = bottom - (bottom - top) * g / 2f;
                cv.drawLine(left, y, w, y, grid);
                cv.drawText(shortFmt(step * g / 2f), left - 8 * dp, y + 4 * dp, txt);
            }
            base.setColor(cGrid);
            cv.drawLine(left, bottom, w, bottom, base);
            if (goalMin > 0 && goalMin < step) {
                float gy = bottom - (bottom - top) * goalMin / step;
                grid.setColor(goalColor);
                cv.drawLine(left, gy, w, gy, grid);
                txt.setColor(goalColor);
                txt.setTextAlign(Paint.Align.RIGHT);
                cv.drawText("goal", w - 2 * dp, gy - 5 * dp, txt);
                txt.setColor(cText);
            }
        }

        float slot = slotWidth(n, plotW);
        float x0 = left + (plotW - slot * n) / 2f; // few bars sit together in the middle instead of spreading out
        float bw = Math.min(slot * 0.5f, 13 * dp);
        float rad = Math.min(bw / 2f, Ui.BAR_CORNER_PX);
        txt.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < n; i++) {
            float cx = x0 + slot * (i + 0.5f);
            float hh = (bottom - top) * Math.min(1f, vals[i] / 60000f / step) * anim;
            int color = barColors != null && i < barColors.length ? barColors[i] : cOn;
            int drawColor = sel < 0 || sel == i ? color
                    : barColors != null ? Ui.mix(color, cOff, 0.7f) : cOff;
            if (vals[i] > 0) {
                hh = Math.max(hh, rad * 1.2f * anim);
                bar.setColor(drawColor);
                r.set(cx - bw / 2, bottom - hh, cx + bw / 2, bottom);
                path.reset();
                radii[0] = radii[1] = radii[2] = radii[3] = rad;
                path.addRoundRect(r, radii, Path.Direction.CW);
                cv.drawPath(path, bar);

                if (i == sel && !compact && anim >= 1f) drawBubble(cv, cx, bottom - hh, w, vals[i], color);
            }
            if (i % skip == 0 && i < labels.length) {
                txt.setColor(i == sel ? cOn : cText);
                cv.drawText(labels[i], cx, h - 6 * dp, txt);
            }
        }
    }

    private void drawBubble(Canvas cv, float cx, float barTop, float w, float ms, int color) {
        String s = Ui.fmt((long) ms);
        float tw = bubbleTxt.measureText(s);
        float bw = tw + 16 * dp, bh = 22 * dp;
        float x = Math.max(gutter(), Math.min(w - bw, cx - bw / 2));
        float y = Math.max(2 * dp, barTop - bh - 6 * dp);
        bubble.setColor(color);
        r.set(x, y, x + bw, y + bh);
        cv.drawRoundRect(r, 8 * dp, 8 * dp, bubble);
        float lum = (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f;
        bubbleTxt.setColor(lum > 0.6f ? 0xFF1B1B1B : 0xFFFFFFFF);
        cv.drawText(s, x + bw / 2, y + bh / 2 + 4 * dp, bubbleTxt);
    }

    private static String shortFmt(float minutes) {
        if (minutes < 60) return Math.round(minutes) + "m";
        float hrs = minutes / 60f;
        return hrs == (int) hrs ? ((int) hrs) + "h" : String.format(java.util.Locale.getDefault(), "%.1fh", hrs);
    }

    /** Space for one bar: the full width shared out, but never wider than 30dp. */
    private float slotWidth(int n, float plotW) {
        return Math.min(plotW / n, 30 * dp);
    }

    private int indexAt(float x) {
        float plotW = getWidth() - gutter();
        float slot = slotWidth(vals.length, plotW);
        float x0 = gutter() + (plotW - slot * vals.length) / 2f;
        int i = (int) ((x - x0) / slot);
        return Math.max(0, Math.min(vals.length - 1, i));
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (vals.length == 0 || listener == null) return true;
        switch (e.getAction()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                scrubbing = false;
                lpFired = false;
                scrubIdx = -1;
                if (onLongPress != null) postDelayed(lpTask, ViewConfiguration.getLongPressTimeout());
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!scrubbing && Math.abs(e.getX() - downX) > slop
                        && Math.abs(e.getX() - downX) > Math.abs(e.getY() - downY)) {
                    scrubbing = true;
                    removeCallbacks(lpTask);
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                }
                if (scrubbing) {
                    int i = indexAt(e.getX());
                    if (i != scrubIdx) {
                        scrubIdx = i;
                        sel = i;
                        invalidate();
                        listener.onScrub(i);
                    }
                }
                return true;
            case MotionEvent.ACTION_UP:
                removeCallbacks(lpTask);
                if (lpFired) {
                    lpFired = false;
                    return true;
                }
                if (scrubbing) {
                    listener.onPick(scrubIdx >= 0 ? scrubIdx : indexAt(e.getX()), true);
                } else {
                    performClick();
                    listener.onPick(indexAt(e.getX()), false);
                }
                scrubbing = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(lpTask);
                scrubbing = false;
                return true;
            default:
                return true;
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
