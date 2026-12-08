package com.autotap4;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.DisplayMetrics;

/** يشغّل الموعد: يصحّي الشاشة، يفتح القفل والتطبيق، ويضغط عن طريق خدمة الضغط. */
public class RunService extends Service {

    static volatile boolean cancelled;
    private static volatile boolean running;

    static final class Cancelled extends RuntimeException {
        Cancelled() {
            super("تم الإلغاء");
        }
    }

    static boolean isRunning() {
        return running;
    }

    static void start(Context ctx, Intent i) {
        if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
        else ctx.startService(i);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startFg();
        long at = intent != null ? intent.getLongExtra("at", 0) : 0;
        int slot = intent != null ? intent.getIntExtra("slot", 0) : 0;
        boolean check = intent != null && intent.getBooleanExtra("check", false);
        if (at != 0) {
            SharedPreferences p = Prefs.get(this);
            if (!p.getBoolean("armed", false) || at != p.getLong("next", 0)) {
                Prefs.log(this, "منبه قديم أو ملغي، تجاهلته");
                if (!running) finish();
                return START_NOT_STICKY;
            }
            slot = p.getInt("nextSlot", 0);
            check = false;
            Prefs.log(this, "⏰ حان موعد " + Prefs.name(slot));
            Scheduler.schedule(this, false);
        }
        if (running) {
            Prefs.log(this, "فيه تشغيل شغال، تجاهلت الطلب");
            return START_NOT_STICKY;
        }
        running = true;
        cancelled = false;
        final int s = slot;
        final boolean c = check;
        new Thread(() -> work(s, c), "autotap4").start();
        return START_NOT_STICKY;
    }

    @SuppressWarnings("deprecation")
    private void work(int slot, boolean check) {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        boolean wasOff = !pm.isInteractive();
        PowerManager.WakeLock wl = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                | PowerManager.ACQUIRE_CAUSES_WAKEUP | PowerManager.ON_AFTER_RELEASE, "autotap4:run");
        wl.acquire(5 * 60 * 1000L);
        String msg;
        boolean good;
        Runner.Result r = null;
        try {
            r = execute(slot, check);
            msg = message(r);
            good = r == Runner.Result.CONFIRMED || r == Runner.Result.FOUND_ONLY || r == Runner.Result.TAPPED_NO_CHECK;
        } catch (Cancelled e) {
            msg = "تم الإلغاء";
            good = true;
        } catch (Throwable e) {
            msg = "❌ " + e.getMessage();
            good = false;
        }
        SharedPreferences p = Prefs.get(this);
        TapService s = TapService.instance;
        boolean pressed = r == Runner.Result.CONFIRMED || r == Runner.Result.NOT_CONFIRMED || r == Runner.Result.TAPPED_NO_CHECK;
        if (pressed && p.getBoolean("close", true)) {
            SystemClock.sleep(2500);
            if (s != null) s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
            else if (Root.available()) Root.run("input keyevent KEYCODE_HOME", 10000);
        }
        if (wl.isHeld()) wl.release();
        if (wasOff && p.getBoolean("sleepAfter", true)) {
            SystemClock.sleep(check ? 6000 : 800);
            if (s != null && Build.VERSION.SDK_INT >= 28) s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN);
            else if (Root.available()) Root.run("input keyevent KEYCODE_SLEEP", 10000);
        }
        Prefs.log(this, msg);
        notifyResult(Prefs.name(slot) + (check ? " (فحص)" : ""), msg, !good);
        running = false;
        finish();
    }

    private Runner.Result execute(int slot, boolean check) {
        SharedPreferences p = Prefs.get(this);
        Runner.Config c = Prefs.config(this, slot);
        c.checkOnly = check;
        if (c.pkg.isEmpty()) throw new IllegalStateException("اختر التطبيق أول");
        if (Norm.norm(c.button).isEmpty() && c.point == null) {
            throw new IllegalStateException("اكتب نص زر " + Prefs.name(slot) + " أو حدد مكانه");
        }
        final long user = p.getLong("user", -1);

        TapService s = TapService.instance;
        if (s == null && Root.available()) {
            // بعض الجوالات تطفي خدمة إمكانية الوصول لحالها، نرجّعها بالروت
            Prefs.log(this, "خدمة الضغط مطفية، أشغّلها بالروت");
            Root.enableService(this);
            for (int i = 0; i < 100 && TapService.instance == null; i++) SystemClock.sleep(100);
            s = TapService.instance;
        }
        final boolean wantLsp = p.getBoolean("lsposed", false);
        if (s == null && !wantLsp) {
            Prefs.log(this, "ما فيه خدمة إمكانية وصول، أجرب إضافة LSPosed");
        }

        unlock(s);
        if (p.getBoolean("restart", false)) {
            if (Root.available()) {
                Root.run("am force-stop --user " + Apps.userId(this, user) + " '" + c.pkg + "'", 10000);
                SystemClock.sleep(500);
            } else {
                Prefs.log(this, "إعادة تشغيل التطبيق تحتاج روت، فتحته بدونها");
            }
        }
        Prefs.log(this, (check ? "فحص بدون ضغط: " : "") + "أفتح " + p.getString("label", c.pkg));
        startActivity(new Intent(this, UnlockActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION
                        | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
                .putExtra("pkg", c.pkg)
                .putExtra("user", user));
        final String pkg = c.pkg;
        final Runnable relaunch = () -> relaunch(pkg, user);
        Runner.Ui base = s != null ? s.ui(this, relaunch) : null;
        if (base == null) {
            // ما فيه إمكانية وصول (مثل داخل ملف العمل): ننتظر الإضافة ترد من داخل التطبيق
            String ping = null;
            long end = SystemClock.elapsedRealtime() + Math.max(10, c.waitApp) * 1000L;
            while (ping == null && SystemClock.elapsedRealtime() < end) {
                SystemClock.sleep(1000);
                if (cancelled) throw new Cancelled();
                ping = Lsp.ping(this, c.pkg, user, 3000);
            }
            if (ping == null) {
                throw new IllegalStateException("ما فيه خدمة ضغط ولا إضافة LSPosed ردت."
                        + " فعّل الخدمة من إعدادات إمكانية الوصول، أو فعّل «ضغطة مجدولة» في LSPosed"
                        + " وعلّم على التطبيق المستهدف في النطاق. (" + Lsp.lastError + ")");
            }
            Prefs.log(this, "أشتغل بإضافة LSPosed بدون إمكانية الوصول: " + ping);
        }
        Runner.Ui ui = base;
        if (base == null || (wantLsp && !check)) {
            ui = new LspUi(this, base, relaunch, c.pkg, user, c.button, c.which);
        }
        return Runner.run(ui, c);
    }

    /** يفتح التطبيق مرة ثانية مباشرة من الخدمة، وإذا ما قدر بالروت. */
    private void relaunch(String pkg, long user) {
        KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        if (km.isKeyguardLocked()) unlock(TapService.instance);
        try {
            if (Apps.launch(this, pkg, user)) return;
        } catch (Exception e) {
            Prefs.log(this, "ما قدرت أفتحه من الخدمة: " + e.getMessage());
        }
        if (Root.available()) {
            int u = Apps.userId(this, user);
            Root.run("am start --user " + u + " -n \"$(cmd package resolve-activity --brief --user " + u
                    + " -c android.intent.category.LAUNCHER '" + pkg + "' | tail -n 1)\"", 15000);
        }
    }

    /** يتأكد إن الشاشة شغالة وقفل السحب مفتوح. */
    private void unlock(TapService s) {
        KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        for (int i = 0; i < 20 && !pm.isInteractive(); i++) SystemClock.sleep(100);
        if (!km.isKeyguardLocked()) return;
        if (km.isKeyguardSecure()) {
            Prefs.log(this, "⚠️ الجوال عليه رمز قفل، والتطبيق ما يقدر يفتحه. شيل الرمز أو خلّه سحب بس");
        }
        startActivity(new Intent(this, UnlockActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION
                        | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS));
        for (int i = 0; i < 30 && km.isKeyguardLocked(); i++) SystemClock.sleep(100);
        if (km.isKeyguardLocked()) {
            // بعض الجوالات تحتاج سحب لفوق
            DisplayMetrics dm = getResources().getDisplayMetrics();
            if (s != null) s.swipe(dm.widthPixels / 2, dm.heightPixels * 8 / 10, dm.widthPixels / 2, dm.heightPixels * 2 / 10, 300);
            for (int i = 0; i < 20 && km.isKeyguardLocked(); i++) SystemClock.sleep(100);
        }
        if (km.isKeyguardLocked() && Root.available()) {
            Root.run("wm dismiss-keyguard", 10000);
            SystemClock.sleep(1000);
        }
        Prefs.log(this, km.isKeyguardLocked() ? "القفل ما انفتح" : "فتحت قفل الشاشة");
    }

    private static String message(Runner.Result r) {
        switch (r) {
            case CONFIRMED:
                return "✅ نجح: ظهرت رسالة النجاح";
            case TAPPED_NO_CHECK:
                return "☑️ ضغطت (ما فيه رسالة نجاح أتأكد منها)";
            case FOUND_ONLY:
                return "🔍 لقيت الزر وعلّمت مكانه بدون ضغط";
            case ALREADY_DONE:
                return "ℹ️ رسالة النجاح ظاهرة من قبل، ما ضغطت";
            case NOT_CONFIRMED:
                return "❌ ضغطت بس ما ظهرت رسالة النجاح";
            default:
                return "❌ ما لقيت التطبيق أو الزر";
        }
    }

    // ---------------------------------------------------------------- الإشعارات

    static void channels(Context c) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new NotificationChannel("run", "التشغيل", NotificationManager.IMPORTANCE_LOW));
            nm.createNotificationChannel(new NotificationChannel("result", "النتائج", NotificationManager.IMPORTANCE_HIGH));
        }
    }

    @SuppressWarnings("deprecation")
    private Notification.Builder builder(String ch) {
        return Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, ch) : new Notification.Builder(this);
    }

    private void startFg() {
        channels(this);
        Notification n = builder("run").setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("ضغطة مجدولة").setContentText("جاري التشغيل...").setOngoing(true).build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(1, n);
    }

    @SuppressWarnings("deprecation")
    private void notifyResult(String title, String text, boolean loud) {
        channels(this);
        PendingIntent open = PendingIntent.getActivity(this, 9, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = builder("result")
                .setSmallIcon(loud ? android.R.drawable.ic_dialog_alert : android.R.drawable.ic_dialog_info)
                .setContentTitle(title).setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(open).setAutoCancel(true);
        if (loud) b.setDefaults(Notification.DEFAULT_ALL).setPriority(Notification.PRIORITY_HIGH);
        ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).notify(loud ? 3 : 2, b.build());
    }

    @SuppressWarnings("deprecation")
    private void finish() {
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
        else stopForeground(true);
        stopSelf();
    }
}
