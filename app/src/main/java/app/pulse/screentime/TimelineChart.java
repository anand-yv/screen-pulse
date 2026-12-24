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
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;

/**
 * A bar chart you swipe through time: one bar per day / week / month / quarter / year, newest on the right.
 *
 * Index 0 is the newest unit and bigger indexes are older ("back"). The chart shows `visible` bars at once.
 * One slot of the window is "selected"; dragging slides the bars under that slot, so the selected unit
 * changes as you scroll. Tapping a bar moves the selected slot onto it.
 */
final class TimelineChart extends View {

    interface Listener {
        /** The selected unit changed. `settled` is false while the finger or the glide is still moving. */
        void onSelect(int back, int slot, boolean settled);
    }

    private static final int[] STEPS_MIN = {15, 30, 60, 120, 180, 240, 360, 480, 720, 1440, 2880, 4320, 6000,
            12000, 30000, 60000, 120000, 300000, 600000, 1200000};

    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint base = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubble = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubbleTxt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint band = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();
    private final float[] radii = new float[8];
    private final float dp;
    private final int slop;
    private final int minFling;

    private float[] vals = new float[0];   // ms per unit, index = back
    private String[] l1 = new String[0], l2 = new String[0];
    private int[] colors = new int[0];
    private int visible = 7;
    private int selSlot = 6;
    private float wb;                      // "back" of the rightmost slot; fractional while scrolling
    private int cOn, cOff, cGrid, cText, cBand;
    private float goalMin;
    private int goalColor;
    private float anim = 1f;
    private int stepMin = 60;
    private Listener listener;

    private boolean dragging;
    private float downX, downY, lastX;
    private int lastBack = -1;
    private VelocityTracker vt;
    private ValueAnimator glide;

    TimelineChart(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        ViewConfiguration vc = ViewConfiguration.get(c);
        slop = vc.getScaledTouchSlop();
        minFling = vc.getScaledMinimumFlingVelocity();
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

    void setColors(int on, int off, int gridColor, int text, int selectedBand) {
        cOn = on;
        cOff = off;
        cGrid = gridColor;
        cText = text;
        cBand = selectedBand;
    }

    /** Dashed goal line in minutes (0 = none). Only meaningful when one bar is one day. */
    void setGoal(float minutes, int color) {
        goalMin = minutes;
        goalColor = color;
    }

    void setListener(Listener l) {
        listener = l;
    }

    /**
     * @param v        milliseconds per unit, newest first
     * @param visible  bars shown at once
     * @param selSlot  which slot (0 = leftmost) is the selected one
     * @param selBack  which unit is selected to start with
     */
    void setData(float[] v, String[] line1, String[] line2, int[] barColors, int visible, int selSlot, int selBack) {
        vals = v;
        l1 = line1;
        l2 = line2;
        colors = barColors;
        this.visible = Math.max(1, visible);
        this.selSlot = Math.max(0, Math.min(this.visible - 1, selSlot));
        int max = Math.max(0, v.length - 1);
        selBack = Math.max(0, Math.min(max, selBack));
        wb = selBack - (this.visible - 1 - this.selSlot);
        if (wb < 0) { // fewer newer units than the window needs: move the selected slot right so none are missing
            this.selSlot = Math.max(0, Math.min(this.visible - 1, this.visible - 1 - selBack));
            wb = Math.max(0, selBack - (this.visible - 1 - this.selSlot));
        }
        lastBack = selectedBack();
        float mx = 0;
        for (float x : v) mx = Math.max(mx, x / 60000f);
        if (goalMin > 0) mx = Math.max(mx, goalMin * 1.05f);
        stepMin = STEPS_MIN[STEPS_MIN.length - 1];
        for (int s : STEPS_MIN) {
            if (mx <= s) {
                stepMin = s;
                break;
            }
        }
        invalidate();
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

    // ------------------------------------------------------------------ geometry

    private float gutter() {
        return 34 * dp;
    }

    private float slotW() {
        return (getWidth() - gutter()) / visible;
    }

    private int selectedBack() {
        return Math.round(wb) + (visible - 1 - selSlot);
    }

    private float maxWb() {
        return Math.max(0, vals.length - 1 - (visible - 1 - selSlot));
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void onDraw(Canvas cv) {
        if (vals.length == 0) return;
        float w = getWidth(), h = getHeight();
        float left = gutter(), padB = 40 * dp, padT = 30 * dp;
        float top = padT, bottom = h - padB;
        float slot = slotW();

        txt.setColor(cText);
        grid.setColor(cGrid);
        txt.setTextAlign(Paint.Align.RIGHT);
        for (int g = 1; g <= 2; g++) {
            float y = bottom - (bottom - top) * g / 2f;
            cv.drawLine(left, y, w, y, grid);
            cv.drawText(shortFmt(stepMin * g / 2f), left - 8 * dp, y + 4 * dp, txt);
        }
        base.setColor(cGrid);
        cv.drawLine(left, bottom, w, bottom, base);
        if (goalMin > 0 && goalMin < stepMin) {
            float gy = bottom - (bottom - top) * goalMin / stepMin;
            grid.setColor(goalColor);
            cv.drawLine(left, gy, w, gy, grid);
            txt.setColor(goalColor);
            cv.drawText("goal", w - 2 * dp, gy - 5 * dp, txt);
            txt.setColor(cText);
        }

        // The selected slot stays put; the bars slide underneath it.
        r.set(left + slot * selSlot + 2 * dp, top - 6 * dp, left + slot * (selSlot + 1) - 2 * dp, h - 2 * dp);
        band.setColor(cBand);
        cv.drawRoundRect(r, 12 * dp, 12 * dp, band);

        int sel = selectedBack();
        float bw = Math.min(slot * 0.58f, 26 * dp);
        float rad = Math.min(bw / 2f, 8 * dp);
        int from = (int) Math.floor(wb) - 1, to = (int) Math.ceil(wb) + visible;

        cv.save();
        cv.clipRect(left, 0, w, h);
        txt.setTextAlign(Paint.Align.CENTER);
        for (int b = Math.max(0, from); b <= to && b < vals.length; b++) {
            float cx = left + slot * ((visible - 1 - (b - wb)) + 0.5f);
            if (cx < left - slot || cx > w + slot) continue;
            int color = colors != null && b < colors.length ? colors[b] : cOn;
            boolean on = b == sel;
            float v = vals[b];
            float hh = (bottom - top) * Math.min(1f, v / 60000f / stepMin) * anim;
            if (v > 0) {
                hh = Math.max(hh, rad * 1.2f * anim);
                bar.setColor(on ? color : Ui.mix(color, cOff, 0.55f));
                r.set(cx - bw / 2, bottom - hh, cx + bw / 2, bottom);
                path.reset();
                radii[0] = radii[1] = radii[2] = radii[3] = rad;
                path.addRoundRect(r, radii, Path.Direction.CW);
                cv.drawPath(path, bar);
                if (on && anim >= 1f) drawBubble(cv, cx, bottom - hh, w, v, color);
            }
            txt.setColor(on ? cOn : cText);
            txt.setFakeBoldText(on);
            if (l1[b] != null) cv.drawText(l1[b], cx, h - 22 * dp, txt);
            if (l2[b] != null && !l2[b].isEmpty()) cv.drawText(l2[b], cx, h - 8 * dp, txt);
            txt.setFakeBoldText(false);
        }
        cv.restore();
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

    // ------------------------------------------------------------------ touch

    private void notifyIfChanged(boolean settled) {
        int b = Math.max(0, Math.min(vals.length - 1, selectedBack()));
        if (listener == null) return;
        if (settled || b != lastBack) listener.onSelect(b, selSlot, settled);
        lastBack = b;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (vals.length == 0) return true;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (glide != null) glide.cancel();
                downX = lastX = e.getX();
                downY = e.getY();
                dragging = false;
                vt = VelocityTracker.obtain();
                vt.addMovement(e);
                return true;
            case MotionEvent.ACTION_MOVE:
                vt.addMovement(e);
                if (!dragging && Math.abs(e.getX() - downX) > slop
                        && Math.abs(e.getX() - downX) > Math.abs(e.getY() - downY)) {
                    dragging = true;
                    lastX = e.getX();
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                }
                if (dragging) {
                    wb = Math.max(0, Math.min(maxWb(), wb + (e.getX() - lastX) / slotW()));
                    lastX = e.getX();
                    invalidate();
                    notifyIfChanged(false);
                }
                return true;
            case MotionEvent.ACTION_UP:
                vt.addMovement(e);
                if (dragging) {
                    vt.computeCurrentVelocity(1000);
                    float vx = vt.getXVelocity();
                    float extra = Math.abs(vx) > minFling ? vx / slotW() * 0.18f : 0f;
                    settleTo(Math.round(Math.max(0, Math.min(maxWb(), wb + extra))));
                } else {
                    performClick();
                    tap(e.getX());
                }
                recycle();
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (dragging) settleTo(Math.round(wb));
                recycle();
                return true;
            default:
                return true;
        }
    }

    private void recycle() {
        if (vt != null) {
            vt.recycle();
            vt = null;
        }
        dragging = false;
    }

    private void tap(float x) {
        int j = (int) Math.floor((x - gutter()) / slotW());
        if (j < 0 || j >= visible) return;
        int back = Math.round(wb) + (visible - 1 - j);
        if (back < 0 || back >= vals.length) return;
        selSlot = j;
        invalidate();
        lastBack = back;
        if (listener != null) listener.onSelect(back, selSlot, true);
    }

    /** Glide the bars to a whole unit, then report the selection as settled. */
    private void settleTo(float target) {
        if (glide != null) glide.cancel();
        glide = ValueAnimator.ofFloat(wb, target);
        glide.setDuration(Math.min(380, 120 + (long) (Math.abs(target - wb) * 60)));
        glide.setInterpolator(new DecelerateInterpolator());
        glide.addUpdateListener(a -> {
            wb = (float) a.getAnimatedValue();
            invalidate();
            notifyIfChanged(false);
        });
        glide.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(android.animation.Animator a) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(android.animation.Animator a) {
                if (cancelled) return;
                wb = target;
                invalidate();
                notifyIfChanged(true);
            }
        });
        glide.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (glide != null) glide.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
