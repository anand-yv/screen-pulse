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
 * The Insights bar chart: one bar per day / week / month / quarter / year, newest on the right.
 *
 * Index 0 is the newest unit and bigger indexes are older ("back"). `visible` bars are on screen at once. Slide a
 * finger across them to select bar after bar (like the Home chart); keep the finger near the left or right edge
 * and the window pages to older or newer units. Tap a bar to select it.
 */
final class TimelineChart extends View {

    interface Listener {
        /** The selected unit changed. `settled` is false while the finger is still down. */
        void onSelect(int back, int slot, boolean settled);
    }

    private static final int[] NICE_MIN = {10, 15, 30, 60, 120, 180, 240, 300, 360, 480, 600, 720, 900, 1200,
            1800, 2400, 3000, 3600, 4800, 6000, 12000, 15000, 18000, 24000, 30000, 36000, 48000,
            60000, 90000, 120000, 180000, 240000, 300000, 600000, 1200000};
    private static final long EDGE_MS = 320;

    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint base = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubble = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubbleTxt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();
    private final float[] radii = new float[8];
    private final float dp;
    private final int slop;

    private float[] vals = new float[0];   // ms per unit, index = back
    private String[] l1 = new String[0], l2 = new String[0];
    private int[] colors = new int[0];
    private int visible = 7;
    private int wb;                        // "back" of the rightmost slot
    private int selBack;                   // selected unit
    private int cOn, cOff, cGrid, cText;
    private float goalMin;
    private int goalColor;
    private float anim = 1f;
    private Listener listener;

    private boolean scrubbing;
    private float downX, downY, curX;
    private int edgeDir;                   // +1 = page to older (finger at the left edge), -1 = newer, 0 = none
    private final Runnable edgeTask = new Runnable() {
        @Override
        public void run() {
            if (edgeDir == 0 || !scrubbing) return;
            int nw = wb + edgeDir;
            if (nw < 0 || nw > maxWb()) {
                edgeDir = 0;
                return;
            }
            wb = nw;
            selectAt(curX, false);
            postDelayed(this, EDGE_MS);
        }
    };

    TimelineChart(Context c) {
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
     * @param selSlot  which slot (0 = leftmost) the selected unit sits in to start with
     * @param selBack  which unit is selected to start with
     */
    void setData(float[] v, String[] line1, String[] line2, int[] barColors, int visible, int selSlot, int selBack) {
        vals = v;
        l1 = line1;
        l2 = line2;
        colors = barColors;
        this.visible = Math.max(1, visible);
        this.selBack = Math.max(0, Math.min(Math.max(0, v.length - 1), selBack));
        selSlot = Math.max(0, Math.min(this.visible - 1, selSlot));
        wb = Math.max(0, Math.min(maxWb(), this.selBack - (this.visible - 1 - selSlot)));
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
        return 44 * dp; // room for labels like "1200h" on the Year view
    }

    private float slotW() {
        return (getWidth() - gutter()) / visible;
    }

    private int maxWb() {
        return Math.max(0, vals.length - visible);
    }

    private int slotOf(int back) {
        return visible - 1 - (back - wb);
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void onDraw(Canvas cv) {
        if (vals.length == 0) return;
        float w = getWidth(), h = getHeight();
        float left = gutter(), padB = 38 * dp, padT = 28 * dp;
        float top = padT, bottom = h - padB;
        float slot = slotW();

        // The axis follows the bars on screen, with a finer step than the old halves.
        float maxMin = 0;
        for (int b = wb; b < wb + visible && b < vals.length; b++) maxMin = Math.max(maxMin, vals[b] / 60000f);
        if (goalMin > 0) maxMin = Math.max(maxMin, goalMin * 1.05f);
        int step = NICE_MIN[NICE_MIN.length - 1];
        for (int s : NICE_MIN) {
            if (maxMin <= s * 4f) {
                step = s;
                break;
            }
        }
        int lines = Math.max(2, Math.min(4, (int) Math.ceil(maxMin / step - 0.0001)));
        float topMin = step * lines;

        txt.setColor(cText);
        grid.setColor(cGrid);
        txt.setTextAlign(Paint.Align.RIGHT);
        for (int g = 1; g <= lines; g++) {
            float y = bottom - (bottom - top) * g / (float) lines;
            cv.drawLine(left, y, w, y, grid);
            cv.drawText(shortFmt(step * g), left - 8 * dp, y + 4 * dp, txt);
        }
        base.setColor(cGrid);
        cv.drawLine(left, bottom, w, bottom, base);
        final float goalY = goalMin > 0 && goalMin < topMin ? bottom - (bottom - top) * goalMin / topMin : -1;

        float bw = Math.min(slot * 0.5f, 13 * dp);
        float rad = Math.min(bw / 2f, Ui.BAR_CORNER_PX);
        txt.setTextAlign(Paint.Align.CENTER);
        for (int j = 0; j < visible; j++) {
            int b = wb + visible - 1 - j;
            if (b >= vals.length) continue;
            float cx = left + slot * (j + 0.5f);
            int color = colors != null && b < colors.length ? colors[b] : cOn;
            boolean on = b == selBack;
            float v = vals[b];
            if (v > 0) {
                float hh = (bottom - top) * Math.min(1f, v / 60000f / topMin) * anim;
                hh = Math.max(hh, rad * 1.2f * anim);
                bar.setColor(on ? color : Ui.mix(color, cOff, 0.7f));
                r.set(cx - bw / 2, bottom - hh, cx + bw / 2, bottom);
                path.reset();
                radii[0] = radii[1] = radii[2] = radii[3] = rad;
                path.addRoundRect(r, radii, Path.Direction.CW);
                cv.drawPath(path, bar);
                if (on && anim >= 1f) drawBubble(cv, cx, bottom - hh, w, v, color);
            }
            txt.setColor(on ? cOn : cText);
            txt.setFakeBoldText(on);
            if (l1[b] != null) cv.drawText(l1[b], cx, h - 21 * dp, txt);
            if (l2[b] != null && !l2[b].isEmpty()) cv.drawText(l2[b], cx, h - 7 * dp, txt);
            txt.setFakeBoldText(false);
        }
        // The goal line is drawn last so it stays in front of the bars; its label sits in the left margin.
        if (goalY >= 0) {
            grid.setColor(goalColor);
            cv.drawLine(left, goalY, w, goalY, grid);
            txt.setColor(goalColor);
            txt.setTextAlign(Paint.Align.RIGHT);
            cv.drawText("goal", left - 8 * dp, goalY + 4 * dp, txt);
            txt.setColor(cText);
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

    // ------------------------------------------------------------------ touch

    /** Select the bar under x (clamped to the bars that exist). */
    private void selectAt(float x, boolean settled) {
        int j = (int) Math.floor((x - gutter()) / slotW());
        j = Math.max(0, Math.min(visible - 1, j));
        int back = Math.max(0, Math.min(vals.length - 1, wb + visible - 1 - j));
        boolean changed = back != selBack;
        selBack = back;
        invalidate();
        if (listener != null && (changed || settled)) listener.onSelect(back, slotOf(back), settled);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (vals.length == 0) return true;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = curX = e.getX();
                downY = e.getY();
                scrubbing = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                curX = e.getX();
                if (!scrubbing && Math.abs(curX - downX) > slop && Math.abs(curX - downX) > Math.abs(e.getY() - downY)) {
                    scrubbing = true;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                }
                if (scrubbing) {
                    selectAt(curX, false);
                    float edge = slotW() * 0.55f;
                    int dir = curX < gutter() + edge ? 1 : curX > getWidth() - edge ? -1 : 0;
                    if (dir != edgeDir) {
                        edgeDir = dir;
                        removeCallbacks(edgeTask);
                        if (dir != 0) postDelayed(edgeTask, EDGE_MS);
                    }
                }
                return true;
            case MotionEvent.ACTION_UP:
                removeCallbacks(edgeTask);
                edgeDir = 0;
                if (!scrubbing) performClick();
                selectAt(e.getX(), true);
                scrubbing = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(edgeTask);
                edgeDir = 0;
                scrubbing = false;
                if (listener != null) listener.onSelect(selBack, slotOf(selBack), true);
                return true;
            default:
                return true;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(edgeTask);
        super.onDetachedFromWindow();
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
