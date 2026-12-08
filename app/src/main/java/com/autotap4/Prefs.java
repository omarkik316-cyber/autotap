package com.autotap4;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** الإعدادات والسجل. خانة 0 للدخول و 1 للخروج. */
final class Prefs {

    private Prefs() {
    }

    static SharedPreferences get(Context c) {
        return c.getSharedPreferences("cfg", Context.MODE_PRIVATE);
    }

    static String sfx(int slot) {
        return slot == 1 ? "2" : "";
    }

    static String name(int slot) {
        return slot == 1 ? "الخروج" : "الدخول";
    }

    /** أول رقمين في النص (x,y)، مهما كان الفاصل بينهم. */
    static int[] point(String s) {
        if (s == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d+").matcher(s);
        int[] out = new int[2];
        for (int i = 0; i < 2; i++) {
            if (!m.find()) return null;
            try {
                out[i] = Integer.parseInt(m.group());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return out;
    }

    static Runner.Config config(Context ctx, int slot) {
        SharedPreferences p = get(ctx);
        String s = sfx(slot);
        Runner.Config c = new Runner.Config();
        c.pkg = p.getString("pkg", "").trim();
        c.button = p.getString("button" + s, "");
        c.success = p.getString("success" + s, "");
        c.which = p.getInt("which" + s, 0);
        c.point = point(p.getString("point" + s, ""));
        c.waitApp = p.getInt("waitApp", 60);
        c.waitSuccess = p.getInt("waitSuccess", 20);
        c.retryGap = p.getInt("retryGap", 6);
        c.tries = p.getInt("tries", 3);
        c.preTapDelay = p.getInt("preTapDelay", 1);
        return c;
    }

    static synchronized void log(Context ctx, String msg) {
        SharedPreferences p = get(ctx);
        String line = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date()) + "  " + msg + "\n";
        String all = p.getString("log", "") + line;
        if (all.length() > 9000) all = all.substring(all.length() - 9000);
        p.edit().putString("log", all).commit();
    }
}
