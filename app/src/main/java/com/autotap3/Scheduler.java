package com.autotap3;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/** جدولة الموعد القادم بمنبه أندرويد الدقيق. */
final class Scheduler {

    private static final int RC_ALARM = 7;
    private static final int RC_SHOW = 8;
    private static final int RC_TEST = 17;

    private Scheduler() {
    }

    /** وقت الموعد القادم لهذي الخانة، أو -1 إذا فات ومو يومي. */
    static long nextFor(SharedPreferences p, int slot, long now) {
        String s = Store.sfx(slot);
        boolean daily = p.getBoolean("daily", true);
        Calendar c = Calendar.getInstance();
        if (!daily) {
            c.set(Calendar.YEAR, p.getInt("year", c.get(Calendar.YEAR)));
            c.set(Calendar.MONTH, p.getInt("month", c.get(Calendar.MONTH)));
            c.set(Calendar.DAY_OF_MONTH, p.getInt("day", c.get(Calendar.DAY_OF_MONTH)));
        }
        c.set(Calendar.HOUR_OF_DAY, p.getInt("hour" + s, slot == 1 ? 16 : 8));
        c.set(Calendar.MINUTE, p.getInt("minute" + s, 0));
        c.set(Calendar.SECOND, p.getInt("second" + s, 0));
        c.set(Calendar.MILLISECOND, 0);
        long t = c.getTimeInMillis();
        if (daily) {
            while (t <= now + 3000) {
                c.add(Calendar.DAY_OF_MONTH, 1);
                t = c.getTimeInMillis();
            }
            return t;
        }
        return t > now + 3000 ? t : -1;
    }

    private static PendingIntent alarmIntent(Context ctx, long at) {
        Intent i = new Intent(ctx, AlarmReceiver.class).putExtra("at", at);
        return PendingIntent.getBroadcast(ctx, RC_ALARM, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static String schedule(Context ctx) {
        return schedule(ctx, false);
    }

    /** يحسب الموعد القادم ويضبط المنبه. يرجع وصف للحالة. quiet = بدون كتابة في السجل. */
    static String schedule(Context ctx, boolean quiet) {
        SharedPreferences p = Store.prefs(ctx);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        am.cancel(alarmIntent(ctx, 0));
        if (!p.getBoolean("armed", false)) return "ما فيه موعد مجدول";

        long now = System.currentTimeMillis();
        long best = -1;
        int slot = 0;
        for (int s = 0; s <= 1; s++) {
            if (s == 1 && !p.getBoolean("outOn", false)) continue;
            long t = nextFor(p, s, now);
            if (t > 0 && (best < 0 || t < best)) {
                best = t;
                slot = s;
            }
        }
        if (best < 0) {
            stopGuard(guardFile(), true);
            p.edit().putBoolean("armed", false).remove("next").commit();
            Store.log(ctx, "ما بقي موعد قادم");
            return "ما بقي موعد قادم";
        }
        long prev = p.getLong("next", 0);
        p.edit().putLong("next", best).putInt("nextSlot", slot).commit();
        if (!quiet || prev != best) startGuard(ctx, guardFile(), best, "", true);

        PendingIntent op = alarmIntent(ctx, best);
        if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, best, op);
            Store.log(ctx, "تنبيه: إذن المنبهات الدقيقة مو مفعّل فالموعد ممكن يتأخر. اضغط «طلب الصلاحيات بالروت»");
        } else {
            PendingIntent show = PendingIntent.getActivity(ctx, RC_SHOW, new Intent(ctx, MainActivity.class),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            am.setAlarmClock(new AlarmManager.AlarmClockInfo(best, show), op);
        }
        String msg = "مجدول " + Store.slotName(slot) + ": " + fmt(best);
        if (!quiet) Store.log(ctx, msg);
        return msg;
    }

    /** منبه تجربة منفصل ما يأثر على الجدولة الأساسية. */
    static long testIn(Context ctx, int slot, long delayMs) {
        long at = System.currentTimeMillis() + delayMs;
        Intent i = new Intent(ctx, AlarmReceiver.class).putExtra("test", true).putExtra("slot", slot).putExtra("at", at);
        PendingIntent op = PendingIntent.getBroadcast(ctx, RC_TEST, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, op);
        } else {
            PendingIntent show = PendingIntent.getActivity(ctx, RC_SHOW, new Intent(ctx, MainActivity.class),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            am.setAlarmClock(new AlarmManager.AlarmClockInfo(at, show), op);
        }
        Store.log(ctx, "تجربة الجدولة: " + fmt(at));
        startGuard(ctx, testFile(), at, "--ez test true --ei slot " + slot, false);
        return at;
    }

    static void disarm(Context ctx) {
        Store.prefs(ctx).edit().putBoolean("armed", false).remove("next").commit();
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        am.cancel(alarmIntent(ctx, 0));
        stopGuard(guardFile(), true);
    }

    // ---------------------------------------------------------------- المؤقت الاحتياطي بالروت
    // بعض الجوالات (نوبيا وغيرها) تقفل التطبيق لما تنطفي الشاشة وتضيع منبهاته.
    // هذا مؤقت يشتغل بالروت برا التطبيق: يصحّي الجوال قبل الموعد بعشر دقايق بمنبه الساعة الداخلية،
    // ويمسكه صاحي آخر عشر دقايق بس، ووقت الموعد يشغّل خدمة التنفيذ بنفسه.

    // لكل ملف (أساسي أو عمل) ملفاته الخاصة عشان ما يتداخلون
    private static String userTag() {
        int u = Root.user();
        return u == 0 ? "" : "_u" + u;
    }

    static String guardFile() {
        return "/data/local/tmp/autotap3" + userTag() + ".next";
    }

    static String testFile() {
        return "/data/local/tmp/autotap3" + userTag() + ".test";
    }
    private static final String RTC = "/sys/class/rtc/rtc0/wakealarm";

    private static String lockName(String file) {
        return (file.endsWith("test") ? "autotap3_test" : "autotap3_next") + userTag();
    }

    static void startGuard(Context ctx, String file, long atMs, String extras, boolean rtc) {
        final Context app = ctx.getApplicationContext();
        final String pkg = app.getPackageName();
        new Thread(() -> {
            long t = atMs / 1000;
            long now = System.currentTimeMillis() / 1000;
            String wl = lockName(file);
            String am = (Build.VERSION.SDK_INT >= 26 ? "am start-foreground-service " : "am startservice ")
                    + Root.userArg().trim();
            String tok = String.valueOf(atMs);
            String loop = "while [ \"$(cat " + file + " 2>/dev/null)\" = " + tok + " ]; do"
                    + " left=$((" + t + " - $(date +%s)));"
                    + " [ $left -le 0 ] && break;"
                    + " if [ $left -le 600 ]; then echo " + wl + " > /sys/power/wake_lock; sleep 1; else sleep 20; fi;"
                    + " done;"
                    + " if [ \"$(cat " + file + " 2>/dev/null)\" = " + tok + " ] && [ $(date +%s) -lt " + (t + 300) + " ]; then"
                    + " " + am + " -n " + pkg + "/.RunService --el at " + atMs + " --ez guard true " + extras + " >/dev/null 2>&1;"
                    + " fi;"
                    + " echo " + wl + " > /sys/power/wake_unlock";
            StringBuilder sh = new StringBuilder();
            sh.append("echo ").append(tok).append(" > ").append(file).append('\n');
            long wakeIn = (t - 600) - now;
            if (rtc) {
                sh.append("echo 0 > ").append(RTC).append(" 2>/dev/null\n");
                if (wakeIn > 60) sh.append("echo +").append(wakeIn).append(" > ").append(RTC).append(" 2>/dev/null\n");
            }
            sh.append("setsid sh -c '").append(loop).append("' </dev/null >/dev/null 2>&1 &\n");
            sh.append("echo GUARD_OK\n");
            if (rtc && wakeIn > 60) sh.append("echo RTC=$(cat ").append(RTC).append(" 2>/dev/null)\n");
            String out = Root.run(sh.toString(), 20000);
            if (!out.contains("GUARD_OK")) {
                Store.log(app, "ما اشتغل المؤقت الاحتياطي (يحتاج روت)");
                return;
            }
            String rtcState = "";
            if (rtc && wakeIn > 60) {
                rtcState = out.matches("(?s).*RTC=\\d+.*") ? "، ومنبه الساعة الداخلية مضبوط قبل الموعد بعشر دقايق"
                        : "، بس منبه الساعة الداخلية ما انضبط";
            }
            Store.log(app, "المؤقت الاحتياطي بالروت شغال" + rtcState);
        }, "autotap3-guard").start();
    }

    static void stopGuard(String file, boolean rtc) {
        final String wl = lockName(file);
        new Thread(() -> Root.run("rm -f " + file + "\necho " + wl + " > /sys/power/wake_unlock 2>/dev/null"
                + (rtc ? "\necho 0 > " + RTC + " 2>/dev/null" : ""), 15000), "autotap3-guard-stop").start();
    }

    static String fmt(long t) {
        return new SimpleDateFormat("yyyy-MM-dd  hh:mm:ss a", Locale.US).format(new Date(t));
    }

    static String until(long t) {
        long m = Math.max(0, (t - System.currentTimeMillis()) / 60000);
        long d = m / 1440, h = (m % 1440) / 60, mm = m % 60;
        StringBuilder sb = new StringBuilder("بعد ");
        if (d > 0) sb.append(d).append(" يوم و ");
        if (d > 0 || h > 0) sb.append(h).append(" ساعة و ");
        sb.append(mm).append(" دقيقة");
        return sb.toString();
    }
}
