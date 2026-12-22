package app.pulse.screentime;

import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Reads Android's short-lived usage events and copies per-day, per-app totals into our own
 * database, so history can grow past what the system keeps (about a week).
 */
final class Collector {

    private static final int LOOKBACK_DAYS = 9;

    static int key(Calendar c) {
        return c.get(Calendar.YEAR) * 10000 + (c.get(Calendar.MONTH) + 1) * 100
                + c.get(Calendar.DAY_OF_MONTH);
    }

    static void sync(Context ctx) {
        UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
        if (usm == null) return;
        Store store = new Store(ctx);
        Set<String> skip = homePackages(ctx);

        long now = System.currentTimeMillis();
        Calendar day = Calendar.getInstance();
        day.set(Calendar.HOUR_OF_DAY, 0);
        day.set(Calendar.MINUTE, 0);
        day.set(Calendar.SECOND, 0);
        day.set(Calendar.MILLISECOND, 0);

        android.content.SharedPreferences sp = ctx.getSharedPreferences(Ui.PREFS, 0);
        // Older versions left Screen Pulse out of the history. Add its own usage back once,
        // without touching any other app's numbers.
        boolean backfill = !sp.getBoolean("selfBackfill", false);
        String self = ctx.getPackageName();

        for (int i = 0; i <= LOOKBACK_DAYS; i++) {
            long start = day.getTimeInMillis();
            Calendar next = (Calendar) day.clone();
            next.add(Calendar.DAY_OF_YEAR, 1);
            long end = Math.min(next.getTimeInMillis(), now);
            int k = key(day);
            // Finished days are final once saved; only today and yesterday get refreshed.
            if (i <= 1 || !store.hasDay(k)) {
                Map<String, Long> m = compute(usm, start, end, skip);
                if (i <= 1) {
                    // Android forgets an app's usage once it is uninstalled. Keep what we already
                    // saved for such apps instead of letting the refresh wipe their last two days.
                    for (Map.Entry<String, Long> old : store.dayMap(k).entrySet()) {
                        if (AppCache.installed(ctx, old.getKey())) continue;
                        Long now2 = m.get(old.getKey());
                        if (now2 == null || now2 < old.getValue()) m.put(old.getKey(), old.getValue());
                    }
                    if (i == 0) AppCache.remember(ctx, m.keySet());
                }
                if (i <= 1 || !m.isEmpty()) store.replaceDay(k, m);
            } else if (backfill) {
                Long mine = compute(usm, start, end, skip).get(self);
                if (mine != null && mine >= 1000) store.upsert(k, self, mine);
            }
            day.add(Calendar.DAY_OF_YEAR, -1);
        }
        if (backfill) sp.edit().putBoolean("selfBackfill", true).apply();
        sp.edit().putLong(Ui.K_SYNCED, System.currentTimeMillis()).apply();
        AppCache.prune(ctx, store.packages());
        store.close();
    }

    private static Map<String, Long> compute(UsageStatsManager usm, long start, long end,
                                             Set<String> skip) {
        Map<String, Long> totals = new HashMap<>();
        Map<String, Long> open = new HashMap<>();
        UsageEvents events = usm.queryEvents(start, end);
        UsageEvents.Event e = new UsageEvents.Event();
        while (events.hasNextEvent()) {
            events.getNextEvent(e);
            String p = e.getPackageName();
            long t = e.getTimeStamp();
            switch (e.getEventType()) {
                case UsageEvents.Event.ACTIVITY_RESUMED:
                    if (!skip.contains(p) && !open.containsKey(p)) open.put(p, t);
                    break;
                case UsageEvents.Event.ACTIVITY_PAUSED:
                    Long s = open.remove(p);
                    if (s != null) add(totals, p, t - s);
                    break;
                case UsageEvents.Event.SCREEN_NON_INTERACTIVE:
                case UsageEvents.Event.DEVICE_SHUTDOWN:
                    for (Map.Entry<String, Long> o : open.entrySet()) add(totals, o.getKey(), t - o.getValue());
                    open.clear();
                    break;
                default:
            }
        }
        for (Map.Entry<String, Long> o : open.entrySet()) add(totals, o.getKey(), end - o.getValue());
        return totals;
    }

    private static void add(Map<String, Long> m, String p, long ms) {
        if (ms <= 0) return;
        Long old = m.get(p);
        m.put(p, (old == null ? 0 : old) + ms);
    }

    /** Launchers are "foreground" whenever you're on the home screen, so leave them out. */
    private static Set<String> homePackages(Context ctx) {
        Set<String> s = new HashSet<>();
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        for (ResolveInfo r : ctx.getPackageManager().queryIntentActivities(home, PackageManager.MATCH_ALL)) {
            s.add(r.activityInfo.packageName);
        }
        return s;
    }

    private Collector() {
    }
}
