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
    private final Paint goalP = new Paint(Paint.ANTI_ALIAS_FLAG);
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
        goalP.setStrokeWidth(1.5f * dp);
        goalP.setStyle(Paint.Style.STROKE);
        goalP.setPathEffect(new DashPathEffect(new float[]{5 * dp, 4 * dp}, 0));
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
        return compact ? 0 : 35 * dp;
    }

    @Override
    protected void onDraw(Canvas cv) {
        int n = vals.length;
        if (n == 0) return;
        float w = getWidth(), h = getHeight();
        float left = gutter(), padB = 24 * dp, padT = compact ? 22 * dp : 30 * dp;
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
            grid.setColor(Ui.alpha(cText, 45));
            txt.setTextAlign(Paint.Align.RIGHT);
            float goalY0 = goalMin > 0 && goalMin < step ? bottom - (bottom - top) * goalMin / step : -1;
            for (int g = 1; g <= 2; g++) {
                float y = bottom - (bottom - top) * g / 2f;
                cv.drawLine(left, y, w, y, grid);
                if (goalY0 < 0 || Math.abs(y - goalY0) > 14 * dp) cv.drawText(shortFmt(step * g / 2f), left - 5 * dp, y - 4 * dp, txt);
            }
            base.setColor(Ui.alpha(cText, 45));
            cv.drawLine(left, bottom, w, bottom, base);
        } else {
            // Home card: the same faint solid lines as the Insights charts, without labels.
            grid.setColor(Ui.alpha(cText, 40));
            for (int g = 1; g <= 2; g++) {
                float y = bottom - (bottom - top) * g / 2f;
                cv.drawLine(0, y, w, y, grid);
            }
            base.setColor(Ui.alpha(cText, 40));
            cv.drawLine(0, bottom, w, bottom, base);
        }

        float slot = plotW / n;
        float x0 = left;
        float bw = Math.min(slot * 0.5f, (compact ? 22 : 13) * dp);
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

                if (i == sel && anim >= 1f) drawBubble(cv, cx, bottom - hh, w, vals[i], color);
            }
            if (i % skip == 0 && i < labels.length) {
                txt.setColor(i == sel ? cOn : cText);
                cv.drawText(labels[i], cx, h - 6 * dp, txt);
            }
        }
        if (goalMin > 0 && !compact && goalMin < step) {
            float gy = bottom - (bottom - top) * goalMin / step;
            goalP.setColor(goalColor);
            cv.drawLine(left, gy, w, gy, goalP);
            txt.setColor(goalColor);
            txt.setTextAlign(Paint.Align.RIGHT);
            cv.drawText("goal", left - 5 * dp, gy - 4 * dp, txt);
            txt.setColor(cText);
        }
    }

    /** The selected bar's value as plain text just above it (no pill). */
    private void drawBubble(Canvas cv, float cx, float barTop, float w, float ms, int color) {
        String s = Ui.fmt((long) ms);
        float tw = bubbleTxt.measureText(s);
        float x = Math.max(tw / 2 + 2 * dp, Math.min(w - tw / 2 - 2 * dp, cx));
        float y = Math.max(13 * dp, barTop - 6 * dp);
        bubbleTxt.setColor(color);
        cv.drawText(s, x, y, bubbleTxt);
    }

    private static String shortFmt(float minutes) {
        if (minutes < 60) return Math.round(minutes) + "m";
        float hrs = minutes / 60f;
        return hrs == (int) hrs ? ((int) hrs) + "h" : String.format(java.util.Locale.getDefault(), "%.1fh", hrs);
    }

    private int indexAt(float x) {
        float slot = (getWidth() - gutter()) / vals.length;
        int i = (int) ((x - gutter()) / slot);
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
