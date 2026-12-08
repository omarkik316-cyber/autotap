package com.autotap3;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** الإعدادات والسجل. */
final class Store {

    private Store() {
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("cfg", Context.MODE_PRIVATE);
    }

    /** لاحقة مفاتيح الخروج. الدخول بدون لاحقة. */
    static String sfx(int slot) {
        return slot == 1 ? "2" : "";
    }

    static String slotName(int slot) {
        return slot == 1 ? "الخروج" : "الدخول";
    }

    static Engine.Config config(Context ctx, int slot) {
        SharedPreferences p = prefs(ctx);
        String s = sfx(slot);
        Engine.Config c = new Engine.Config();
        c.pkg = p.getString("pkg", "").trim();
        c.button = p.getString("button" + s, "");
        c.success = p.getString("success" + s, "");
        c.which = p.getInt("which" + s, 0);
        c.region = region(p.getString("region" + s, ""));
        c.point = point(p.getString("point" + s, ""));
        c.pointDelay = p.getInt("pointDelay", 3);
        c.preTapDelay = p.getInt("preTapDelay", 1);
        // الماكرو فيه لمساتك كلها، فما يحتاج لمسة تنبيه منا
        c.primeTap = p.getBoolean("primeTap", true) && p.getString("macro" + s, "").isEmpty();
        c.tries = p.getInt("tries", 3);
        c.waitButton = p.getInt("waitButton", 60);
        c.waitSuccess = p.getInt("waitSuccess", 30);
        c.retryGap = p.getInt("retryGap", 6);
        return c;
    }

    static int[] region(String s) {
        if (s == null) return null;
        String[] a = s.split(",");
        if (a.length != 4) return null;
        try {
            return new int[]{Integer.parseInt(a[0].trim()), Integer.parseInt(a[1].trim()),
                    Integer.parseInt(a[2].trim()), Integer.parseInt(a[3].trim())};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static int[] point(String s) {
        if (s == null) return null;
        String[] a = s.split(",");
        if (a.length != 2) return null;
        try {
            return new int[]{Integer.parseInt(a[0].trim()), Integer.parseInt(a[1].trim())};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static synchronized void log(Context ctx, String msg) {
        SharedPreferences p = prefs(ctx);
        String line = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date()) + "  " + msg + "\n";
        String all = p.getString("log", "") + line;
        if (all.length() > 8000) all = all.substring(all.length() - 8000);
        p.edit().putString("log", all).commit();
    }
}
