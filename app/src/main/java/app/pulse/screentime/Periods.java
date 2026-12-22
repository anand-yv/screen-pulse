package app.pulse.screentime;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.Map;

/** Works out which dates a Day / Week / Month / Quarter / Year view covers and how its bars split. */
final class Periods {

    static final int DAY = 0, WEEK = 1, MONTH = 2, QUARTER = 3, YEAR = 4, CUSTOM = 5;
    static final String[] NAMES = {"Day", "Week", "Month", "Quarter", "Year", "Custom"};

    /** One screen of the chart: the whole period plus the bars inside it. */
    static final class Period {
        String label;
        int startKey, endKey;     // inclusive range the headline covers
        int chartMin, chartMax;   // range the bars cover
        int n, defSel, skip;
        int barDays = 1;          // days covered by one bar
        int[] bs, be;             // bucket start/end keys
        String[] bl, bf;          // short (axis) and full (header) labels
    }

    static Period build(int r, int off, boolean sundayFirst) {
        Period p = new Period();
        Calendar today = Calendar.getInstance();
        Calendar s = (Calendar) today.clone();
        zero(s);
        Locale loc = Locale.getDefault();
        SimpleDateFormat dow = new SimpleDateFormat("EEE", loc);
        SimpleDateFormat dm = new SimpleDateFormat("d MMM", loc);
        SimpleDateFormat full = new SimpleDateFormat("EEE, d MMM", loc);

        switch (r) {
            case DAY: {
                s.add(Calendar.DAY_OF_YEAR, -off);
                p.n = 7;
                p.skip = 1;
                p.defSel = 6;
                alloc(p);
                for (int i = 0; i < 7; i++) {
                    Calendar x = (Calendar) s.clone();
                    x.add(Calendar.DAY_OF_YEAR, i - 6);
                    p.bs[i] = p.be[i] = Collector.key(x);
                    p.bl[i] = dow.format(x.getTime());
                    p.bf[i] = full.format(x.getTime());
                }
                p.label = off == 0 ? "Today" : full.format(s.getTime());
                p.startKey = p.endKey = p.bs[6];
                break;
            }
            case WEEK: {
                int d = sundayFirst ? s.get(Calendar.DAY_OF_WEEK) - 1
                        : (s.get(Calendar.DAY_OF_WEEK) + 5) % 7;
                s.add(Calendar.DAY_OF_YEAR, -d - 7 * off);
                p.n = 7;
                p.skip = 1;
                p.defSel = -1;
                alloc(p);
                for (int i = 0; i < 7; i++) {
                    Calendar x = (Calendar) s.clone();
                    x.add(Calendar.DAY_OF_YEAR, i);
                    p.bs[i] = p.be[i] = Collector.key(x);
                    p.bl[i] = dow.format(x.getTime());
                    p.bf[i] = full.format(x.getTime());
                }
                Calendar e = (Calendar) s.clone();
                e.add(Calendar.DAY_OF_YEAR, 6);
                p.label = off == 0 ? "This week" : dm.format(s.getTime()) + " – " + dm.format(e.getTime());
                p.startKey = p.bs[0];
                p.endKey = p.bs[6];
                break;
            }
            case MONTH: {
                s.set(Calendar.DAY_OF_MONTH, 1);
                s.add(Calendar.MONTH, -off);
                p.n = s.getActualMaximum(Calendar.DAY_OF_MONTH);
                p.skip = 5;
                p.defSel = -1;
                alloc(p);
                for (int i = 0; i < p.n; i++) {
                    Calendar x = (Calendar) s.clone();
                    x.add(Calendar.DAY_OF_YEAR, i);
                    p.bs[i] = p.be[i] = Collector.key(x);
                    p.bl[i] = String.valueOf(i + 1);
                    p.bf[i] = full.format(x.getTime());
                }
                p.label = new SimpleDateFormat("MMMM yyyy", loc).format(s.getTime());
                p.startKey = p.bs[0];
                p.endKey = p.bs[p.n - 1];
                break;
            }
            case QUARTER: {
                s.set(Calendar.DAY_OF_MONTH, 1);
                s.set(Calendar.MONTH, (today.get(Calendar.MONTH) / 3) * 3);
                s.add(Calendar.MONTH, -3 * off);
                Calendar e = (Calendar) s.clone();
                e.add(Calendar.MONTH, 3);
                e.add(Calendar.DAY_OF_YEAR, -1);
                int days = (int) Math.round((e.getTimeInMillis() - s.getTimeInMillis()) / 86400000.0) + 1;
                p.n = (days + 6) / 7;
                p.skip = 3;
                p.defSel = -1;
                alloc(p);
                for (int i = 0; i < p.n; i++) {
                    Calendar x = (Calendar) s.clone();
                    x.add(Calendar.DAY_OF_YEAR, i * 7);
                    Calendar y = (Calendar) x.clone();
                    y.add(Calendar.DAY_OF_YEAR, 6);
                    if (y.after(e)) y = (Calendar) e.clone();
                    p.bs[i] = Collector.key(x);
                    p.be[i] = Collector.key(y);
                    p.bl[i] = dm.format(x.getTime());
                    p.bf[i] = dm.format(x.getTime()) + " – " + dm.format(y.getTime());
                }
                p.label = "Q" + (s.get(Calendar.MONTH) / 3 + 1) + " " + s.get(Calendar.YEAR);
                p.startKey = p.bs[0];
                p.endKey = Collector.key(e);
                break;
            }
            default: { // YEAR
                s.set(Calendar.MONTH, 0);
                s.set(Calendar.DAY_OF_MONTH, 1);
                s.add(Calendar.YEAR, -off);
                p.n = 12;
                p.skip = 1;
                p.defSel = -1;
                alloc(p);
                SimpleDateFormat mon = new SimpleDateFormat("MMM", loc);
                SimpleDateFormat monFull = new SimpleDateFormat("MMMM yyyy", loc);
                for (int i = 0; i < 12; i++) {
                    Calendar x = (Calendar) s.clone();
                    x.add(Calendar.MONTH, i);
                    Calendar y = (Calendar) x.clone();
                    y.set(Calendar.DAY_OF_MONTH, y.getActualMaximum(Calendar.DAY_OF_MONTH));
                    p.bs[i] = Collector.key(x);
                    p.be[i] = Collector.key(y);
                    String m = mon.format(x.getTime());
                    p.bl[i] = m.substring(0, 1).toUpperCase(loc);
                    p.bf[i] = monFull.format(x.getTime());
                }
                p.label = String.valueOf(s.get(Calendar.YEAR));
                p.startKey = p.bs[0];
                p.endKey = p.be[11];
            }
        }
        p.barDays = r == QUARTER ? 7 : r == YEAR ? 30 : 1;
        p.chartMin = p.bs[0];
        p.chartMax = p.be[p.n - 1];
        return p;
    }

    /** A user-picked range: one bar per day up to 31 days, otherwise one bar per week. */
    static Period buildCustom(int a, int b) {
        Period p = new Period();
        Locale loc = Locale.getDefault();
        SimpleDateFormat dm = new SimpleDateFormat("d MMM", loc);
        SimpleDateFormat full = new SimpleDateFormat("EEE, d MMM", loc);
        Calendar s = fromKey(a), e = fromKey(b);
        int days = (int) Math.round((e.getTimeInMillis() - s.getTimeInMillis()) / 86400000.0) + 1;
        boolean daily = days <= 31;
        p.barDays = daily ? 1 : 7;
        p.n = daily ? days : (days + 6) / 7;
        p.skip = daily ? Math.max(1, (p.n + 5) / 6) : Math.max(1, (p.n + 5) / 6);
        p.defSel = -1;
        alloc(p);
        for (int i = 0; i < p.n; i++) {
            Calendar x = (Calendar) s.clone();
            x.add(Calendar.DAY_OF_YEAR, i * p.barDays);
            Calendar y = (Calendar) x.clone();
            y.add(Calendar.DAY_OF_YEAR, p.barDays - 1);
            if (y.after(e)) y = (Calendar) e.clone();
            p.bs[i] = Collector.key(x);
            p.be[i] = Collector.key(y);
            p.bl[i] = daily ? String.valueOf(x.get(Calendar.DAY_OF_MONTH)) : dm.format(x.getTime());
            p.bf[i] = daily ? full.format(x.getTime()) : dm.format(x.getTime()) + " – " + dm.format(y.getTime());
        }
        p.label = dm.format(s.getTime()) + " – " + dm.format(e.getTime());
        p.startKey = a;
        p.endKey = b;
        p.chartMin = a;
        p.chartMax = b;
        return p;
    }

    /** Sums per-day totals into the period's bars. */
    static float[] values(Period p, Map<Integer, Long> days) {
        float[] v = new float[p.n];
        for (int i = 0; i < p.n; i++) {
            for (Map.Entry<Integer, Long> e : days.entrySet()) {
                if (e.getKey() >= p.bs[i] && e.getKey() <= p.be[i]) v[i] += e.getValue();
            }
        }
        return v;
    }

    static Calendar fromKey(int key) {
        Calendar c = Calendar.getInstance();
        c.clear();
        c.set(key / 10000, (key / 100) % 100 - 1, key % 100);
        return c;
    }

    static int keyAdd(int key, int days) {
        Calendar c = fromKey(key);
        c.add(Calendar.DAY_OF_YEAR, days);
        return Collector.key(c);
    }

    static int keyDaysAgo(int n) {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_YEAR, -n);
        return Collector.key(c);
    }

    private static void alloc(Period p) {
        p.bs = new int[p.n];
        p.be = new int[p.n];
        p.bl = new String[p.n];
        p.bf = new String[p.n];
    }

    private static void zero(Calendar c) {
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
    }

    private Periods() {
    }
}
