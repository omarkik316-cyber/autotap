package com.autotap4;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Rect;
import android.os.Build;
import android.os.Process;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.TextView;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * قلب إضافة LSPosed: يشتغل جوّه التطبيق المستهدف، يقرأ شاشته ويضغط من داخله.
 * يرد على كل اللي يحتاجه التشغيل، فيقدر يشتغل حتى لو خدمة إمكانية الوصول مو موجودة
 * (مثل حالة ملف العمل في Shelter).
 * ما فيه أي استدعاء لـ Xposed هنا عشان نقدر نشغّله في تطبيق التجربة ونختبره فعلياً.
 */
public final class HookCore {

    public static final String ACTION = "com.autotap4.LSP_REQUEST";
    public static final String PERMISSION = "com.autotap4.permission.LSP";
    /** ملف في مجلد التطبيق المستهدف: إذا كان موجود ما تشتغل الإضافة (للاختبار). */
    public static final String OFF_FILE = "autotap_no_hook";
    /** فاصل بين النصوص في الرد. */
    static final String SEP = "‖";

    public interface Logger {
        void log(String s);
    }

    private static volatile Logger logger = s -> {
    };
    private static volatile WeakReference<Activity> resumed = new WeakReference<>(null);
    private static final List<Object[]> toasts = Collections.synchronizedList(new ArrayList<>());
    private static boolean registered;

    private HookCore() {
    }

    public static void setLogger(Logger l) {
        if (l != null) logger = l;
    }

    /** ينادى من كل onResume لأي شاشة في التطبيق المستهدف. */
    public static void install(Activity a) {
        if (a == null) return;
        resumed = new WeakReference<>(a);
        register(a.getApplicationContext());
    }

    /** ينادى لما يطلع تنبيه مؤقت (Toast) داخل التطبيق، عشان نعرف رسالة النجاح. */
    public static void onToast(CharSequence text) {
        String s = Norm.clean(text);
        if (s.isEmpty()) return;
        toasts.add(new Object[]{SystemClock.elapsedRealtime(), s});
        while (toasts.size() > 40) toasts.remove(0);
    }

    private static synchronized void register(Context ctx) {
        if (registered || ctx == null) return;
        if (new File(ctx.getFilesDir(), OFF_FILE).exists()) {
            logger.log("AutoTap: موقوفة بملف " + OFF_FILE);
            registered = true;
            return;
        }
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                PendingResult pr = goAsync();
                try {
                    handle(c, i, pr);
                } catch (Throwable t) {
                    done(pr, false, "خطأ داخل الإضافة: " + t);
                }
            }
        };
        IntentFilter f = new IntentFilter(ACTION);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(r, f, PERMISSION, null, Context.RECEIVER_EXPORTED);
            } else {
                ctx.registerReceiver(r, f, PERMISSION, null);
            }
            registered = true;
            logger.log("AutoTap: الإضافة جاهزة داخل " + ctx.getPackageName());
        } catch (Throwable t) {
            logger.log("AutoTap: ما قدرت أسجّل المستقبل: " + t);
        }
    }

    // ---------------------------------------------------------------- الطلبات

    private static void handle(Context c, Intent i, BroadcastReceiver.PendingResult pr) {
        String op = String.valueOf(i.getStringExtra("op"));
        int x = i.getIntExtra("x", -1), y = i.getIntExtra("y", -1);
        switch (op) {
            case "ping":
                done(pr, true, "شغالة داخل " + c.getPackageName() + " (المستخدم " + Process.myUserHandle().hashCode() + ")");
                return;
            case "shown":
                done(pr, true, visible() ? "1" : "0");
                return;
            case "find":
                done(pr, true, find(i.getStringExtra("text")));
                return;
            case "texts":
                done(pr, true, texts());
                return;
            case "has":
                done(pr, true, has(i.getStringExtra("text"), i.getLongExtra("since", 0)) ? "1" : "0");
                return;
            case "tap":
                tap(pr, x, y, i.getIntExtra("ms", 90));
                return;
            case "click":
                clickAt(pr, x, y);
                return;
            case "text":
                clickText(pr, i.getStringExtra("text"), i.getIntExtra("which", 0));
                return;
            default:
                done(pr, false, "طلب غير معروف: " + op);
        }
    }

    /** الرد يرجع في نتيجة البث: OK|... أو ERR|... */
    private static void done(BroadcastReceiver.PendingResult pr, boolean ok, String payload) {
        String line = (ok ? "OK|" : "ERR|") + payload.replaceAll("[\\r\\n\"]", " ");
        if (!ok) logger.log("AutoTap: " + payload);
        try {
            pr.setResultData(line);
        } catch (Throwable ignored) {
            // بث غير مرتب
        }
        pr.finish();
    }

    // ---------------------------------------------------------------- قراءة الشاشة

    private static boolean visible() {
        Activity a = resumed.get();
        return a != null && !a.isFinishing() && a.getWindow() != null && shown(a.getWindow().getDecorView());
    }

    /** العناصر اللي نصها يطابق، مرتبة من فوق لتحت: x,y,enabled;... */
    private static String find(String text) {
        List<View> targets = targets(text);
        sortByPosition(targets);
        StringBuilder sb = new StringBuilder();
        int[] loc = new int[2];
        for (View v : targets) {
            v.getLocationOnScreen(loc);
            if (v.getWidth() <= 0 || v.getHeight() <= 0) continue;
            if (sb.length() > 0) sb.append(';');
            sb.append(loc[0] + v.getWidth() / 2).append(',').append(loc[1] + v.getHeight() / 2)
                    .append(',').append(v.isEnabled() ? 1 : 0);
        }
        return sb.toString();
    }

    private static String texts() {
        Set<String> out = new LinkedHashSet<>();
        for (View root : roots()) {
            if (shown(root)) collectTexts(root, out);
        }
        StringBuilder sb = new StringBuilder();
        for (String s : out) {
            if (sb.length() > 600) break;
            if (sb.length() > 0) sb.append(SEP);
            sb.append(s);
        }
        return sb.toString();
    }

    private static void collectTexts(View v, Set<String> out) {
        if (v.getVisibility() != View.VISIBLE || out.size() >= 40) return;
        CharSequence t = v instanceof TextView ? ((TextView) v).getText() : null;
        String a = Norm.clean(t), b = Norm.clean(v.getContentDescription());
        if (!a.isEmpty()) out.add(a);
        if (!b.isEmpty()) out.add(b);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View ch = g.getChildAt(i);
                if (ch != null) collectTexts(ch, out);
            }
        }
    }

    /** هل النص ظاهر على الشاشة، أو طلع في تنبيه مؤقت بعد الوقت since؟ */
    private static boolean has(String text, long since) {
        String want = Norm.norm(text);
        if (want.isEmpty()) return false;
        synchronized (toasts) {
            for (Object[] t : toasts) {
                if ((Long) t[0] >= since && Norm.norm((String) t[1]).contains(want)) return true;
            }
        }
        for (View root : roots()) {
            if (shown(root) && contains(root, want)) return true;
        }
        return false;
    }

    private static boolean contains(View v, String want) {
        if (v.getVisibility() != View.VISIBLE) return false;
        CharSequence t = v instanceof TextView ? ((TextView) v).getText() : null;
        if (Norm.norm(t).contains(want) || Norm.norm(v.getContentDescription()).contains(want)) return true;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View ch = g.getChildAt(i);
                if (ch != null && contains(ch, want)) return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- الضغط

    /** لمسة إصبع حقيقية داخل نافذة التطبيق. */
    private static void tap(final BroadcastReceiver.PendingResult pr, final int x, final int y, int ms) {
        final View root = rootAt(x, y);
        if (root == null) {
            done(pr, false, "ما فيه نافذة للتطبيق عند " + x + "," + y);
            return;
        }
        int[] loc = new int[2];
        root.getLocationOnScreen(loc);
        final float lx = x - loc[0], ly = y - loc[1];
        final View hit = deepest(root, x, y);
        final long down = SystemClock.uptimeMillis();
        MotionEvent ev = event(down, down, MotionEvent.ACTION_DOWN, lx, ly);
        final boolean h1 = root.dispatchTouchEvent(ev);
        ev.recycle();
        root.postDelayed(() -> {
            MotionEvent up = event(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, lx, ly);
            boolean h2 = root.dispatchTouchEvent(up);
            up.recycle();
            done(pr, true, "لمسة من داخل التطبيق عند " + x + "," + y + " على " + describe(hit)
                    + (h1 || h2 ? "" : " (العنصر ما تفاعل)"));
        }, Math.max(30, Math.min(500, ms)));
    }

    /** أمر الضغط المباشر على العنصر اللي تحت النقطة. */
    private static void clickAt(BroadcastReceiver.PendingResult pr, int x, int y) {
        View root = rootAt(x, y);
        if (root == null) {
            done(pr, false, "ما فيه نافذة للتطبيق عند " + x + "," + y);
            return;
        }
        View hit = deepest(root, x, y);
        View v = clickable(hit);
        if (v == null) {
            done(pr, false, "ما فيه عنصر ينضغط تحت النقطة (" + describe(hit) + ")");
            return;
        }
        boolean ok = v.performClick();
        done(pr, ok, (ok ? "ضغطت " : "ما انضغط ") + describe(v));
    }

    /** يلقى العنصر بنصه داخل التطبيق ويضغطه، بدون إحداثيات أصلاً. */
    private static void clickText(BroadcastReceiver.PendingResult pr, String text, int which) {
        if (Norm.norm(text).isEmpty()) {
            done(pr, false, "ما فيه نص للزر");
            return;
        }
        List<View> targets = targets(text);
        if (targets.isEmpty()) {
            done(pr, false, "ما لقيت «" + Norm.clean(text) + "» داخل التطبيق");
            return;
        }
        View v;
        if (which > 0) {
            if (targets.size() < which) {
                done(pr, false, "طلبت رقم " + which + " وما فيه إلا " + targets.size());
                return;
            }
            sortByPosition(targets);
            v = targets.get(which - 1);
        } else if (targets.size() > 1) {
            done(pr, false, "فيه " + targets.size() + " عناصر بنفس النص، حدد رقم الزر");
            return;
        } else {
            v = targets.get(0);
        }
        if (!v.isEnabled()) {
            done(pr, false, "العنصر معطّل: " + describe(v));
            return;
        }
        boolean ok = v.performClick();
        done(pr, ok, (ok ? "ضغطت بالنص على " : "ما انضغط ") + describe(v));
    }

    /** العناصر اللي نصها يطابق، بعد ما نرجع لأقرب عنصر ينضغط فوقها. */
    private static List<View> targets(String text) {
        String want = Norm.norm(text);
        List<View> out = new ArrayList<>();
        if (want.isEmpty()) return out;
        List<View> hits = new ArrayList<>();
        for (View root : roots()) {
            if (shown(root)) collectByText(root, want, hits);
        }
        for (View h : hits) {
            View v = clickable(h);
            if (v == null) v = h;
            if (!out.contains(v)) out.add(v);
        }
        return out;
    }

    private static void collectByText(View v, String want, List<View> out) {
        if (v.getVisibility() != View.VISIBLE) return;
        CharSequence t = v instanceof TextView ? ((TextView) v).getText() : null;
        if ((t != null && want.equals(Norm.norm(t))) || want.equals(Norm.norm(v.getContentDescription()))) {
            out.add(v);
            return; // ما نكمل تحته: العنصر نفسه يكفي
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View ch = g.getChildAt(i);
                if (ch != null) collectByText(ch, want, out);
            }
        }
    }

    private static void sortByPosition(List<View> list) {
        final int[] a = new int[2], b = new int[2];
        Collections.sort(list, (x, y) -> {
            x.getLocationOnScreen(a);
            y.getLocationOnScreen(b);
            return a[1] != b[1] ? a[1] - b[1] : a[0] - b[0];
        });
    }

    private static View clickable(View v) {
        while (v != null && !(v.isClickable() && v.isEnabled())) {
            ViewParent p = v.getParent();
            v = p instanceof View ? (View) p : null;
        }
        return v;
    }

    // ---------------------------------------------------------------- النوافذ

    @SuppressWarnings("unchecked")
    private static List<View> roots() {
        List<View> out = new ArrayList<>();
        try {
            Class<?> g = Class.forName("android.view.WindowManagerGlobal");
            Object inst = g.getMethod("getInstance").invoke(null);
            java.lang.reflect.Field f = g.getDeclaredField("mViews");
            f.setAccessible(true);
            Object views = f.get(inst);
            if (views instanceof List) out.addAll((List<View>) views);
            else if (views instanceof View[]) {
                for (View v : (View[]) views) out.add(v);
            }
        } catch (Throwable ignored) {
            // نكمل بالشاشة الحالية
        }
        Activity a = resumed.get();
        if (a != null && a.getWindow() != null) {
            View d = a.getWindow().getDecorView();
            if (!out.contains(d)) out.add(0, d);
        }
        return out;
    }

    private static boolean shown(View v) {
        return v != null && v.isShown() && v.getWidth() > 0 && v.getHeight() > 0;
    }

    private static boolean inside(View v, int x, int y, int[] loc) {
        v.getLocationOnScreen(loc);
        return x >= loc[0] && y >= loc[1] && x < loc[0] + v.getWidth() && y < loc[1] + v.getHeight();
    }

    private static View rootAt(int x, int y) {
        List<View> roots = roots();
        int[] loc = new int[2];
        for (int k = roots.size() - 1; k >= 0; k--) {
            View v = roots.get(k);
            if (!shown(v)) continue;
            if (inside(v, x, y, loc)) return v;
        }
        Activity a = resumed.get();
        if (a != null && a.getWindow() != null) {
            View d = a.getWindow().getDecorView();
            if (d.getWidth() > 0 && inside(d, x, y, loc)) return d;
        }
        return null;
    }

    private static View deepest(View v, int x, int y) {
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            int[] loc = new int[2];
            for (int k = g.getChildCount() - 1; k >= 0; k--) {
                View ch = g.getChildAt(k);
                if (ch == null || ch.getVisibility() != View.VISIBLE) continue;
                if (inside(ch, x, y, loc)) return deepest(ch, x, y);
            }
        }
        return v;
    }

    private static String describe(View v) {
        if (v == null) return "?";
        String name = v.getClass().getSimpleName();
        CharSequence t = v instanceof TextView ? ((TextView) v).getText() : v.getContentDescription();
        if (t == null || t.length() == 0) {
            Rect r = new Rect();
            v.getGlobalVisibleRect(r);
            return name + " " + r.width() + "x" + r.height();
        }
        return name + " «" + Norm.clean(t.length() > 40 ? t.subSequence(0, 40) : t) + "»";
    }

    private static MotionEvent event(long down, long t, int action, float x, float y) {
        MotionEvent.PointerProperties pp = new MotionEvent.PointerProperties();
        pp.id = 0;
        pp.toolType = MotionEvent.TOOL_TYPE_FINGER;
        MotionEvent.PointerCoords pc = new MotionEvent.PointerCoords();
        pc.x = x;
        pc.y = y;
        pc.pressure = 1f;
        pc.size = 0.05f;
        pc.touchMajor = 24f;
        pc.touchMinor = 24f;
        return MotionEvent.obtain(down, t, action, 1,
                new MotionEvent.PointerProperties[]{pp}, new MotionEvent.PointerCoords[]{pc},
                0, 0, 1f, 1f, touchDevice(), 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
    }

    private static int touchDevice() {
        try {
            for (int id : InputDevice.getDeviceIds()) {
                InputDevice d = InputDevice.getDevice(id);
                if (d != null && d.supportsSource(InputDevice.SOURCE_TOUCHSCREEN)) return id;
            }
        } catch (Throwable ignored) {
            // جهاز افتراضي
        }
        return 0;
    }
}
