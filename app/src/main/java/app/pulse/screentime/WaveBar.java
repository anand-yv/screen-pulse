package app.pulse.screentime;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Material-style wavy progress bar: a wave for the filled part, a straight track with an end dot for the rest. */
@android.annotation.SuppressLint("ViewConstructor") // only ever created from code
final class WaveBar extends View {

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float dp;
    private final float frac;
    private final int color, track;

    WaveBar(Context c, float fraction, int fillColor, int trackColor) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        frac = Math.max(0.03f, Math.min(1f, fraction));
        color = fillColor;
        track = trackColor;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override
    protected void onDraw(Canvas c) {
        float stroke = 3.5f * dp, amp = 1.3f * dp, wave = 26 * dp;
        float pad = stroke / 2f, w = getWidth() - 2 * pad, cy = getHeight() / 2f;
        float endX = pad + w * frac;

        p.setStrokeWidth(stroke);
        if (frac < 1f) {
            float from = Math.min(getWidth() - pad, endX + 5 * dp);
            p.setColor(track);
            c.drawLine(from, cy, getWidth() - pad, cy, p);
        }
        p.setColor(color);
        path.reset();
        path.moveTo(pad, cy);
        for (float x = pad; x <= endX; x += dp) {
            path.lineTo(x, cy + amp * (float) Math.sin((x - pad) / wave * 2 * Math.PI));
        }
        c.drawPath(path, p);
    }
}
