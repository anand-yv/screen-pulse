package app.pulse.screentime;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/**
 * Donut chart: even gaps between slices, draws in on first show, and a tap on a slice
 * pops it out and shows its name and value in the middle. Tap the same slice again to reset.
 */
final class PieView extends View {

    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint t1 = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint t2 = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final float[] geo = new float[4]; // reused by onDraw
    private final float dp;

    private float[] vals = new float[0];
    private int[] colors = new int[0];
    private String[] names, shown;
    private int emptyColor, sel = -1;
    private String line1 = "", line2 = "";
    private float grow = 1f;
    private boolean played, rounded;

    PieView(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeCap(Paint.Cap.BUTT);
        t1.setTextAlign(Paint.Align.CENTER);
        t1.setFakeBoldText(true);
        t1.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 26, c.getResources().getDisplayMetrics()));
        t2.setTextAlign(Paint.Align.CENTER);
        t2.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13, c.getResources().getDisplayMetrics()));
    }

    void set(float[] values, int[] sliceColors, int empty, String main, String sub, int mainColor, int subColor) {
        vals = values;
        colors = sliceColors;
        emptyColor = empty;
        line1 = main;
        line2 = sub;
        t1.setColor(mainColor);
        t2.setColor(subColor);
        if (!played) {
            played = true;
            grow = 0f;
            ValueAnimator va = ValueAnimator.ofFloat(0f, 1f);
            va.setDuration(700);
            va.setInterpolator(new DecelerateInterpolator());
            va.addUpdateListener(a -> {
                grow = (float) a.getAnimatedValue();
                invalidate();
            });
            va.start();
        }
        invalidate();
    }

    /** Material look: thinner ring with rounded slice ends. */
    void setRounded(boolean r) {
        rounded = r;
        arc.setStrokeCap(r ? Paint.Cap.ROUND : Paint.Cap.BUTT);
        invalidate();
    }

    /** Names and value texts per slice, used for the tap-to-select readout. */
    void setLabels(String[] sliceNames, String[] sliceValues) {
        names = sliceNames;
        shown = sliceValues;
    }

    private float geometry(float[] out) {
        float size = Math.min(getWidth(), getHeight());
        float stroke = size * (rounded ? 0.105f : 0.15f);
        float r = size / 2f - stroke / 2f - 8 * dp;
        out[0] = getWidth() / 2f;
        out[1] = getHeight() / 2f;
        out[2] = r;
        out[3] = stroke;
        return r;
    }

    @Override
    protected void onDraw(Canvas cv) {
        final float[] g = geo;
        float r = geometry(g);
        float cx = g[0], cy = g[1], stroke = g[3];
        box.set(cx - r, cy - r, cx + r, cy + r);

        arc.setStrokeWidth(stroke);
        arc.setColor(emptyColor);
        arc.setAlpha(70);
        cv.drawArc(box, 0, 360, false, arc);
        arc.setAlpha(255);

        float total = 0;
        for (float v : vals) total += v;
        if (total > 0) {
            // A thin, constant gap between slices (in pixels, so it looks even on every slice).
            float gap = vals.length < 2 ? 0f
                    : (float) Math.toDegrees(((rounded ? stroke + 3 * dp : 3 * dp)) / r);
            float start = -90;
            for (int i = 0; i < vals.length; i++) {
                float sweep = 360f * vals[i] / total;
                if (sweep <= 0) continue;
                float body = Math.max(0.1f, sweep - gap) * grow;
                arc.setColor(colors[i]);
                arc.setStrokeWidth(i == sel ? stroke + 8 * dp : stroke);
                cv.drawArc(box, start + gap / 2f, body, false, arc);
                start += sweep;
            }
        }
        String a = sel >= 0 && shown != null ? shown[sel] : line1;
        String b = sel >= 0 && names != null ? names[sel] : line2;
        if (b.length() > 16) b = b.substring(0, 15) + "…";
        cv.drawText(a, cx, cy + 2 * dp, t1);
        cv.drawText(b, cx, cy + 22 * dp, t2);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_UP && names != null) {
            float[] g = new float[4];
            float r = geometry(g);
            float dx = e.getX() - g[0], dy = e.getY() - g[1];
            double dist = Math.hypot(dx, dy);
            int hit = -1;
            if (dist >= r - g[3] && dist <= r + g[3]) {
                double ang = Math.toDegrees(Math.atan2(dy, dx)) + 90;
                if (ang < 0) ang += 360;
                float total = 0;
                for (float v : vals) total += v;
                float acc = 0;
                for (int i = 0; i < vals.length && total > 0; i++) {
                    acc += 360f * vals[i] / total;
                    if (ang <= acc) {
                        hit = i;
                        break;
                    }
                }
            }
            sel = hit == sel ? -1 : hit;
            performClick();
            invalidate();
        }
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
