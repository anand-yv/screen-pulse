package app.pulse.screentime;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Collection;

/**
 * Remembers each app's name and icon while it is installed, so its history still reads
 * "Instagram" with its icon after the app is uninstalled.
 */
final class AppCache {

    private static final String PREFS = "appnames";
    private static final int PX = 96;

    private AppCache() {
    }

    static boolean installed(Context ctx, String pkg) {
        try {
            ctx.getPackageManager().getApplicationInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** Saves name + icon for every package in `pkgs` that is installed now and not yet saved. */
    static void remember(Context ctx, Collection<String> pkgs) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, 0);
        PackageManager pm = ctx.getPackageManager();
        File dir = new File(ctx.getFilesDir(), "icons");
        dir.mkdirs();
        SharedPreferences.Editor ed = sp.edit();
        for (String pkg : pkgs) {
            File f = new File(dir, pkg + ".png");
            if (sp.contains(pkg) && f.exists()) continue;
            try {
                ed.putString(pkg, pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString());
                Drawable d = pm.getApplicationIcon(pkg);
                Bitmap b = Bitmap.createBitmap(PX, PX, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(b);
                d.setBounds(0, 0, PX, PX);
                d.draw(c);
                try (FileOutputStream o = new FileOutputStream(f)) {
                    b.compress(Bitmap.CompressFormat.PNG, 100, o);
                }
            } catch (Exception ignored) {
                // not installed (or unreadable): nothing to remember
            }
        }
        ed.apply();
    }

    static String name(Context ctx, String pkg) {
        return ctx.getSharedPreferences(PREFS, 0).getString(pkg, null);
    }

    static Drawable icon(Context ctx, String pkg) {
        File f = new File(new File(ctx.getFilesDir(), "icons"), pkg + ".png");
        if (!f.exists()) return null;
        Bitmap b = BitmapFactory.decodeFile(f.getPath());
        return b == null ? null : new BitmapDrawable(ctx.getResources(), b);
    }

    /** Deletes saved names/icons for apps that have no history any more, so the cache cannot grow without bound. */
    static void prune(Context ctx, java.util.Set<String> keep) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, 0);
        SharedPreferences.Editor ed = sp.edit();
        for (String pkg : new java.util.ArrayList<>(sp.getAll().keySet())) {
            if (!keep.contains(pkg)) ed.remove(pkg);
        }
        ed.apply();
        File[] fs = new File(ctx.getFilesDir(), "icons").listFiles();
        if (fs == null) return;
        for (File f : fs) {
            String n = f.getName();
            if (!n.endsWith(".png") || !keep.contains(n.substring(0, n.length() - 4))) f.delete();
        }
    }

    /** Forget everything (used by Clear history, so removed apps leave no trace). */
    static void clear(Context ctx) {
        ctx.getSharedPreferences(PREFS, 0).edit().clear().apply();
        File[] fs = new File(ctx.getFilesDir(), "icons").listFiles();
        if (fs != null) for (File f : fs) f.delete();
    }
}
