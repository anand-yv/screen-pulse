package app.pulse.screentime;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Map;
import java.util.function.IntConsumer;

/** Colours, preferences and small view-building helpers shared by every screen. */
final class Ui {

    static final String PREFS = "prefs";
    static final String K_THEME = "theme";      // 0 system, 1 light, 2 dark
    static final String K_ACCENT = "accent";
    static final String K_WEEK = "week";        // 0 Monday, 1 Sunday
    static final String K_GOAL = "goal";        // index into GOALS_H
    static final String K_VIEW = "appsview";    // 0 list, 1 pie
    static final String K_SYNCED = "synced";    // last sync time, millis
    static final int[] GOALS_H = {2, 3, 4, 6};
    static final String[] GOAL_NAMES = {"2h", "3h", "4h", "6h", "Custom"};
    static final String K_GOALMIN = "goalmin";  // custom goal, minutes
    static final String K_DASH = "insightsrange"; // range Insights opens on (0 Day, 1 Week, 2 Month); default Day
    static final String K_PIE = "piestyle";     // 0 classic, 1 material (rounded)
    static final String K_BAR = "barstyle";     // 0 line, 1 wavy
    /** Corner radius of chart bars, in pixels. Every chart reads this one value. */
    static final float BAR_CORNER_PX = 12f;

    static final String K_HERO = "herorange";   // period on the Home card: 0 today, 1 week, 2 month, 3 quarter, 4 year, 5 custom
    static final String K_TOP = "toprange";     // Home "Most used" period: 0 today, 1 week, 2 month, 3 year
    static final String K_HEROA = "heroa";      // custom period start (yyyymmdd)
    static final String K_HEROB = "herob";      // custom period end
    static final String K_HOME = "homeorder";   // Home sections, comma-separated ids in display order
    static final String K_HOMEOFF = "homehidden"; // Home section ids that are hidden, comma-separated

    /** GitHub-style five-step scale: light green, green, amber, orange, red. */
    static final int[] LEVELS = {0xFFA5D6A7, 0xFF43A047, 0xFFFFC107, 0xFFFB8C00, 0xFFE53935};

    /** Distinct slice colours for pies and rankings. */
    static final int[] RANK = {0xFF4285F4, 0xFFEA4335, 0xFF34A853, 0xFFFB8C00, 0xFF8E24AA,
            0xFF00ACC1, 0xFFE91E63, 0xFFFDD835, 0xFF6D4C41, 0xFF5E35B1, 0xFF7CB342, 0xFF546E7A};

    static final int[][] ACCENTS = {
            {0xFF006B5F, 0xFF53DBC9}, // teal
            {0xFF2F5DA8, 0xFFA8C8FF}, // blue
            {0xFF6750A4, 0xFFCFBCFF}, // purple
            {0xFFB05A00, 0xFFFFB77A}, // orange
            {0xFFB0295B, 0xFFFFB1C8}, // rose
            {0xFF2E7D32, 0xFF8FDB8F}, // green
    };

    final Activity act;
    final SharedPreferences sp;
    final float density;
    final boolean night;
    final int bg, card, text, text2, primary, onPrimary, chip, track;
    final int good, warn, bad; // semantic: green / orange / red

    private final Map<String, Drawable> icons = new HashMap<>();
    private final Map<String, String> names = new HashMap<>();

    Ui(Activity a) {
        act = a;
        sp = a.getSharedPreferences(PREFS, 0);
        density = a.getResources().getDisplayMetrics().density;
        night = (a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        bg = a.getColor(R.color.bg);
        card = a.getColor(R.color.card);
        text = a.getColor(R.color.text);
        text2 = a.getColor(R.color.text2);
        track = a.getColor(R.color.track);
        int i = Math.min(Math.max(sp.getInt(K_ACCENT, 0), 0), ACCENTS.length - 1);
        primary = ACCENTS[i][night ? 1 : 0];
        onPrimary = lum(primary) > 0.45f ? 0xFF10201D : 0xFFFFFFFF;
        chip = mix(bg, primary, night ? 0.30f : 0.20f);
        good = night ? 0xFF81C784 : 0xFF2E7D32;
        warn = night ? 0xFFFFB74D : 0xFFE65100;
        bad = night ? 0xFFEF9A9A : 0xFFC62828;
    }

    // ------------------------------------------------------------ views

    /** Previous / next chevron: a drawn arrow in a plain 40dp touch area, no circle. */
    View chevron(boolean right, boolean enabled, Runnable r) {
        return chevron(right, enabled, r, text, alpha(text2, 70));
    }

    /** Chevron with explicit colours, for use on the accent-coloured cards. */
    View chevron(boolean right, boolean enabled, Runnable r, int onColor, int offColor) {
        final int color = enabled ? onColor : offColor;
        final float d = density;
        View v = new View(act) {
            private final Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path path = new Path();

            @Override
            protected void onDraw(Canvas c) {
                pt.setStyle(Paint.Style.STROKE);
                pt.setStrokeWidth(2.6f * d);
                pt.setStrokeCap(Paint.Cap.ROUND);
                pt.setStrokeJoin(Paint.Join.ROUND);
                pt.setColor(color);
                float cx = getWidth() / 2f, cy = getHeight() / 2f, h = 7 * d, w = 4 * d;
                path.reset();
                if (right) {
                    path.moveTo(cx - w, cy - h);
                    path.lineTo(cx + w, cy);
                    path.lineTo(cx - w, cy + h);
                } else {
                    path.moveTo(cx + w, cy - h);
                    path.lineTo(cx - w, cy);
                    path.lineTo(cx + w, cy + h);
                }
                c.drawPath(path, pt);
            }
        };
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        if (enabled && r != null) v.setOnClickListener(x -> r.run());
        return v;
    }

    int dp(float v) {
        return Math.round(v * density);
    }

    TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(act);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setIncludeFontPadding(false);
        return t;
    }

    GradientDrawable rect(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusDp * density);
        return g;
    }

    LinearLayout vbox() {
        LinearLayout l = new LinearLayout(act);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout hbox() {
        LinearLayout l = new LinearLayout(act);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    LinearLayout card() {
        LinearLayout l = vbox();
        l.setBackground(rect(card, 28));
        return l;
    }

    LinearLayout.LayoutParams lp(int w, int h, float weight, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h, weight);
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    ImageView vec(int res, int color, int sizeDp) {
        ImageView v = new ImageView(act);
        Drawable d = act.getDrawable(res).mutate();
        d.setTint(color);
        v.setImageDrawable(d);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return v;
    }

    /** A row of pill buttons; used for ranges and for settings choices. */
    View chips(String[] labels, int selected, IntConsumer onPick) {
        LinearLayout row = hbox();
        for (int i = 0; i < labels.length; i++) {
            final int k = i;
            boolean on = i == selected;
            TextView c = text(labels[i], labels.length > 5 ? 12 : 13, on ? text : text2, on);
            c.setGravity(Gravity.CENTER);
            GradientDrawable g = rect(on ? chip : 0, 18);
            if (!on) g.setStroke(dp(1), track);
            c.setBackground(g);
            c.setLayoutParams(lp(0, dp(36), 1f, i == 0 ? 0 : 3, 0, i == labels.length - 1 ? 0 : 3, 0));
            c.setOnClickListener(v -> onPick.accept(k));
            row.addView(c);
        }
        return row;
    }

    /** Thin progress bar made of two weighted views. */
    boolean wavy() {
        return sp.getInt(K_BAR, 0) == 1;
    }

    View bar(float frac, int color, int heightDp) {
        if (wavy()) {
            View w = new WaveBar(act, frac, color, track);
            w.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(14)));
            return w;
        }
        frac = Math.max(0.03f, Math.min(1f, frac));
        LinearLayout b = new LinearLayout(act);
        b.setBackground(rect(track, 4));
        View fill = new View(act);
        fill.setBackground(rect(color, 4));
        b.addView(fill, new LinearLayout.LayoutParams(0, -1, frac));
        b.addView(new View(act), new LinearLayout.LayoutParams(0, -1, 1f - frac));
        b.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(heightDp)));
        return b;
    }

    // ------------------------------------------------------------ app info

    String label(String pkg) {
        String n = names.get(pkg);
        if (n == null) {
            try {
                PackageManager pm = act.getPackageManager();
                n = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
            } catch (PackageManager.NameNotFoundException e) {
                n = AppCache.name(act, pkg); // uninstalled: use the name saved while it was installed
                if (n == null) n = pkg.substring(pkg.lastIndexOf('.') + 1);
            }
            names.put(pkg, n);
        }
        return n;
    }

    Drawable icon(String pkg) {
        Drawable d = icons.get(pkg);
        if (d == null) {
            try {
                d = act.getPackageManager().getApplicationIcon(pkg);
            } catch (PackageManager.NameNotFoundException e) {
                d = AppCache.icon(act, pkg);
                if (d == null) d = act.getPackageManager().getDefaultActivityIcon();
            }
            icons.put(pkg, d);
        }
        return d;
    }

    /** Slice / rank colour, lightened a little in dark mode. */
    int rank(int i) {
        int c = RANK[i % RANK.length];
        return night ? mix(c, 0xFFFFFFFF, 0.18f) : c;
    }

    /** Display name of the current goal, e.g. "4h" or "2h 30m". */
    String goalName() {
        int i = sp.getInt(K_GOAL, 2);
        return i >= GOALS_H.length ? fmt(goalMs()) : GOAL_NAMES[Math.max(0, i)];
    }

    long goalMs() {
        int i = sp.getInt(K_GOAL, 2);
        if (i == GOALS_H.length) return Math.max(15, sp.getInt(K_GOALMIN, 180)) * 60000L;
        i = Math.min(Math.max(i, 0), GOALS_H.length - 1);
        return GOALS_H[i] * 3600000L;
    }

    /** 0 = nothing, 1..5 = low..high, judged against `scale` (a day's goal, or an app's own peak). */
    static int level(long ms, long scale) {
        if (ms <= 0 || scale <= 0) return 0;
        double f = ms / (double) scale;
        return f <= 0.25 ? 1 : f <= 0.5 ? 2 : f <= 0.75 ? 3 : f <= 1.0 ? 4 : 5;
    }

    int levelColor(long ms, long scale) {
        int l = level(ms, scale);
        return l == 0 ? track : LEVELS[l - 1];
    }

    /** Green under half the goal, orange up to the goal, red beyond it. */
    int statusColor(long msPerDay) {
        double f = msPerDay / (double) goalMs();
        return f <= 0.5 ? good : f <= 1.0 ? warn : bad;
    }

    static String fmtBytes(long b) {
        double mb = b / 1048576.0;
        if (b < 1024 * 1024) return Math.round(b / 1024.0) + " KB";
        if (mb < 10) return String.format(java.util.Locale.US, "%.1f MB", mb);
        if (mb < 1024) return Math.round(mb) + " MB";
        return String.format(java.util.Locale.US, "%.1f GB", mb / 1024);
    }

    // ------------------------------------------------------------ misc

    static String fmt(long ms) {
        long m = ms / 60000;
        if (m < 1) return ms > 0 ? "<1m" : "0m";
        if (m < 60) return m + "m";
        return (m / 60) + "h " + (m % 60) + "m";
    }

    static int alpha(int color, int a) {
        return (color & 0x00FFFFFF) | (a << 24);
    }

    static int mix(int from, int to, float t) {
        return Color.rgb(
                Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * t),
                Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * t),
                Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t));
    }

    private static float lum(int c) {
        return (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f;
    }
}
