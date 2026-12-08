package com.autotap4;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/** يضبط المنبه الدقيق للموعد القادم. */
final class Scheduler {

    private Scheduler() {
    }

    static long nextFor(SharedPreferences p, int slot, long now) {
        String s = Prefs.sfx(slot);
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

    private static PendingIntent pi(Context ctx, long at) {
        return PendingIntent.getBroadcast(ctx, 7, new Intent(ctx, Alarm.class).putExtra("at", at),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static String schedule(Context ctx, boolean quiet) {
        SharedPreferences p = Prefs.get(ctx);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        am.cancel(pi(ctx, 0));
        if (!p.getBoolean("armed", false)) return "ما فيه موعد مجدول";
        long now = System.currentTimeMillis(), best = -1;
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
            p.edit().putBoolean("armed", false).remove("next").commit();
            if (!quiet) Prefs.log(ctx, "ما بقي موعد قادم");
            return "ما بقي موعد قادم";
        }
        p.edit().putLong("next", best).putInt("nextSlot", slot).commit();
        if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, best, pi(ctx, best));
            Prefs.log(ctx, "⚠️ إذن المنبهات الدقيقة مقفل، الموعد ممكن يتأخر");
        } else {
            PendingIntent show = PendingIntent.getActivity(ctx, 8, new Intent(ctx, MainActivity.class),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            am.setAlarmClock(new AlarmManager.AlarmClockInfo(best, show), pi(ctx, best));
        }
        String msg = "مجدول " + Prefs.name(slot) + ": " + fmt(best);
        if (!quiet) Prefs.log(ctx, msg);
        return msg;
    }

    static void disarm(Context ctx) {
        Prefs.get(ctx).edit().putBoolean("armed", false).remove("next").commit();
        ((AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE)).cancel(pi(ctx, 0));
    }

    static String fmt(long t) {
        return new SimpleDateFormat("yyyy-MM-dd  hh:mm:ss a", Locale.US).format(new Date(t));
    }

    static String until(long t) {
        long m = Math.max(0, (t - System.currentTimeMillis()) / 60000);
        long d = m / 1440, h = (m % 1440) / 60, mm = m % 60;
        return "بعد " + (d > 0 ? d + " يوم و " : "") + (d > 0 || h > 0 ? h + " ساعة و " : "") + mm + " دقيقة";
    }

    /** يوصله المنبه ويشغّل الموعد. */
    public static class Alarm extends BroadcastReceiver {
        @Override
        public void onReceive(Context ctx, Intent i) {
            RunService.start(ctx, new Intent(ctx, RunService.class).putExtra("at", i.getLongExtra("at", -1)));
        }
    }

    /** يرجع يضبط المنبه بعد إعادة التشغيل أو التحديث أو تغيير الوقت. */
    public static class Boot extends BroadcastReceiver {
        @Override
        public void onReceive(Context ctx, Intent i) {
            if (Prefs.get(ctx).getBoolean("armed", false)) schedule(ctx, true);
            if (!TapService.on()) {
                // بعد إعادة التشغيل: إذا الجوال طفى الخدمة، نرجّعها بالروت (لو موجود)
                final PendingResult pr = goAsync();
                final Context app = ctx.getApplicationContext();
                new Thread(() -> {
                    try {
                        android.os.SystemClock.sleep(8000);
                        if (!TapService.on() && Root.available() && Root.enableService(app)) {
                            Prefs.log(app, "رجّعت تشغيل خدمة الضغط بعد إعادة التشغيل");
                        }
                    } finally {
                        pr.finish();
                    }
                }).start();
            }
        }
    }
}
