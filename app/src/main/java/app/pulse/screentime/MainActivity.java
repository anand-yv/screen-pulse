package app.pulse.screentime;

import android.app.Activity;
import android.app.AppOpsManager;
import android.app.usage.StorageStats;
import android.app.usage.StorageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Path;
import android.text.InputType;
import android.widget.EditText;
import android.content.res.Configuration;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Process;
import android.os.UserHandle;
import android.os.storage.StorageManager;
import android.provider.Settings;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import app.pulse.screentime.Periods.Period;

public class MainActivity extends Activity {

    private static final int UNSET = -2;
    private static final int HOME = 0, DASH = 1, SETTINGS = 2;

    /** Range / offset / selected-bar state for one chart (the dashboard has one, app detail another). */
    private static final class St {
        int range = Periods.WEEK, offset = 0, sel = UNSET, slot = UNSET;
        int customA = Periods.keyDaysAgo(13), customB = Periods.keyDaysAgo(0);
        Period p;
    }

    private Ui ui;
    private Store store;
    private ScrollView scroll;
    private LinearLayout body, nav;
    private int tab = HOME;
    private String lastAnimKey = "";
    private int rowValuePx;             // shared width of the right-hand value column in app rows
    private int heatYearOff = 0;        // Activity grid: 0 = this year, 1 = last year, ...
    private String detailPkg;
    private int detailColor;
    private final St dash = new St();
    private final St det = new St();
    private boolean syncing;

    // ---------------------------------------------------------------- lifecycle

    /** Lets the in-app Light/Dark/System setting override the phone's theme. */
    @Override
    protected void attachBaseContext(Context base) {
        int t = base.getSharedPreferences(Ui.PREFS, 0).getInt(Ui.K_THEME, 0);
        if (t != 0) {
            Configuration c = new Configuration(base.getResources().getConfiguration());
            c.uiMode = (c.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                    | (t == 2 ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
            base = base.createConfigurationContext(c);
        }
        super.attachBaseContext(base);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (b != null) tab = b.getInt("tab", HOME);
        ui = new Ui(this);
        store = new Store(this);
        dash.range = Math.min(2, ui.sp.getInt(Ui.K_DASH, Periods.DAY));
        // The Home card and the Most used list always start on Today; changing them lasts until the app is closed.
        ui.sp.edit().remove(Ui.K_HERO).remove(Ui.K_TOP).apply();

        LinearLayout root = ui.vbox();
        root.setBackgroundColor(ui.bg);

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        body = ui.vbox();
        body.setPadding(ui.dp(16), ui.dp(20), ui.dp(16), ui.dp(24));
        scroll.addView(body, new ViewGroup.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        nav = ui.hbox();
        nav.setBackgroundColor(ui.card);
        nav.setPadding(ui.dp(8), ui.dp(10), ui.dp(8), ui.dp(10));
        root.addView(nav, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", tab);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render(false);
        if (hasAccess()) {
            SyncJob.schedule(this);
            syncNow(false);
        }
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (detailPkg != null) {
            detailPkg = null;
            render(false);
        } else if (tab != HOME) {
            tab = HOME;
            render(true);
        } else {
            super.onBackPressed();
        }
    }

    @SuppressWarnings("deprecation")
    private boolean hasAccess() {
        AppOpsManager a = (AppOpsManager) getSystemService(APP_OPS_SERVICE);
        return a.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(),
                getPackageName()) == AppOpsManager.MODE_ALLOWED;
    }

    private void syncNow(boolean toast) {
        if (syncing) return;
        syncing = true;
        new Thread(() -> {
            try {
                Collector.sync(getApplicationContext());
            } catch (RuntimeException ignored) {
            }
            runOnUiThread(() -> {
                syncing = false;
                if (toast) Toast.makeText(this, "Synced", Toast.LENGTH_SHORT).show();
                render(false);
            });
        }).start();
    }

    // ---------------------------------------------------------------- shell

    private void render(boolean toTop) {
        body.removeAllViews();
        if (!hasAccess() && detailPkg == null && tab != SETTINGS) {
            body.addView(permissionScreen());
        } else if (detailPkg != null) {
            body.addView(detailScreen());
        } else if (tab == HOME) {
            body.addView(homeScreen());
        } else if (tab == DASH) {
            body.addView(dashScreen());
        } else {
            body.addView(settingsScreen());
        }
        buildNav();
        if (toTop) scroll.post(() -> scroll.scrollTo(0, 0));
    }

    private void buildNav() {
        nav.removeAllViews();
        int[] icons = {R.drawable.ic_home, R.drawable.ic_dash, R.drawable.ic_settings};
        String[] names = {"Home", "Insights", "Settings"};
        int active = detailPkg != null ? DASH : tab;
        for (int i = 0; i < 3; i++) {
            final int k = i;
            boolean on = i == active;
            LinearLayout item = ui.vbox();
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            FrameLayout pill = new FrameLayout(this);
            pill.setBackground(ui.rect(on ? ui.chip : 0, 16));
            ImageView ic = ui.vec(icons[i], on ? ui.primary : ui.text2, 24);
            pill.addView(ic, new FrameLayout.LayoutParams(ui.dp(24), ui.dp(24), Gravity.CENTER));
            item.addView(pill, new LinearLayout.LayoutParams(ui.dp(64), ui.dp(32)));
            TextView t = ui.text(names[i], 12, on ? ui.text : ui.text2, on);
            t.setPadding(0, ui.dp(4), 0, 0);
            t.setGravity(Gravity.CENTER_HORIZONTAL);
            item.addView(t, new LinearLayout.LayoutParams(-1, -2));
            item.setOnClickListener(v -> {
                tab = k;
                detailPkg = null;
                render(true);
            });
            nav.addView(item, new LinearLayout.LayoutParams(0, -2, 1f));
        }
    }

    private void openDetail(String pkg, int color) {
        detailPkg = pkg;
        detailColor = color;
        det.range = Math.min(2, ui.sp.getInt(Ui.K_DASH, Periods.DAY));
        det.offset = 0;
        det.sel = UNSET;
        det.slot = UNSET;
        render(true);
    }

    private boolean sunday() {
        return ui.sp.getInt(Ui.K_WEEK, 0) == 1;
    }

    private int viewMode() {
        return ui.sp.getInt(Ui.K_VIEW, 0);
    }

    // ---------------------------------------------------------------- HOME

    private static final String[] HOME_NAMES = {"Screen time card", "This week & month", "Most used apps", "Activity calendar"};
    private static final String[] HOME_SUBS = {"Today's total, change and 7-day chart", "Week and month totals",
            "Top apps for today, week, month or year", "Year calendar of your busiest days"};
    private static final int[] HOME_DEFAULT = {0, 1, 2, 3};
    private static final String[] HERO_CHIP = {"Today", "Week", "Month", "Quarter", "Year", "Custom"};
    private static final String[] HERO_WORD = {"today", "this week", "this month", "this quarter", "this year"};

    /** Section ids in the order the user chose; always a full set of every id. */
    private int[] homeOrder() {
        int[] out = new int[HOME_NAMES.length];
        boolean[] seen = new boolean[HOME_NAMES.length];
        int n = 0;
        for (String part : ui.sp.getString(Ui.K_HOME, "").split(",")) {
            try {
                int id = Integer.parseInt(part.trim());
                if (id >= 0 && id < out.length && !seen[id]) {
                    seen[id] = true;
                    out[n++] = id;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        for (int id = 0; id < out.length; id++) if (!seen[id]) out[n++] = id;
        return out;
    }

    /** Indexed by section id. */
    private boolean[] homeShown() {
        boolean[] on = new boolean[HOME_NAMES.length];
        java.util.Arrays.fill(on, true);
        for (String part : ui.sp.getString(Ui.K_HOMEOFF, "").split(",")) {
            try {
                int id = Integer.parseInt(part.trim());
                if (id >= 0 && id < on.length) on[id] = false;
            } catch (NumberFormatException ignored) {
            }
        }
        return on;
    }

    private void customizeHome() {
        Sheet.arrange(ui, "Customize Home",
                "Hold ≡ and drag a card to move it. Use the switch to show or hide it.",
                HOME_NAMES, HOME_SUBS, homeOrder(), homeShown(), HOME_DEFAULT, (order, shown) -> {
                    StringBuilder o = new StringBuilder(), off = new StringBuilder();
                    for (int id : order) o.append(o.length() == 0 ? "" : ",").append(id);
                    for (int id = 0; id < shown.length; id++) if (!shown[id]) off.append(off.length() == 0 ? "" : ",").append(id);
                    ui.sp.edit().putString(Ui.K_HOME, o.toString()).putString(Ui.K_HOMEOFF, off.toString()).apply();
                    render(false);
                });
    }

    private View homeScreen() {
        LinearLayout l = ui.vbox();
        Calendar now = Calendar.getInstance();
        int h = now.get(Calendar.HOUR_OF_DAY);
        String greet = h < 12 ? "Good morning" : h < 17 ? "Good afternoon" : "Good evening";
        l.addView(ui.text(greet, 15, ui.text2, false));
        TextView date = ui.text(new SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(now.getTime()),
                26, ui.text, true);
        date.setPadding(0, ui.dp(4), 0, ui.dp(16));
        l.addView(date);

        boolean[] shown = homeShown();
        boolean first = true;
        for (int id : homeOrder()) {
            if (!shown[id]) continue;
            View v = id == 0 ? heroSection() : id == 1 ? tilesSection() : id == 2 ? topTodaySection()
                    : activitySection(null, false, 12);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = first ? 0 : ui.dp(12);
            l.addView(v, lp);
            first = false;
        }

        TextView cust = ui.text("✎  Customize Home", 13, ui.text2, true);
        cust.setGravity(Gravity.CENTER);
        cust.setMinHeight(ui.dp(44));
        cust.setOnClickListener(v -> customizeHome());
        l.addView(cust, ui.lp(-1, -2, 0, 0, 14, 0, 0));
        return l;
    }

    /** Period the Home card shows, picked from a list; "Custom range" opens the date picker. */
    /** "18 – 24 Dec", or with the year when the dates cross years. */
    private String dateSpan(int a, int b) {
        Calendar x = Periods.fromKey(a), y = Periods.fromKey(b);
        boolean sameYear = x.get(Calendar.YEAR) == y.get(Calendar.YEAR);
        boolean now = y.get(Calendar.YEAR) == Calendar.getInstance().get(Calendar.YEAR);
        Locale loc = Locale.getDefault();
        String left = new SimpleDateFormat(sameYear ? "d MMM" : "d MMM yyyy", loc).format(x.getTime());
        String right = new SimpleDateFormat(sameYear && now ? "d MMM" : "d MMM yyyy", loc).format(y.getTime());
        return a == b ? right : left + " – " + right;
    }

    private void chooseHeroPeriod(View anchor) {
        String[] names = {"Today", "This week", "This month", "This quarter", "This year", "Custom range…"};
        Sheet.dropdown(ui, anchor, names, ui.sp.getInt(Ui.K_HERO, 0), i -> {
            if (i == Periods.CUSTOM) {
                Sheet.range(ui, sunday(), ui.sp.getInt(Ui.K_HEROA, Periods.keyDaysAgo(29)),
                        ui.sp.getInt(Ui.K_HEROB, Periods.keyDaysAgo(0)), Periods.keyDaysAgo(0), (a, b) -> {
                            ui.sp.edit().putInt(Ui.K_HERO, Periods.CUSTOM).putInt(Ui.K_HEROA, a)
                                    .putInt(Ui.K_HEROB, b).apply();
                            render(false);
                        });
            } else {
                ui.sp.edit().putInt(Ui.K_HERO, i).apply();
                render(false);
            }
        });
    }

    /**
     * The accent-coloured card. Shows today by default (with the last 7 days as bars); press and hold, or tap the
     * chip, to show this week / month / quarter / year or any date range instead.
     */
    private View heroSection() {
        int mode = ui.sp.getInt(Ui.K_HERO, 0);
        if (mode < 0 || mode > Periods.CUSTOM) mode = 0;
        final int m = mode;
        final Period hp = m == 0 ? Periods.build(Periods.DAY, 0, sunday())
                : m == Periods.CUSTOM ? Periods.buildCustom(ui.sp.getInt(Ui.K_HEROA, Periods.keyDaysAgo(29)),
                        ui.sp.getInt(Ui.K_HEROB, Periods.keyDaysAgo(0)))
                : Periods.build(m, 0, sunday());
        final float[] hv = Periods.values(hp, store.dayTotals(null, hp.chartMin, hp.chartMax));

        LinearLayout hero = ui.vbox();
        hero.setBackground(ui.rect(ui.primary, 32));
        hero.setPadding(ui.dp(22), ui.dp(16), ui.dp(22), ui.dp(14));
        final View[] chipRef = new View[1];
        hero.setOnLongClickListener(v -> {
            hero.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            chooseHeroPeriod(chipRef[0]);
            return true;
        });

        LinearLayout top = ui.hbox();
        top.setGravity(Gravity.CENTER_VERTICAL);
        final TextView heroLabel = ui.text("", 14, Ui.alpha(ui.onPrimary, 200), false);
        top.addView(heroLabel, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView chip = ui.text(HERO_CHIP[m] + "  ▾", 12.5f, ui.onPrimary, true);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(ui.dp(12), 0, ui.dp(12), 0);
        chip.setBackground(ui.rect(Ui.alpha(ui.onPrimary, 46), 15));
        chipRef[0] = chip;
        chip.setOnClickListener(v -> chooseHeroPeriod(chip));
        top.addView(chip, new LinearLayout.LayoutParams(-2, ui.dp(30)));
        hero.addView(top);

        final TextView big = ui.text("", 52, ui.onPrimary, false);
        big.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        big.setPadding(0, ui.dp(4), 0, ui.dp(2));
        hero.addView(big);

        final LinearLayout pills = ui.hbox();
        pills.setPadding(0, ui.dp(8), 0, 0);
        hero.addView(pills);

        // Which dates the bars below cover, so "Today" also says where its data starts and ends.
        int capA = m == 0 ? hp.chartMin : hp.startKey, capB = Math.min(m == 0 ? hp.chartMax : hp.endKey, Periods.keyDaysAgo(0));
        TextView cap = ui.text(dateSpan(capA, capB), 12, Ui.alpha(ui.onPrimary, 190), true);
        cap.setPadding(0, ui.dp(10), 0, 0);
        hero.addView(cap);

        final ChartView cv = new ChartView(this);
        cv.setColors(ui.onPrimary, Ui.alpha(ui.onPrimary, 90), 0, Ui.alpha(ui.onPrimary, 200));
        cv.setLayoutParams(ui.lp(-1, ui.dp(150), 0, 0, 12, 0, 0));
        cv.setGoal(ui.goalMs() / 60000f, Ui.alpha(ui.onPrimary, 235));
        if (m == 0) {
            String[] nums = new String[hp.n];
            for (int i = 0; i < hp.n; i++) nums[i] = String.valueOf(Periods.fromKey(hp.bs[i]).get(Calendar.DAY_OF_MONTH));
            cv.setLabels2(nums);
        }
        String key = "home" + m;
        if (!key.equals(lastAnimKey)) cv.animateIn();
        lastAnimKey = key;
        cv.setOnLongPress(() -> chooseHeroPeriod(chipRef[0]));

        final int[] selected = {m == 0 ? hp.defSel : -1};
        final Runnable show = () -> {
            int i = selected[0];
            long t, prev, perDay;
            String label, prevWord;
            if (m == 0) {
                int k = hp.bs[i];
                t = store.total(null, k, k);
                int pk = Periods.keyAdd(k, -1);
                prev = store.total(null, pk, pk);
                perDay = t;
                label = i == hp.defSel ? "Screen time today" : hp.bf[i];
                prevWord = i == hp.defSel ? "yesterday" : "the day before";
            } else if (i < 0) {
                t = store.total(null, hp.startKey, hp.endKey);
                int days = store.daysWithData(null, hp.startKey, hp.endKey);
                perDay = days > 0 ? t / days : t;
                if (m == Periods.CUSTOM) {
                    int len = (int) Math.round((Periods.fromKey(hp.endKey).getTimeInMillis()
                            - Periods.fromKey(hp.startKey).getTimeInMillis()) / 86400000.0) + 1;
                    prev = store.total(null, Periods.keyAdd(hp.startKey, -len), Periods.keyAdd(hp.startKey, -1));
                    prevWord = "previous " + len + " days";
                    label = "Screen time · " + hp.label;
                } else {
                    Periods.Unit pu = Periods.unit(m, 1, sunday());
                    prev = store.total(null, pu.startKey, pu.endKey);
                    prevWord = Periods.previousWord(m);
                    label = "Screen time " + HERO_WORD[m];
                }
            } else {
                t = (long) hv[i];
                int days = store.daysWithData(null, hp.bs[i], hp.be[i]);
                perDay = days > 0 ? t / days : t;
                prev = i > 0 ? (long) hv[i - 1] : 0;
                prevWord = hp.barDays == 1 ? "the day before" : hp.barDays == 7 ? "previous week" : "previous month";
                label = hp.bf[i];
            }
            heroLabel.setText(label);
            big.setText(Ui.fmt(t));
            heroPills(pills, t, prev, prevWord, perDay);
            cv.set(hv, hp.bl, selected[0], hp.skip);
        };
        show.run();
        cv.setOnBar(new ChartView.OnBar() {
            @Override
            public void onScrub(int i) {
                selected[0] = i;
                show.run();
            }

            @Override
            public void onPick(int i, boolean scrubbed) {
                // In the period views, tapping the selected bar again goes back to the whole period.
                selected[0] = (m != 0 && !scrubbed && i == selected[0]) ? -1 : i;
                show.run();
            }
        });
        hero.addView(cv);
        TextView hint = ui.text(m == 0 ? "Tap or slide across the bars · hold to change period"
                : "Tap a bar · hold the card to change period", 11.5f, Ui.alpha(ui.onPrimary, 170), false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, ui.dp(2), 0, 0);
        hero.addView(hint, new LinearLayout.LayoutParams(-1, -2));
        return hero;
    }

    /** Week / month totals side by side. */
    private View tilesSection() {
        Period w = Periods.build(Periods.WEEK, 0, sunday());
        Period m = Periods.build(Periods.MONTH, 0, sunday());
        LinearLayout tiles = ui.hbox();
        tiles.addView(tile("This week", w.startKey, w.endKey, null), ui.lp(0, -2, 1f, 0, 0, 6, 0));
        tiles.addView(tile("This month", m.startKey, m.endKey, null), ui.lp(0, -2, 1f, 6, 0, 0, 0));
        return tiles;
    }

    private static final String[] TOP_CHIPS = {"Today", "Week", "Month", "Year"};
    private static final String[] TOP_NAMES = {"Today", "This week", "This month", "This year"};
    private static final int[] TOP_RANGE = {Periods.DAY, Periods.WEEK, Periods.MONTH, Periods.YEAR};

    /** The most-used apps for today / this week / this month / this year, with a link to Insights. */
    private View topTodaySection() {
        final int pick = Math.max(0, Math.min(TOP_RANGE.length - 1, ui.sp.getInt(Ui.K_TOP, 0)));
        Period tp = Periods.build(TOP_RANGE[pick], 0, sunday());
        int tk = Periods.keyDaysAgo(0);
        int ta = pick == 0 ? tk : tp.startKey, tb = pick == 0 ? tk : Math.min(tp.endKey, tk);
        LinearLayout box = ui.vbox();
        LinearLayout head = ui.hbox();
        head.setPadding(ui.dp(4), ui.dp(10), ui.dp(4), ui.dp(8));
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(ui.text("Most used", 18, ui.text, true));
        TextView sel = ui.text(TOP_CHIPS[pick] + "  ▾", 13, ui.text, true);
        sel.setGravity(Gravity.CENTER);
        sel.setPadding(ui.dp(12), 0, ui.dp(12), 0);
        sel.setBackground(ui.rect(ui.chip, 15));
        sel.setOnClickListener(v -> Sheet.dropdown(ui, sel, TOP_NAMES, pick, i -> {
            ui.sp.edit().putInt(Ui.K_TOP, i).apply();
            render(false);
        }));
        head.addView(sel, ui.lp(-2, ui.dp(30), 0, 10, 0, 0, 0));
        head.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView all = ui.text("See all", 14, ui.primary, true);
        all.setPadding(ui.dp(8), ui.dp(4), ui.dp(4), ui.dp(4));
        all.setOnClickListener(v -> {
            tab = DASH;
            dash.range = TOP_RANGE[pick];
            dash.offset = 0;
            dash.sel = UNSET;
            dash.slot = UNSET;
            render(true);
        });
        head.addView(all);
        box.addView(head);

        List<Object[]> apps = store.apps(ta, tb, 4);
        LinearLayout card = ui.card();
        card.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(4));
        if (apps.isEmpty()) {
            TextView t = ui.text(pick == 0 ? "Nothing recorded yet today." : "Nothing recorded yet.", 14, ui.text2, false);
            t.setPadding(0, ui.dp(14), 0, ui.dp(14));
            card.addView(t);
        } else {
            long top = (Long) apps.get(0)[1];
            String[] vals = new String[apps.size()];
            for (int k = 0; k < vals.length; k++) vals[k] = Ui.fmt((Long) apps.get(k)[1]);
            rowValuePx = widest(vals, 14);
            int i = 0;
            for (Object[] o : apps) {
                long ms = (Long) o[1];
                card.addView(appRow((String) o[0], Ui.fmt(ms), ms / (float) top, 0, ui.rank(i++)));
            }
        }
        box.addView(card);
        return box;
    }

    /**
     * The change against the previous period and the Low / Moderate / Over goal level. `perDay` is the average day
     * the level is judged on (the total itself for a single day). A muted pill stands in when there is nothing
     * to compare with, so the card keeps its height.
     */
    private void heroPills(LinearLayout pills, long t, long prev, String prevWord, long perDay) {
        pills.removeAllViews();
        pills.addView(prev > 0 ? pill(compare(t, prev, prevWord), t <= prev ? ui.good : ui.bad)
                : pill("No data for " + prevWord, ui.text2), ui.lp(-2, -2, 0, 0, 0, 8, 0));
        double f = perDay / (double) ui.goalMs();
        String lvl = f <= 0.5 ? "Low" : f <= 1 ? "Moderate" : "Over goal";
        pills.addView(pill("● " + lvl, ui.statusColor(perDay)));
    }

    private View tile(String label, int a, int b, String pkg) {
        long t = store.total(pkg, a, b);
        int days = store.daysWithData(pkg, a, b);
        LinearLayout c = ui.card();
        c.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
        c.addView(ui.text(label, 13, ui.text2, false));
        int color = pkg == null && days > 0 ? ui.statusColor(t / days) : ui.text;
        TextView v = ui.text(Ui.fmt(t), 22, color, true);
        v.setPadding(0, ui.dp(6), 0, 0);
        c.addView(v);
        // Always add the sub-line (blank when there is nothing to say) so side-by-side tiles match in height.
        TextView s = ui.text(days > 1 ? "avg " + Ui.fmt(t / days) + "/day" : " ", 12, ui.text2, false);
        s.setPadding(0, ui.dp(2), 0, 0);
        c.addView(s);
        return c;
    }

    private TextView pill(CharSequence s, int color) {
        TextView t = ui.text("", 13, color, true);
        t.setText(s);
        fixPill(t);
        t.setBackground(ui.rect(ui.card, 14));
        return t;
    }

    /** Same size for every info pill, so a pill with an arrow glyph and one without are equally tall. */
    private void fixPill(TextView t) {
        t.setIncludeFontPadding(false);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setSingleLine(true);
        t.setPadding(ui.dp(10), 0, ui.dp(10), 0);
        t.setHeight(ui.dp(30));
    }

    private static String compare(long now, long prev, String what) {
        if (prev <= 0) return "";
        long pct = Math.round((now - prev) * 100.0 / prev);
        return (pct >= 0 ? "▲ " : "▼ ") + Math.abs(pct) + "% vs " + what;
    }

    // ---------------------------------------------------------------- DASHBOARD

    private View dashScreen() {
        LinearLayout l = ui.vbox();
        final View act = activitySection(null, false);
        LinearLayout trow = ui.hbox();
        trow.setPadding(ui.dp(4), 0, 0, ui.dp(14));
        trow.addView(ui.text("Insights", 30, ui.text, true), new LinearLayout.LayoutParams(0, -2, 1f));
        trow.addView(jumpChip(act), new LinearLayout.LayoutParams(-2, ui.dp(34)));
        l.addView(trow);
        l.addView(rangeChips(dash));
        l.addView(rangeCard(dash, null, ui.primary));

        Period p = dash.p;
        l.addView(statTiles(dash.sel >= 0 ? p.bs[dash.sel] : p.startKey, dash.sel >= 0 ? p.be[dash.sel] : p.endKey));
        int a = dash.sel >= 0 ? p.bs[dash.sel] : p.startKey;
        int b = dash.sel >= 0 ? p.be[dash.sel] : p.endKey;
        long total = store.total(null, a, b);
        List<Object[]> apps = store.apps(a, b, 80);

        // Top apps: share bar + a line per app, or a pie chart (drop-down).
        LinearLayout head = ui.hbox();
        head.setPadding(ui.dp(4), ui.dp(22), 0, ui.dp(8));
        head.addView(ui.text("Top apps", 18, ui.text, true), new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(viewSwitch());
        l.addView(head);
        l.addView(topAppsCard(apps, total));

        // Everything that used screen time in this period.
        LinearLayout ah = ui.hbox();
        ah.setPadding(ui.dp(4), ui.dp(22), 0, ui.dp(8));
        ah.addView(ui.text("All apps", 18, ui.text, true));
        TextView cnt = ui.text(apps.size() + (apps.size() == 1 ? " app" : " apps"), 13, ui.text2, false);
        cnt.setPadding(ui.dp(10), 0, 0, 0);
        ah.addView(cnt, new LinearLayout.LayoutParams(0, -2, 1f));
        ah.addView(jumpChip(act), new LinearLayout.LayoutParams(-2, ui.dp(32)));
        l.addView(ah);
        l.addView(allAppsCard(apps, total));

        l.addView(act);
        return l;
    }

    /** Small two-option switch: Share bar | Pie chart. */
    private View viewSwitch() {
        View v = ui.chips(new String[]{"Share bar", "Pie chart"}, viewMode(), i -> {
            ui.sp.edit().putInt(Ui.K_VIEW, i).apply();
            render(false);
        });
        v.setLayoutParams(new LinearLayout.LayoutParams(ui.dp(200), -2));
        return v;
    }

    /** "Activity ↓" pill: scrolls the page down to the Activity grid. */
    private TextView jumpChip(final View act) {
        TextView jump = ui.text("Activity  ↓", 13, ui.text, true);
        jump.setGravity(Gravity.CENTER);
        jump.setPadding(ui.dp(14), 0, ui.dp(14), 0);
        jump.setBackground(ui.rect(ui.chip, 17));
        jump.setOnClickListener(v -> {
            int[] ap = new int[2], sp2 = new int[2];
            act.getLocationOnScreen(ap);
            scroll.getLocationOnScreen(sp2);
            scroll.smoothScrollBy(0, ap[1] - sp2[1] - ui.dp(8));
        });
        return jump;
    }

    /** Three small facts about the selected period: busiest day, days over goal, calmest day. */
    private View statTiles(int a, int b) {
        Map<Integer, Long> m = store.dayTotals(null, a, b);
        if (m.size() < 2) return new View(this);
        int busyK = 0, calmK = 0, over = 0;
        long busy = -1, calm = Long.MAX_VALUE;
        for (Map.Entry<Integer, Long> e : m.entrySet()) {
            long v = e.getValue();
            if (v <= 0) continue;
            if (v > busy) { busy = v; busyK = e.getKey(); }
            if (v < calm) { calm = v; calmK = e.getKey(); }
            if (v > ui.goalMs()) over++;
        }
        SimpleDateFormat f = new SimpleDateFormat("d MMM", Locale.getDefault());
        LinearLayout row = ui.hbox();
        row.setPadding(0, ui.dp(12), 0, 0);
        row.addView(miniTile("Busiest", Ui.fmt(busy), f.format(Periods.fromKey(busyK).getTime()), ui.bad), ui.lp(0, -2, 1f, 0, 0, 5, 0));
        row.addView(miniTile("Calmest", Ui.fmt(calm), f.format(Periods.fromKey(calmK).getTime()), ui.good), ui.lp(0, -2, 1f, 5, 0, 5, 0));
        row.addView(miniTile("Over goal", over + (over == 1 ? " day" : " days"), "of " + m.size(), over == 0 ? ui.good : ui.warn), ui.lp(0, -2, 1f, 5, 0, 0, 0));
        return row;
    }

    private View miniTile(String label, String value, String sub, int color) {
        LinearLayout c = ui.card();
        c.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
        c.addView(ui.text(label, 12, ui.text2, false));
        TextView v = ui.text(value, 17, color, true);
        v.setPadding(0, ui.dp(4), 0, 0);
        v.setSingleLine(true);
        c.addView(v);
        TextView s2 = ui.text(sub, 12, ui.text2, false);
        s2.setPadding(0, ui.dp(2), 0, 0);
        c.addView(s2);
        return c;
    }

    private View topAppsCard(List<Object[]> apps, long total) {
        LinearLayout card = ui.card();
        card.setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(12));
        if (apps.isEmpty()) {
            TextView t = ui.text("No usage recorded for this period.", 14, ui.text2, false);
            t.setPadding(0, ui.dp(8), 0, ui.dp(8));
            card.addView(t);
            return card;
        }
        String topPkg = (String) apps.get(0)[0];
        long topMs = (Long) apps.get(0)[1];
        card.addView(ui.text("Most used: " + ui.label(topPkg), 15, ui.text, true));
        TextView sub = ui.text(Ui.fmt(topMs) + " · " + pct(topMs, total) + "% of screen time", 13, ui.text2, false);
        sub.setPadding(0, ui.dp(2), 0, ui.dp(12));
        card.addView(sub);

        int shown = Math.min(5, apps.size());
        long used = 0;
        for (int i = 0; i < shown; i++) used += (Long) apps.get(i)[1];
        long rest = Math.max(0, total - used);

        if (viewMode() == 1) {
            float[] v = new float[shown + 1];
            int[] c = new int[shown + 1];
            for (int i = 0; i < shown; i++) {
                v[i] = (Long) apps.get(i)[1];
                c[i] = ui.rank(i);
            }
            v[shown] = rest;
            c[shown] = ui.track;
            PieView pv = pie(v, c, Ui.fmt(total), "screen time");
            String[] pn = new String[shown + 1], pvs = new String[shown + 1];
            for (int i = 0; i < shown; i++) {
                pn[i] = ui.label((String) apps.get(i)[0]);
                pvs[i] = Ui.fmt((Long) apps.get(i)[1]);
            }
            pn[shown] = "Others";
            pvs[shown] = Ui.fmt(rest);
            pv.setLabels(pn, pvs);
            card.addView(pv);
        } else {
            LinearLayout seg = new LinearLayout(this);
            for (int i = 0; i < shown; i++) {
                View v = new View(this);
                v.setBackground(ui.rect(ui.rank(i), 6));
                seg.addView(v, ui.lp(0, -1, (Long) apps.get(i)[1], 0, 0, 2, 0));
            }
            if (rest > 0) {
                View v = new View(this);
                v.setBackground(ui.rect(ui.track, 6));
                seg.addView(v, ui.lp(0, -1, rest, 0, 0, 0, 0));
            }
            card.addView(seg, new LinearLayout.LayoutParams(-1, ui.dp(14)));
        }
        for (int i = 0; i < shown; i++) {
            String pkg = (String) apps.get(i)[0];
            long ms = (Long) apps.get(i)[1];
            final int col = ui.rank(i);
            card.addView(legend(col, ui.label(pkg), Ui.fmt(ms) + " · " + pct(ms, total) + "%",
                    () -> openDetail(pkg, col)));
        }
        if (rest > 0) card.addView(legend(ui.track, "Others", Ui.fmt(rest) + " · " + pct(rest, total) + "%", null));
        return card;
    }

    private View allAppsCard(List<Object[]> apps, long total) {
        LinearLayout card = ui.card();
        card.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(4));
        if (apps.isEmpty()) {
            TextView t = ui.text("Nothing recorded.", 14, ui.text2, false);
            t.setPadding(0, ui.dp(14), 0, ui.dp(14));
            card.addView(t);
            return card;
        }
        String[] vals = new String[apps.size()];
        for (int i = 0; i < vals.length; i++) {
            long ms = (Long) apps.get(i)[1];
            vals[i] = Ui.fmt(ms) + " · " + pct(ms, total) + "%";
        }
        rowValuePx = widest(vals, 14);
        long top = (Long) apps.get(0)[1];
        for (int i = 0; i < vals.length; i++) {
            card.addView(appRow((String) apps.get(i)[0], vals[i], (Long) apps.get(i)[1] / (float) top, i + 1, ui.rank(i)));
        }
        return card;
    }

    /** Width in px of the widest string, so every row's right-hand column lines up. */
    private int widest(String[] strs, float sp) {
        Paint p = new Paint();
        p.setTextSize(sp * getResources().getDisplayMetrics().scaledDensity);
        float w = 0;
        for (String s : strs) w = Math.max(w, p.measureText(s));
        return (int) Math.ceil(w) + ui.dp(2);
    }

    private PieView pie(float[] v, int[] c, String main, String sub) {
        PieView p = new PieView(this);
        p.setRounded(ui.sp.getInt(Ui.K_PIE, 1) == 1);
        p.set(v, c, ui.track, main, sub, ui.text, ui.text2);
        p.setLayoutParams(new LinearLayout.LayoutParams(-1, ui.dp(210)));
        return p;
    }

    private View legend(int color, String name, String value, Runnable onTap) {
        LinearLayout r = ui.hbox();
        r.setPadding(0, ui.dp(10), 0, ui.dp(10));
        View dot = new View(this);
        dot.setBackground(ui.rect(color, 5));
        r.addView(dot, new LinearLayout.LayoutParams(ui.dp(12), ui.dp(12)));
        TextView n = ui.text(name, 14, ui.text, false);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        n.setPadding(ui.dp(12), 0, ui.dp(8), 0);
        r.addView(n, new LinearLayout.LayoutParams(0, -2, 1f));
        r.addView(ui.text(value, 14, ui.text2, false));
        if (onTap != null) r.setOnClickListener(v -> onTap.run());
        return r;
    }

    private static long pct(long part, long whole) {
        return whole <= 0 ? 0 : Math.round(part * 100.0 / whole);
    }

    // ---------------------------------------------------------------- HEATMAP

    /** "Activity" title with year arrows, then the full-year box grid. Always a whole year. */
    private View activitySection(String pkg, boolean relative) {
        return activitySection(pkg, relative, 22);
    }

    private View activitySection(String pkg, boolean relative, int topPadDp) {
        int year = Calendar.getInstance().get(Calendar.YEAR) - heatYearOff;
        LinearLayout box = ui.vbox();
        LinearLayout r = ui.hbox();
        r.setPadding(ui.dp(4), ui.dp(topPadDp), 0, ui.dp(4));
        r.addView(ui.text("Activity", 18, ui.text, true), new LinearLayout.LayoutParams(0, -2, 1f));
        r.addView(navButton(false, true, () -> {
            heatYearOff++;
            render(false);
        }));
        TextView yl = ui.text(String.valueOf(year), 15, ui.text, true);
        yl.setPadding(ui.dp(4), 0, ui.dp(4), 0);
        r.addView(yl);
        r.addView(navButton(true, heatYearOff > 0, () -> {
            heatYearOff--;
            render(false);
        }));
        box.addView(r);
        box.addView(heatSection(pkg, year * 10000 + 101, year * 10000 + 1231, relative));
        return box;
    }

    /** GitHub-style calendar of boxes for gStart..gEnd, coloured green → orange → red. */
    private View heatSection(String pkg, int gStart, int gEnd, boolean relative) {
        Locale loc = Locale.getDefault();
        gEnd = Math.min(gEnd, Periods.keyDaysAgo(0)); // nothing to show for days that have not happened yet
        Calendar s = Periods.fromKey(gStart), e = Periods.fromKey(gEnd);
        int rowOfStart = sunday() ? s.get(Calendar.DAY_OF_WEEK) - 1 : (s.get(Calendar.DAY_OF_WEEK) + 5) % 7;
        Calendar c0 = (Calendar) s.clone();
        c0.add(Calendar.DAY_OF_YEAR, -rowOfStart);
        int days = (int) Math.round((e.getTimeInMillis() - c0.getTimeInMillis()) / 86400000.0) + 1;
        int cols = Math.max(1, (days + 6) / 7), n = cols * 7;

        int[] dn = new int[n], col = new int[n], keys = new int[n];
        long[] ms = new long[n];
        String[] colLabels = new String[cols];
        Map<Integer, Long> m = store.dayTotals(pkg, gStart, gEnd);
        long max = 0;
        for (long v : m.values()) max = Math.max(max, v);
        long scale = relative ? Math.max(1, (long) (max * 0.95)) : ui.goalMs();
        int todayKey = Periods.keyDaysAgo(0), hi = -1, todayIdx = -1;
        SimpleDateFormat mon = new SimpleDateFormat("MMM", loc);
        boolean firstDone = false;
        for (int i = 0; i < n; i++) {
            Calendar d = (Calendar) c0.clone();
            d.add(Calendar.DAY_OF_YEAR, i);
            int k = Collector.key(d);
            if (k < gStart || k > gEnd) continue;
            keys[i] = k;
            dn[i] = d.get(Calendar.DAY_OF_MONTH);
            Long v = m.get(k);
            ms[i] = v == null ? 0 : v;
            col[i] = k > todayKey ? Ui.alpha(ui.track, 90) : ui.levelColor(ms[i], scale);
            if (ms[i] > 0 && (hi < 0 || ms[i] > ms[hi])) hi = i;
            if (k == todayKey) todayIdx = i;
            if (dn[i] == 1 || !firstDone) colLabels[i / 7] = mon.format(d.getTime());
            firstDone = true;
        }
        String[] rows = new String[7];
        SimpleDateFormat dow = new SimpleDateFormat("EEE", loc);
        for (int r = 0; r < 7; r++) {
            Calendar x = (Calendar) c0.clone();
            x.add(Calendar.DAY_OF_YEAR, r);
            rows[r] = dow.format(x.getTime());
        }

        float availDp = getResources().getDisplayMetrics().widthPixels / ui.density - 32 - 32;
        float cellDp = Math.max(20f, Math.min(44f, (availDp - 34f) / cols - 3f));

        final HeatView hv = new HeatView(this);
        hv.set(cols, dn, col, colLabels, rows, cellDp, hi, ui.text, ui.primary, ui.text2);

        LinearLayout box = ui.vbox();
        LinearLayout card = ui.card();
        card.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));

        final TextView tip = ui.text(hi >= 0
                ? "Most used: " + dayLabel(keys[hi]) + " · " + Ui.fmt(ms[hi])
                : "No usage recorded in this range.", 13, ui.text, true);
        tip.setPadding(0, 0, 0, ui.dp(10));
        card.addView(tip);

        final int[] fKeys = keys;
        final int fHi = hi;
        final long[] fMs = ms;
        hv.setOnCell(i -> {
            hv.select(i);
            tip.setText(dayLabel(fKeys[i]) + " · " + Ui.fmt(fMs[i]) + (i == fHi ? "  ★ most used" : ""));
        });

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(hv);
        card.addView(hs);
        if (todayIdx >= 0) hs.post(() -> hs.fullScroll(View.FOCUS_RIGHT));

        // Legend: less → more.
        LinearLayout leg = ui.hbox();
        leg.setPadding(0, ui.dp(12), 0, 0);
        leg.addView(ui.text("Less", 12, ui.text2, false));
        for (int c : Ui.LEVELS) {
            View sq = new View(this);
            sq.setBackground(ui.rect(c, 4));
            leg.addView(sq, ui.lp(ui.dp(16), ui.dp(16), 0, 6, 0, 0, 0));
        }
        TextView more = ui.text("More", 12, ui.text2, false);
        more.setPadding(ui.dp(6), 0, 0, 0);
        leg.addView(more);
        TextView how = ui.text(relative ? "vs this app's busiest day"
                : "red = over your " + ui.goalName() + " goal", 12, ui.text2, false);
        how.setGravity(Gravity.END);
        leg.addView(how, new LinearLayout.LayoutParams(0, -2, 1f));
        card.addView(leg);
        box.addView(card);
        return box;
    }

    // ---------------------------------------------------------------- APP DETAIL

    private View detailScreen() {
        final String pkg = detailPkg;
        LinearLayout l = ui.vbox();

        LinearLayout head = ui.hbox();
        head.setPadding(0, 0, 0, ui.dp(16));
        FrameLayout back = new FrameLayout(this);
        back.setBackground(ui.rect(ui.card, 22));
        back.addView(ui.vec(R.drawable.ic_back, ui.text, 22),
                new FrameLayout.LayoutParams(ui.dp(22), ui.dp(22), Gravity.CENTER));
        back.setOnClickListener(v -> onBackPressed());
        head.addView(back, new LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)));
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(ui.icon(pkg));
        head.addView(icon, ui.lp(ui.dp(44), ui.dp(44), 0, 14, 0, 12, 0));
        TextView name = ui.text(ui.label(pkg), 22, ui.text, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        l.addView(head);

        if (!AppCache.installed(this, pkg)) {
            LinearLayout un = ui.card();
            un.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
            un.addView(ui.text("Uninstalled", 14, ui.warn, true));
            TextView ut = ui.text("Its history is kept. If you install it again, tracking carries on from where it stopped.",
                    13, ui.text2, false);
            ut.setPadding(0, ui.dp(3), 0, 0);
            un.addView(ut);
            LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(-1, -2);
            ulp.bottomMargin = ui.dp(14);
            l.addView(un, ulp);
        }

        l.addView(rangeChips(det));
        l.addView(rangeCard(det, pkg, detailColor));

        Period p = det.p;

        Period w = Periods.build(Periods.WEEK, 0, sunday());
        Period m = Periods.build(Periods.MONTH, 0, sunday());
        Period q = Periods.build(Periods.QUARTER, 0, sunday());
        Period y = Periods.build(Periods.YEAR, 0, sunday());
        int tk = Periods.keyDaysAgo(0);
        l.addView(sectionTitle("Totals", null));
        LinearLayout r1 = ui.hbox();
        r1.addView(tile("Today", tk, tk, pkg), ui.lp(0, -2, 1f, 0, 0, 6, 0));
        r1.addView(tile("This week", w.startKey, w.endKey, pkg), ui.lp(0, -2, 1f, 6, 0, 0, 0));
        l.addView(r1);
        LinearLayout r2 = ui.hbox();
        r2.setPadding(0, ui.dp(12), 0, 0);
        r2.addView(tile("This month", m.startKey, m.endKey, pkg), ui.lp(0, -2, 1f, 0, 0, 6, 0));
        r2.addView(tile("This quarter", q.startKey, q.endKey, pkg), ui.lp(0, -2, 1f, 6, 0, 0, 0));
        l.addView(r2);
        LinearLayout r3 = ui.hbox();
        r3.setPadding(0, ui.dp(12), 0, 0);
        r3.addView(tile("This year", y.startKey, y.endKey, pkg), ui.lp(0, -2, 1f, 0, 0, 6, 0));
        r3.addView(new View(this), ui.lp(0, 1, 1f, 6, 0, 0, 0));
        l.addView(r3);

        int a = det.sel >= 0 ? p.bs[det.sel] : p.startKey;
        int b = det.sel >= 0 ? p.be[det.sel] : p.endKey;
        long mine = store.total(pkg, a, b), all = store.total(null, a, b);
        long[] best = store.busiestDay(pkg, a, b);
        l.addView(sectionTitle("Insights", null));
        LinearLayout card = ui.card();
        card.setPadding(ui.dp(18), ui.dp(8), ui.dp(18), ui.dp(8));
        card.addView(infoRow("Share of all screen time", pct(mine, all) + "%"));
        if (best != null) {
            card.addView(infoRow("Busiest day", dayLabel((int) best[0]) + " · " + Ui.fmt(best[1])));
        }
        int days = store.daysWithData(pkg, a, b);
        if (days > 0) card.addView(infoRow("Daily average", Ui.fmt(mine / days)));
        l.addView(card);
        l.addView(activitySection(pkg, true));
        return l;
    }

    private View infoRow(String k, String v) {
        LinearLayout r = ui.hbox();
        r.setPadding(0, ui.dp(11), 0, ui.dp(11));
        r.addView(ui.text(k, 14, ui.text2, false), new LinearLayout.LayoutParams(0, -2, 1f));
        r.addView(ui.text(v, 14, ui.text, true));
        return r;
    }

    private static String dayLabel(int key) {
        return new SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault()).format(Periods.fromKey(key).getTime());
    }

    // ---------------------------------------------------------------- SETTINGS

    private View settingsScreen() {
        LinearLayout l = ui.vbox();
        TextView title = ui.text("Settings", 30, ui.text, true);
        title.setPadding(ui.dp(4), 0, 0, ui.dp(14));
        l.addView(title);

        l.addView(sectionTitle("Appearance", null));
        LinearLayout a = ui.card();
        a.setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(18));
        a.addView(ui.text("Theme", 15, ui.text, true));
        View theme = ui.chips(new String[]{"System", "Light", "Dark"}, ui.sp.getInt(Ui.K_THEME, 0), i -> {
            ui.sp.edit().putInt(Ui.K_THEME, i).apply();
            recreate();
        });
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2);
        tl.topMargin = ui.dp(10);
        a.addView(theme, tl);

        TextView ac = ui.text("Accent colour", 15, ui.text, true);
        ac.setPadding(0, ui.dp(20), 0, ui.dp(12));
        a.addView(ac);
        LinearLayout dots = ui.hbox();
        int cur = ui.sp.getInt(Ui.K_ACCENT, 0);
        for (int i = 0; i < Ui.ACCENTS.length; i++) {
            final int k = i;
            FrameLayout dot = new FrameLayout(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(Ui.ACCENTS[i][ui.night ? 1 : 0]);
            if (i == cur) g.setStroke(ui.dp(3), ui.text);
            dot.setBackground(g);
            dot.setOnClickListener(v -> {
                ui.sp.edit().putInt(Ui.K_ACCENT, k).apply();
                recreate();
            });
            dots.addView(dot, ui.lp(ui.dp(36), ui.dp(36), 0, 0, 0, 12, 0));
        }
        a.addView(dots);
        l.addView(a);

        l.addView(sectionTitle("Preferences", null));
        LinearLayout pr = ui.card();
        pr.setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(18));
        pr.addView(ui.text("Daily screen-time goal", 15, ui.text, true));
        pr.addView(note("Colours follow this: green under half the goal, orange up to it, red beyond it."));
        String[] goalNames = Ui.GOAL_NAMES.clone();
        boolean customGoal = ui.sp.getInt(Ui.K_GOAL, 2) == Ui.GOALS_H.length;
        if (customGoal) goalNames[Ui.GOALS_H.length] = Ui.fmt(ui.goalMs()); // e.g. "2h 30m" instead of "Custom"
        View goal = ui.chips(goalNames, ui.sp.getInt(Ui.K_GOAL, 2), i -> {
            if (i == Ui.GOALS_H.length) {
                askCustomGoal();
                return;
            }
            ui.sp.edit().putInt(Ui.K_GOAL, i).apply();
            render(false);
        });
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(-1, -2);
        gl.topMargin = ui.dp(2);
        pr.addView(goal, gl);
        if (customGoal) {
            TextView cg = note("Your goal is " + Ui.fmt(ui.goalMs()) + " a day. Tap it to change.");
            cg.setPadding(0, ui.dp(8), 0, 0);
            pr.addView(cg);
        }

        TextView dd0 = ui.text("Insights opens on", 15, ui.text, true);
        dd0.setPadding(0, ui.dp(20), 0, 0);
        pr.addView(dd0);
        View ddc = ui.chips(new String[]{"Day", "Week", "Month"}, Math.min(2, ui.sp.getInt(Ui.K_DASH, Periods.DAY)), i -> {
            ui.sp.edit().putInt(Ui.K_DASH, i).apply();
            dash.range = i;
            dash.offset = 0;
            dash.sel = UNSET;
            dash.slot = UNSET;
            render(false);
        });
        pr.addView(ddc, ui.lp(-1, -2, 0, 0, 10, 0, 0));

        TextView hm0 = ui.text("Home screen", 15, ui.text, true);
        hm0.setPadding(0, ui.dp(20), 0, 0);
        pr.addView(hm0);
        pr.addView(note("Move or hide the cards on Home. Press and hold the top card on Home to show a week, month, "
                + "quarter, year or your own dates."));
        TextView hmBtn = pill("Customize Home", ui.primary, false, this::customizeHome);
        hmBtn.setPadding(ui.dp(18), 0, ui.dp(18), 0);
        pr.addView(hmBtn, ui.lp(-2, -2, 0, 0, 2, 0, 0));

        TextView ps0 = ui.text("Pie chart style", 15, ui.text, true);
        ps0.setPadding(0, ui.dp(20), 0, 0);
        pr.addView(ps0);
        pr.addView(ui.chips(new String[]{"Material", "Classic"}, ui.sp.getInt(Ui.K_PIE, 1) == 1 ? 0 : 1, i -> {
            ui.sp.edit().putInt(Ui.K_PIE, i == 0 ? 1 : 0).apply();
            render(false);
        }), ui.lp(-1, -2, 0, 0, 10, 0, 0));
        pr.addView(note("Material has a thinner ring with rounded slice ends."));

        TextView pb0 = ui.text("Progress bars", 15, ui.text, true);
        pb0.setPadding(0, ui.dp(20), 0, 0);
        pr.addView(pb0);
        pr.addView(ui.chips(new String[]{"Line", "Wavy"}, ui.sp.getInt(Ui.K_BAR, 0), i -> {
            ui.sp.edit().putInt(Ui.K_BAR, i).apply();
            render(false);
        }), ui.lp(-1, -2, 0, 0, 10, 0, 0));
        pr.addView(note("The bars next to each app in the lists."));

        TextView ws0 = ui.text("Week starts on", 15, ui.text, true);
        ws0.setPadding(0, ui.dp(20), 0, 0);
        pr.addView(ws0);
        View ws = ui.chips(new String[]{"Monday", "Sunday"}, ui.sp.getInt(Ui.K_WEEK, 0), i -> {
            ui.sp.edit().putInt(Ui.K_WEEK, i).apply();
            render(false);
        });
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(-1, -2);
        wl.topMargin = ui.dp(10);
        pr.addView(ws, wl);
        l.addView(pr);

        l.addView(sectionTitle("Data", null));
        LinearLayout d = ui.card();
        d.setPadding(ui.dp(18), ui.dp(8), ui.dp(18), ui.dp(8));
        int first = store.firstDay();
        d.addView(infoRow("Tracking since", first == 0 ? "—" : dayLabel(first)));
        d.addView(infoRow("Days stored", String.valueOf(store.dayCount())));
        long last = ui.sp.getLong(Ui.K_SYNCED, 0);
        d.addView(infoRow("Last synced", last == 0 ? "—"
                : new SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(last)));

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setPadding(0, ui.dp(12), 0, ui.dp(4));
        View sync = pill("Sync now", ui.primary, true, () -> {
            if (!hasAccess()) {
                startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
            } else {
                syncNow(true);
            }
        });
        View clear = pill("Clear history", ui.bad, false, () -> Sheet.confirm(ui, "Clear all history?",
                "This deletes every saved day, including apps you have uninstalled. Android will only give back about the last week.",
                "Clear", 0xFFD32F2F, () -> {
                    store.clear();
                    AppCache.clear(this);
                    syncNow(false);
                    render(false);
                }));
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, -2, 1f);
        l1.rightMargin = ui.dp(5);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(0, -2, 1f);
        l2.leftMargin = ui.dp(5);
        btns.addView(sync, l1);
        btns.addView(clear, l2);
        d.addView(btns);
        d.addView(note("Sync now: Android only remembers about the last 9 days of app usage. Syncing copies it "
                + "into Screen Pulse's own history so weeks, months and years can build up. It runs by itself "
                + "every few hours and whenever you open the app."));
        d.addView(note("Clear history: deletes the history stored by this app only. Nothing else on your "
                + "phone is touched."));
        l.addView(d);

        l.addView(sectionTitle("Storage used by this app", null));
        l.addView(ownStorageCard());

        l.addView(sectionTitle("About", null));
        LinearLayout ab = ui.card();
        ab.setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(16));
        ab.addView(ui.text("Screen Pulse 1.0", 15, ui.text, true));
        ab.addView(note("No ads, no account, no internet permission. Everything stays on this phone."));
        l.addView(ab);

        l.addView(sectionTitle("Developer", null));
        LinearLayout dev = ui.card();
        dev.setPadding(ui.dp(18), ui.dp(14), ui.dp(18), ui.dp(14));
        dev.addView(ui.text("Anand Yadav", 15, ui.text, true));
        TextView sub = ui.text("Software engineer, Mumbai · MIT licence", 12.5f, ui.text2, false);
        sub.setPadding(0, ui.dp(2), 0, ui.dp(10));
        dev.addView(sub);
        LinearLayout links = new LinearLayout(this);
        links.setOrientation(LinearLayout.HORIZONTAL);
        String[][] ls = {{"Portfolio", "https://helloanand.vercel.app"},
                {"GitHub", "https://github.com/anand-yv/screen-pulse"},
                {"LinkedIn", "https://www.linkedin.com/in/anandyv/"}};
        for (int i = 0; i < ls.length; i++) {
            final String url = ls[i][1];
            View c = pill(ls[i][0], ui.primary, false, () -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)));
                } catch (android.content.ActivityNotFoundException e) {
                    Toast.makeText(this, "No browser found", Toast.LENGTH_SHORT).show();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) lp.leftMargin = ui.dp(8);
            links.addView(c, lp);
        }
        dev.addView(links);
        l.addView(dev);
        return l;
    }

    /** How much space Screen Pulse itself takes: the app, the data it keeps, and cache. */
    private View ownStorageCard() {
        LinearLayout card = ui.card();
        card.setPadding(ui.dp(18), ui.dp(8), ui.dp(18), ui.dp(8));
        long app = -1, data = 0, cache = 0;
        try {
            StorageStatsManager m = (StorageStatsManager) getSystemService(Context.STORAGE_STATS_SERVICE);
            StorageStats st = m.queryStatsForPackage(StorageManager.UUID_DEFAULT, getPackageName(),
                    Process.myUserHandle());
            app = st.getAppBytes();
            cache = st.getCacheBytes();
            data = Math.max(0, st.getDataBytes() - cache);
        } catch (Exception ignored) {
        }
        if (app < 0) {
            TextView t = ui.text("Not available on this phone.", 14, ui.text2, false);
            t.setPadding(0, ui.dp(12), 0, ui.dp(12));
            card.addView(t);
            return card;
        }
        card.addView(infoRow("App size", Ui.fmtBytes(app)));
        card.addView(infoRow("Data stored (history, settings)", Ui.fmtBytes(data)));
        card.addView(infoRow("Cache", Ui.fmtBytes(cache)));
        card.addView(infoRow("Total", Ui.fmtBytes(app + data + cache)));
        card.addView(note("Your usage history lives in one small database on this phone ("
                + Ui.fmtBytes(getDatabasePath("usage.db").length()) + "). Clear history removes it."));
        return card;
    }

    private TextView note(String s) {
        TextView t = ui.text(s, 12.5f, ui.text2, false);
        t.setLineSpacing(0, 1.15f);
        t.setPadding(0, ui.dp(4), 0, ui.dp(10));
        return t;
    }

    /** A compact pill button (40dp). Filled = main action; outlined = secondary or destructive. */
    private TextView pill(String label, int color, boolean filled, Runnable r) {
        TextView t = ui.text(label, 14, filled ? ui.onPrimary : color, true);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setMinHeight(ui.dp(40));
        android.graphics.drawable.GradientDrawable bg = ui.rect(filled ? color : 0x00000000, 20);
        if (!filled) bg.setStroke(Math.max(2, ui.dp(1.5f)), color);
        t.setBackground(bg);
        t.setOnClickListener(v -> r.run());
        return t;
    }

    // ---------------------------------------------------------------- shared pieces

    private View permissionScreen() {
        LinearLayout l = ui.vbox();
        TextView title = ui.text("Screen time", 30, ui.text, true);
        title.setPadding(ui.dp(4), 0, 0, ui.dp(14));
        l.addView(title);
        LinearLayout card = ui.card();
        card.setPadding(ui.dp(20), ui.dp(20), ui.dp(20), ui.dp(20));
        card.addView(ui.text("One permission needed", 18, ui.text, true));
        TextView body = ui.text("Android keeps app usage private. Allow “Usage access” for Screen Pulse "
                + "so it can read how long apps are open. Nothing leaves your phone — this app has no "
                + "internet permission.", 14, ui.text2, false);
        body.setPadding(0, ui.dp(8), 0, ui.dp(16));
        card.addView(body);
        TextView btn = ui.text("Open settings", 15, ui.onPrimary, true);
        btn.setGravity(Gravity.CENTER);
        btn.setBackground(ui.rect(ui.primary, 24));
        btn.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
        card.addView(btn, new LinearLayout.LayoutParams(-1, ui.dp(48)));
        l.addView(card);
        return l;
    }

    private View sectionTitle(String s, String subtitle) {
        LinearLayout r = ui.hbox();
        r.setPadding(ui.dp(4), ui.dp(22), ui.dp(4), ui.dp(8));
        r.addView(ui.text(s, 18, ui.text, true));
        if (subtitle != null) {
            TextView t = ui.text(subtitle, 13, ui.text2, false);
            t.setPadding(ui.dp(10), 0, 0, 0);
            r.addView(t);
        }
        return r;
    }

    /** Pop-up to type a custom daily goal in hours (e.g. 2.5). */
    private void askCustomGoal() {
        Sheet.input(ui, "Custom daily goal", "Hours per day. Colours and the goal line use this.",
                "e.g. 2.5", String.valueOf(ui.goalMs() / 3600000f), "Save", txt -> {
                    try {
                        float h = Float.parseFloat(txt);
                        int min = Math.round(Math.max(0.25f, Math.min(24f, h)) * 60);
                        ui.sp.edit().putInt(Ui.K_GOAL, Ui.GOALS_H.length).putInt(Ui.K_GOALMIN, min).apply();
                        render(false);
                    } catch (NumberFormatException ignored) {
                    }
                });
    }

    /** Custom date-range pop-up. */
    private void pickCustom(St st) {
        Sheet.range(ui, sunday(), st.customA, st.customB, Periods.keyDaysAgo(0), (a, b) -> {
            st.customA = a;
            st.customB = b;
            st.sel = UNSET;
            render(false);
        });
    }

    private Period buildPeriod(St st) {
        return st.range == Periods.CUSTOM ? Periods.buildCustom(st.customA, st.customB)
                : Periods.build(st.range, st.offset, sunday());
    }

    private View rangeChips(St st) {
        View v = ui.chips(Periods.NAMES, st.range, i -> {
            st.range = i;
            st.offset = 0;
            st.sel = UNSET;
            st.slot = UNSET;
            render(false);
        });
        LinearLayout box = ui.vbox();
        box.setPadding(0, 0, 0, ui.dp(14));
        box.addView(v);
        return box;
    }

    /** Everything the timeline chart needs: one entry per unit, newest first. */
    private static final class TL {
        float[] v;
        String[] l1, l2, full;
        int[] col;
        int visible;
    }

    private static final int[] VISIBLE = {12, 8, 12, 10, 8};

    /** Move a whole screenful of bars: dir +1 = older, -1 = newer. The selected slot stays where it is. */
    private void pageTimeline(St st, TL tl, int dir) {
        int target = Math.max(0, Math.min(tl.v.length - 1, st.offset + dir * tl.visible));
        if (target == st.offset) return;
        st.offset = target;
        render(false);
    }

    private TL timeline(int range, String pkg, int barColor) {
        boolean sf = sunday();
        int maxBack = Periods.maxBack(range, store.firstDay(), sf);
        int n = maxBack + 1;
        TL t = new TL();
        t.v = new float[n];
        t.l1 = new String[n];
        t.l2 = new String[n];
        t.full = new String[n];
        t.col = new int[n];
        t.visible = VISIBLE[Math.min(range, VISIBLE.length - 1)];

        Map<Integer, Long> m = store.dayTotals(pkg, Periods.unit(range, maxBack, sf).startKey, Periods.keyDaysAgo(0));
        int[] keys = new int[m.size()];
        int k = 0;
        for (Integer key : m.keySet()) keys[k++] = key;
        java.util.Arrays.sort(keys);
        long[] cum = new long[keys.length + 1];
        for (int i = 0; i < keys.length; i++) cum[i + 1] = cum[i] + m.get(keys[i]);

        for (int back = 0; back < n; back++) {
            Periods.Unit u = Periods.unit(range, back, sf);
            int lo = lowerBound(keys, u.startKey), hi = lowerBound(keys, u.endKey + 1);
            long ms = cum[hi] - cum[lo];
            int days = hi - lo;
            t.v[back] = ms;
            t.l1[back] = u.l1;
            t.l2[back] = u.l2;
            t.full[back] = u.full;
            t.col[back] = pkg == null && days > 0 && ms / days > ui.goalMs() ? ui.bad : barColor;
        }
        return t;
    }

    /** Index of the first element >= x in a sorted array. */
    private static int lowerBound(int[] a, int x) {
        int lo = 0, hi = a.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (a[mid] < x) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    /**
     * The big card: period, total, comparison pills and the chart. Day / Week / Month / Quarter / Year show a
     * chart you swipe through (one bar per day / week / ...); Custom shows the bars inside the chosen dates.
     */
    private View rangeCard(St st, String pkg, int barColor) {
        final boolean timeline = st.range != Periods.CUSTOM;
        final TL tl = timeline ? timeline(st.range, pkg, barColor) : null;
        if (timeline) st.offset = Math.max(0, Math.min(tl.v.length - 1, st.offset));
        st.p = buildPeriod(st);
        if (timeline) st.sel = -1;
        else if (st.sel == UNSET) st.sel = st.p.defSel;
        final Period p = st.p;
        int a = st.sel >= 0 ? p.bs[st.sel] : p.startKey;
        int b = st.sel >= 0 ? p.be[st.sel] : p.endKey;
        long total = store.total(pkg, a, b);
        String key = timeline ? pkg + "|" + st.range + "|tl" : pkg + "|" + st.range + "|" + st.offset + "|" + (pkg == null);
        final boolean animate = !key.equals(lastAnimKey);
        lastAnimKey = key;

        LinearLayout card = ui.card();
        card.setPadding(ui.dp(18), ui.dp(12), ui.dp(16), ui.dp(10));

        LinearLayout row = ui.hbox();
        final TextView mid = ui.text(timeline ? tl.full[st.offset] : st.sel >= 0 ? p.bf[st.sel] : p.label,
                15, ui.text2, true);
        row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));
        if (!timeline) {
            TextView ch = pill("Change dates", ui.text, ui.chip);
            ch.setOnClickListener(v -> pickCustom(st));
            row.addView(ch);
        } else {
            final int oldest = tl.v.length - 1;
            row.addView(navButton(false, st.offset < oldest, () -> pageTimeline(st, tl, 1)));
            row.addView(navButton(true, st.offset > 0, () -> pageTimeline(st, tl, -1)));
        }
        card.addView(row);

        final TextView big = ui.text(Ui.fmt(total), 44, ui.text, false);
        big.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        big.setPadding(0, ui.dp(4), 0, ui.dp(0));
        card.addView(big);
        if (animate && total > 0) {
            ValueAnimator va = ValueAnimator.ofFloat(0f, total);
            va.setDuration(500);
            va.addUpdateListener(an -> big.setText(Ui.fmt((long) (float) an.getAnimatedValue())));
            va.start();
        }

        card.addView(comparePills(st, pkg, a, b, total));

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, ui.dp(timeline ? 150 : 170));
        clp.topMargin = ui.dp(10);
        if (timeline) {
            TimelineChart tc = new TimelineChart(this);
            tc.setColors(barColor, ui.track, ui.track, ui.text2);
            if (pkg == null && st.range == Periods.DAY) tc.setGoal(ui.goalMs() / 60000f, ui.warn);
            tc.setLayoutParams(clp);
            int slot = st.slot == UNSET ? tl.visible - 1 : Math.min(st.slot, tl.visible - 1);
            tc.setData(tl.v, tl.l1, tl.l2, tl.col, tl.visible, slot, st.offset);
            if (animate) tc.animateIn();
            tc.setListener((back, sl, settled) -> {
                mid.setText(tl.full[back]);
                big.setText(Ui.fmt((long) tl.v[back]));
                if (settled && (back != st.offset || sl != st.slot)) {
                    st.offset = back;
                    st.slot = sl;
                    render(false);
                }
            });
            card.addView(tc);
        } else {
            float[] v = Periods.values(p, store.dayTotals(pkg, p.chartMin, p.chartMax));
            ChartView cv = new ChartView(this);
            cv.setColors(barColor, ui.track, ui.track, ui.text2);
            if (pkg == null) {
                int[] bc = new int[p.n];
                for (int i = 0; i < p.n; i++) bc[i] = v[i] / p.barDays > ui.goalMs() ? ui.bad : barColor;
                cv.setBarColors(bc);
                if (p.barDays == 1) cv.setGoal(ui.goalMs() / 60000f, ui.warn);
            }
            cv.setLayoutParams(clp);
            cv.set(v, p.bl, st.sel, p.skip);
            if (animate) cv.animateIn();
            cv.setOnBar(new ChartView.OnBar() {
                @Override
                public void onScrub(int i) {
                    mid.setText(p.bf[i]);
                    big.setText(Ui.fmt(store.total(pkg, p.bs[i], p.be[i])));
                }

                @Override
                public void onPick(int i, boolean scrubbed) {
                    st.sel = scrubbed ? i : (i == st.sel ? p.defSel : i);
                    render(false);
                }
            });
            card.addView(cv);
        }
        TextView hint = ui.text(timeline ? "Slide across the bars · arrows change the page" : "Tap or slide across the bars",
                11.5f, ui.text2, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, ui.dp(4), 0, 0);
        card.addView(hint);

        LinearLayout wrap = ui.vbox();
        wrap.addView(card);
        String note = timeline ? "" : trackingNote(p);
        if (!note.isEmpty()) {
            TextView t = ui.text(note, 12, ui.text2, false);
            t.setPadding(ui.dp(8), ui.dp(8), ui.dp(8), 0);
            wrap.addView(t);
        }
        return wrap;
    }

    private View navButton(boolean right, boolean enabled, Runnable r) {
        return ui.chevron(right, enabled, r);
    }

    private TextView pill(CharSequence s, int color, int bg) {
        TextView t = ui.text("", 13, color, true);
        t.setText(s);
        fixPill(t);
        t.setBackground(ui.rect(bg, 14));
        return t;
    }

    /**
     * "Daily avg …" and a green (less) / red (more) change against the previous period, as pills. There is always
     * at least one pill (a muted "No data for …" when there is nothing to compare with), so the card never changes
     * height and the page below does not jump.
     */
    private LinearLayout comparePills(St st, String pkg, int a, int b, long total) {
        LinearLayout pr = ui.hbox();
        pr.setPadding(0, ui.dp(6), 0, ui.dp(2));
        String avg = null, what;
        long prev;
        if (st.range == Periods.CUSTOM) {
            if (st.sel >= 0) { // one bar inside the custom range
                long whole = store.total(pkg, st.p.startKey, st.p.endKey);
                pr.addView(pill(pct(total, whole) + "% of this range", ui.text2, ui.bg));
                return pr;
            }
            int days = store.daysWithData(pkg, a, b);
            if (days > 0) avg = "Daily avg " + Ui.fmt(total / days);
            int len = (int) Math.round((Periods.fromKey(b).getTimeInMillis()
                    - Periods.fromKey(a).getTimeInMillis()) / 86400000.0) + 1;
            what = "previous " + len + " days";
            prev = store.total(pkg, Periods.keyAdd(a, -len), Periods.keyAdd(a, -1));
        } else {
            what = Periods.previousWord(st.range);
            Periods.Unit pu = Periods.unit(st.range, st.offset + 1, sunday());
            prev = store.total(pkg, pu.startKey, pu.endKey);
            int days = store.daysWithData(pkg, a, b);
            if (st.range != Periods.DAY && days > 0) avg = "Daily avg " + Ui.fmt(total / days);
        }
        if (avg != null) pr.addView(pill(avg, ui.text2, ui.bg), ui.lp(-2, -2, 0, 0, 0, 8, 0));
        if (prev > 0) pr.addView(pill(compare(total, prev, what), total <= prev ? ui.good : ui.bad, ui.bg));
        else pr.addView(pill("No data for " + what, ui.text2, ui.bg));
        return pr;
    }

    private String trackingNote(Period p) {
        int first = store.firstDay();
        if (first == 0) return "Collecting data… your history starts today and grows from here.";
        if (first > p.startKey) {
            return "History starts " + dayLabel(first) + " — earlier usage isn't kept by Android.";
        }
        return "";
    }

    /** One ranked app row: rank, icon, name, coloured bar, value. Columns have fixed widths so 10+ lines up. */
    private View appRow(String pkg, String value, float frac, int rank, int color) {
        LinearLayout row = ui.hbox();
        row.setPadding(0, ui.dp(10), 0, ui.dp(10));
        row.setOnClickListener(v -> openDetail(pkg, color));
        if (rank > 0) {
            TextView r = ui.text(String.valueOf(rank), 13, ui.text2, false);
            r.setGravity(Gravity.CENTER);
            r.setSingleLine(true);
            row.addView(r, new LinearLayout.LayoutParams(ui.dp(30), -2));
        }
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(ui.icon(pkg));
        row.addView(icon, new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)));

        LinearLayout mid = ui.vbox();
        mid.setPadding(ui.dp(14), 0, ui.dp(12), 0);
        TextView name = ui.text(ui.label(pkg), 15, ui.text, false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        mid.addView(name);
        View bar = ui.bar(frac, color, 6);
        ((LinearLayout.LayoutParams) bar.getLayoutParams()).topMargin = ui.dp(ui.wavy() ? 2 : 7);
        mid.addView(bar);
        row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView val = ui.text(value, 14, ui.text2, false);
        val.setSingleLine(true);
        val.setGravity(Gravity.END);
        row.addView(val, new LinearLayout.LayoutParams(rowValuePx > 0 ? rowValuePx : ui.dp(64), -2));
        return row;
    }
}
