package com.autotap3;

import android.app.Notification;
import android.app.KeyguardManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.DisplayMetrics;

/** خدمة تفتح التطبيق وتدور على الزر وتضغطه. */
public class RunService extends Service {

    static volatile boolean cancelled;
    private static volatile boolean running;

    private static final String DUMP = "/data/local/tmp/autotap3.xml";
    private static final String CH_RUN = "run";
    private static final String CH_RESULT = "result";

    static final class Cancelled extends RuntimeException {
        Cancelled() {
            super("تم إلغاء التنفيذ");
        }
    }

    static boolean isRunning() {
        return running;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startFg("جاري التنفيذ...");

        long at = intent != null ? intent.getLongExtra("at", 0) : 0;
        int slot = intent != null ? intent.getIntExtra("slot", 0) : 0;
        boolean check = intent != null && intent.getBooleanExtra("check", false);
        boolean test = intent != null && intent.getBooleanExtra("test", false);

        boolean guard = intent != null && intent.getBooleanExtra("guard", false);
        String via = guard ? " (من المؤقت الاحتياطي)" : " (من منبه أندرويد)";

        if (test) {
            SharedPreferences p = Store.prefs(this);
            if (at == p.getLong("lastTest", 0)) {
                if (!running) finish();
                return START_NOT_STICKY; // وصلت من الطريقين، تكفي مرة
            }
            p.edit().putLong("lastTest", at).commit();
            check = true;
            Store.log(this, "حان موعد تجربة الجدولة (بدون ضغط)" + via);
        } else if (at != 0) {
            SharedPreferences p = Store.prefs(this);
            if (!p.getBoolean("armed", false) || at != p.getLong("next", 0)) {
                if (at != p.getLong("lastFired", 0)) Store.log(this, "منبه قديم أو ملغي، تجاهلته");
                if (!running) finish();
                return START_NOT_STICKY;
            }
            slot = p.getInt("nextSlot", 0);
            check = false;
            p.edit().putLong("lastFired", at).commit();
            Store.log(this, "حان موعد " + Store.slotName(slot) + via);
            Scheduler.schedule(this); // الموعد اللي بعده
        }

        if (running) {
            Store.log(this, "فيه تنفيذ شغال، تجاهلت الطلب الجديد");
            return START_NOT_STICKY;
        }
        running = true;
        cancelled = false;

        final int fSlot = slot;
        final boolean fCheck = check;
        new Thread(() -> work(fSlot, fCheck), "autotap3-run").start();
        return START_NOT_STICKY;
    }

    @SuppressWarnings("deprecation")
    private void work(int slot, boolean check) {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        boolean wasOff = !pm.isInteractive(); // قبل ما يصحيها قفل التشغيل
        PowerManager.WakeLock wl = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                | PowerManager.ACQUIRE_CAUSES_WAKEUP | PowerManager.ON_AFTER_RELEASE, "autotap3:run");
        wl.acquire(10 * 60 * 1000L);
        String msg;
        boolean good;
        try {
            Engine.Result r = execute(slot, check);
            msg = message(r);
            good = r == Engine.Result.CONFIRMED || r == Engine.Result.FOUND_ONLY
                    || r == Engine.Result.TAPPED_NO_CHECK;
        } catch (Cancelled e) {
            msg = "تم إلغاء التنفيذ";
            good = true;
        } catch (Throwable e) {
            msg = "❌ " + e.getMessage();
            good = false;
        } finally {
            if (wl.isHeld()) wl.release();
        }
        if (wasOff && Store.prefs(this).getBoolean("sleepAfter", true)) {
            if (check) SystemClock.sleep(8000); // عشان تلحق تشوف العلامة
            Root.run("input keyevent KEYCODE_SLEEP", 10000);
            Store.log(this, "رجّعت الشاشة مطفية مثل ما كانت");
        }
        Store.log(this, msg);
        notifyResult(Store.slotName(slot) + (check ? " (فحص)" : ""), msg, !good);
        running = false;
        finish();
    }

    private Engine.Result execute(int slot, boolean check) {
        Engine.Config c = Store.config(this, slot);
        c.checkOnly = check;
        if (c.pkg.isEmpty()) throw new IllegalStateException("اختر التطبيق أول");
        if (c.button.trim().isEmpty() && c.point == null) {
            throw new IllegalStateException("اكتب نص زر " + Store.slotName(slot) + " أو حدد مكان الضغطة");
        }
        targetPkg = c.pkg;
        lspWarned = false;
        currentRec = check ? null : Touch.Rec.decode(Store.prefs(this).getString("rec" + Store.sfx(slot), ""));
        currentMacro = check ? null : Macro.decode(Store.prefs(this).getString("macro" + Store.sfx(slot), ""));
        if (!Root.isRoot()) {
            throw new IllegalStateException(Root.user() != 0
                    ? "ما فيه صلاحية روت لملف العمل. في Magisk: الإعدادات ← وضع تعدد المستخدمين ← «بإدارة المالك»"
                    : "ما فيه صلاحية روت، وافق عليها من مدير الروت");
        }

        Intent launch = getPackageManager().getLaunchIntentForPackage(c.pkg);
        ComponentName cn = launch != null ? launch.getComponent() : null;
        if (cn == null) throw new IllegalStateException("التطبيق المختار غير موجود");

        SharedPreferences p = Store.prefs(this);
        resetTouch(check);
        wakeAndUnlock();
        StringBuilder sh = new StringBuilder();
        if (p.getBoolean("restart", true)) {
            sh.append("am force-stop ").append(Root.userArg()).append(Root.q(c.pkg)).append("\nsleep 1\n");
        }
        sh.append("am start ").append(Root.userArg()).append("-a android.intent.action.MAIN -c android.intent.category.LAUNCHER -f 0x10200000 -n ")
                .append(Root.q(cn.flattenToString())).append('\n');
        Store.log(this, (check ? "فحص بدون ضغط: " : "") + "أفتح " + p.getString("label", c.pkg));
        Root.run(sh.toString(), 30000);

        if (!Overlay.allowed(this)) {
            Store.log(this, "ما فيه إذن الرسم فوق التطبيقات، فما راح تطلع علامة الضغطة. اضغط «طلب الصلاحيات بالروت»");
        }

        Engine.Result r = Engine.run(device, c);

        boolean pressed = r == Engine.Result.CONFIRMED || r == Engine.Result.GONE_UNCONFIRMED
                || r == Engine.Result.NOT_CONFIRMED || r == Engine.Result.TAPPED_NO_CHECK;
        if (pressed && p.getBoolean("close", true)) {
            SystemClock.sleep(4000); // عشان تلحق تشوف علامة الضغطة
            Root.run("am force-stop " + Root.userArg() + Root.q(c.pkg) + "\ninput keyevent KEYCODE_HOME", 15000);
            Store.log(this, "أغلقت التطبيق");
        }
        return r;
    }

    /**
     * تصفير اللمس: يطفي الشاشة ويشغلها. هذا يلغي أي لمسة عالقة في أندرويد ويعيد تهيئة شاشة اللمس،
     * مثل إعادة تشغيل الجوال بس أسرع. (الجوال يضبط مرة وحدة بعد إعادة التشغيل، فهذا يسوي نفس الأثر.)
     */
    private void resetTouch(boolean check) {
        if (check || !Store.prefs(this).getBoolean("resetTouch", true)) return;
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        boolean on = pm.isInteractive();
        Root.run("input touchscreen motionevent CANCEL 0 0 2>/dev/null\n"
                + (on ? "input keyevent KEYCODE_SLEEP\nsleep 1.5\n" : ""), 15000);
        Store.log(this, "صفّرت اللمس قبل فتح التطبيق" + (on ? " (طفيت الشاشة ثانية وبرجعها)" : ""));
    }

    /** يصحّي الشاشة ويفتح قفل السحب، ويتأكد إنه انفتح فعلاً. */
    private void wakeAndUnlock() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        String state = Root.run("dumpsys power | grep -m1 mWakefulness=", 10000).trim();
        Store.log(this, "حالة الجوال: " + (state.isEmpty() ? "?" : state)
                + (km.isKeyguardLocked() ? "، القفل ظاهر" : "، بدون قفل"));
        Root.run("input keyevent KEYCODE_WAKEUP", 10000);
        int x = dm.widthPixels / 2, y1 = dm.heightPixels * 8 / 10, y2 = dm.heightPixels * 2 / 10;
        for (int i = 1; i <= 3; i++) {
            checkCancel();
            if (!pm.isInteractive()) Root.run("input keyevent KEYCODE_WAKEUP", 10000);
            SystemClock.sleep(700);
            if (!km.isKeyguardLocked()) break;
            Root.run("wm dismiss-keyguard", 10000);
            SystemClock.sleep(1200);
            if (!km.isKeyguardLocked()) break;
            // بعض الجوالات (سامسونج وشاومي) تحتاج سحب لفوق
            Root.run("input swipe " + x + " " + y1 + " " + x + " " + y2 + " 300\nsleep 1\ninput keyevent 82", 10000);
            SystemClock.sleep(1200);
            if (!km.isKeyguardLocked()) break;
        }
        if (!pm.isInteractive()) {
            Store.log(this, "الشاشة ما صحت");
        } else if (km.isKeyguardLocked()) {
            Store.log(this, km.isKeyguardSecure()
                    ? "الشاشة صحت بس عليها رمز قفل، التطبيق ما يقدر يفتحه"
                    : "الشاشة صحت بس القفل ما انفتح، بكمل وأشوف");
        } else {
            Store.log(this, "صحّيت الشاشة وفتحت القفل");
        }
    }

    private static String message(Engine.Result r) {
        switch (r) {
            case CONFIRMED:
                return "✅ نجح: ظهرت علامة النجاح";
            case FOUND_ONLY:
                return "🔍 لقيت الزر وعلّمت مكانه بدون ضغط";
            case TAPPED_NO_CHECK:
                return "☑️ ضغطت على المكان اللي حددته (ما فيه رسالة نجاح أتأكد منها)";
            case GONE_UNCONFIRMED:
                return "⚠️ ضغطت والزر اختفى، لكن ما ظهرت علامة النجاح";
            case NOT_CONFIRMED:
                return "❌ ضغطت لكن ما تأكد النجاح، افحص بنفسك";
            case SUCCESS_ALREADY_VISIBLE:
                return "❌ ما ضغطت: رسالة النجاح ظاهرة من قبل";
            default:
                return "❌ ما لقيت الزر";
        }
    }

    private volatile String targetPkg = "";
    private volatile Touch.Rec currentRec;
    private volatile Macro currentMacro;
    private volatile boolean lspWarned;

    private void checkCancel() {
        if (cancelled) throw new Cancelled();
    }

    private final Engine.Device device = new Engine.Device() {
        @Override
        public String dumpUi() {
            checkCancel();
            return Root.run("rm -f " + DUMP + "\nuiautomator dump " + DUMP + " >/dev/null 2>&1\ncat " + DUMP
                    + " 2>/dev/null", 25000);
        }

        @Override
        public void tap(int x, int y, int attempt) {
            checkCancel();
            SharedPreferences sp = Store.prefs(RunService.this);
            // الطرق المتاحة بالترتيب، وكل محاولة تبدأ من طريقة مختلفة
            java.util.List<String> ways = new java.util.ArrayList<>();
            if (currentMacro != null) ways.add("macro");
            if (currentRec != null) ways.add("rec");
            ways.add("kernel");
            if (sp.getBoolean("lsposed", false)) {
                ways.add("lsp_tap");
                ways.add("lsp_click");
            }
            ways.add("root");
            int first = (attempt - 1) % ways.size();
            boolean done = false;
            for (int k = 0; k < ways.size() && !done; k++) {
                checkCancel();
                done = tapWith(ways.get((first + k) % ways.size()), x, y, attempt);
            }
            if (sp.getBoolean("completeTouch", true)) {
                // لمسة الإكمال: تقفل الضغطة لو ظلت معلقة على الزر (مثل لما تلمس الشاشة بيدك)
                SystemClock.sleep(250);
                boolean ok = Kernel.neutralTouch(RunService.this);
                Store.log(RunService.this, ok ? "لمسة إكمال على شريط الحالة (تقفل أي ضغطة معلقة)"
                        : "ما قدرت أسوي لمسة الإكمال (شاشة اللمس ما انقرت)");
            }
        }

        private boolean tapWith(String way, int x, int y, int attempt) {
            switch (way) {
                case "macro": {
                    Macro macro = currentMacro;
                    if (!macro.replay(RunService.this)) {
                        Store.log(RunService.this, "ما قدرت أعيد ماكرو اللمس على " + macro.dev);
                        return false;
                    }
                    StringBuilder where = new StringBuilder();
                    for (int i = 0; i < macro.taps.size(); i++) {
                        int[] t = macro.taps.get(i);
                        where.append(i == 0 ? "" : "، ").append(t[0]).append(',').append(t[1]);
                        if (Overlay.allowed(RunService.this)) {
                            Overlay.mark(RunService.this, t[0], t[1], "لمسة " + (i + 1), 5000);
                        }
                    }
                    Store.log(RunService.this, "طريقة الضغطة: ماكرو لمساتك (" + macro.taps.size() + " لمسات في "
                            + macro.totalMs + " ملي ثانية): " + where);
                    return true;
                }
                case "rec": {
                    Touch.Rec rec = currentRec;
                    if (!Touch.replay(RunService.this, rec)) {
                        Store.log(RunService.this, "ما قدرت أعيد لمستك المسجلة على " + rec.dev);
                        return false;
                    }
                    Store.log(RunService.this, "طريقة الضغطة: لمستك المسجلة عند " + rec.x + "," + rec.y);
                    return true;
                }
                case "kernel": {
                    if (!Kernel.tap(RunService.this, x, y, 90)) {
                        Store.log(RunService.this, "ما قدرت ألمس من شاشة اللمس مباشرة");
                        return false;
                    }
                    Store.log(RunService.this, "طريقة الضغطة: لمسة من شاشة اللمس نفسها (مثل الإصبع) عند " + x + "," + y);
                    return true;
                }
                case "lsp_tap":
                case "lsp_click": {
                    boolean click = way.equals("lsp_click");
                    String r = Lsp.request(RunService.this, targetPkg, click ? "click" : "tap", x, y, 3000);
                    if (r == null) {
                        if (!lspWarned) {
                            Store.log(RunService.this, "إضافة LSPosed ما قدرت");
                            lspWarned = true;
                        }
                        return false;
                    }
                    Store.log(RunService.this, "طريقة الضغطة: LSPosed " + (click ? "أمر الزر مباشرة" : "لمسة من داخل التطبيق") + " ← " + r);
                    return true;
                }
                default: {
                    int ms = Store.prefs(RunService.this).getInt("pressMs", 80);
                    String cmd = ms > 0
                            ? "input touchscreen swipe " + x + " " + y + " " + x + " " + y + " " + ms
                            : "input touchscreen tap " + x + " " + y;
                    String out = Root.run(cmd, 15000);
                    if (out.contains("rror") || out.contains("sage") || out.contains("nknown")) {
                        Root.run("input tap " + x + " " + y, 15000);
                    }
                    Store.log(RunService.this, "طريقة الضغطة: لمسة بالروت (input)");
                    return true;
                }
            }
        }

        @Override
        public void prime(int x, int y) {
            checkCancel();
            // يلغي أي لمسة عالقة، وبعدها لمسة خفيفة على مكان فاضي عشان اللمس يدخل التطبيق
            // لمسة التنبيه من شاشة اللمس نفسها، وإذا ما قدر بالروت
            if (!Kernel.tap(RunService.this, x, y, 60)) {
                Root.run("input touchscreen motionevent CANCEL " + x + " " + y + " 2>/dev/null\n"
                        + "input touchscreen tap " + x + " " + y, 15000);
            }
        }

        @Override
        public void mark(int x, int y, String label, long showMs) {
            if (Overlay.allowed(RunService.this)) Overlay.mark(RunService.this, x, y, label, showMs);
        }

        @Override
        public void clearMarks() {
            Overlay.clearSync(RunService.this);
            SystemClock.sleep(150);
        }

        @Override
        public void log(String s) {
            Store.log(RunService.this, s);
        }

        @Override
        public long now() {
            return SystemClock.elapsedRealtime();
        }

        @Override
        public void sleep(long ms) {
            SystemClock.sleep(ms);
            checkCancel();
        }
    };

    // ---------------------------------------------------------------- الإشعارات

    static void channels(Context c) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new NotificationChannel(CH_RUN, "التنفيذ", NotificationManager.IMPORTANCE_LOW));
            nm.createNotificationChannel(new NotificationChannel(CH_RESULT, "النتائج", NotificationManager.IMPORTANCE_HIGH));
        }
    }

    @SuppressWarnings("deprecation")
    static Notification.Builder builder(Context c, String channel) {
        return Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, channel) : new Notification.Builder(c);
    }

    private void startFg(String text) {
        channels(this);
        Notification n = builder(this, CH_RUN)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("ضغطة مجدولة")
                .setContentText(text)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(1, n);
        }
    }

    @SuppressWarnings("deprecation")
    private void notifyResult(String title, String text, boolean loud) {
        channels(this);
        PendingIntent open = PendingIntent.getActivity(this, 9, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = builder(this, CH_RESULT)
                .setSmallIcon(loud ? android.R.drawable.ic_dialog_alert : android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setAutoCancel(true);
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
