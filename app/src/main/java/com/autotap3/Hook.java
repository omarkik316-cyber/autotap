package com.autotap3;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * إضافة LSPosed: تشتغل داخل التطبيق المستهدف (اللي تعلّم عليه في نطاق الإضافة).
 * تستقبل طلب من «ضغطة مجدولة» وترسل لمسة إصبع للعنصر اللي تحت النقطة من داخل التطبيق نفسه.
 * لازم يبقى هذا الكلاس مستقل: ما يستخدم أي كلاس ثاني من التطبيق لأنه يشتغل في عملية غريبة.
 */
public class Hook implements IXposedHookLoadPackage {

    private static final String SELF = "com.autotap3";
    private static final String ACTION = "com.autotap3.LSP_REQUEST";
    private static final String REPLY = "com.autotap3.LSP_REPLY";
    private static final String PERMISSION = "com.autotap3.permission.LSP";

    private static boolean hooked;
    private static volatile boolean registered;
    private static volatile WeakReference<Activity> resumed = new WeakReference<>(null);

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) throws Throwable {
        if (SELF.equals(lp.packageName)) return;
        if (lp.processName != null && !lp.processName.equals(lp.packageName)) return; // العملية الرئيسية بس
        synchronized (Hook.class) {
            if (hooked) return;
            hooked = true;
        }
        XposedHelpers.findAndHookMethod(Activity.class, "onResume", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                Activity a = (Activity) param.thisObject;
                resumed = new WeakReference<>(a);
                register(a.getApplicationContext());
            }
        });
        XposedBridge.log("AutoTap: الإضافة انحملت في " + lp.packageName);
    }

    private static synchronized void register(Context ctx) {
        if (registered || ctx == null) return;
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                try {
                    handle(c, i);
                } catch (Throwable t) {
                    XposedBridge.log(t);
                    reply(c, i, false, "خطأ داخل الإضافة: " + t);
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
            XposedBridge.log("AutoTap: جاهزة داخل " + ctx.getPackageName());
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    private static void handle(Context c, Intent i) {
        String op = i.getStringExtra("op");
        if ("ping".equals(op)) {
            reply(c, i, true, "جاهزة داخل " + c.getPackageName());
            return;
        }
        final int x = i.getIntExtra("x", -1), y = i.getIntExtra("y", -1);
        if ("click".equals(op)) {
            click(c, i, x, y);
            return;
        }
        if (!"tap".equals(op)) return;

        final View root = rootAt(x, y);
        if (root == null) {
            reply(c, i, false, "ما لقيت نافذة للتطبيق عند " + x + "," + y);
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

        final Context ctx = c;
        final Intent req = i;
        root.postDelayed(() -> {
            MotionEvent up = event(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, lx, ly);
            boolean h2 = root.dispatchTouchEvent(up);
            up.recycle();
            reply(ctx, req, true, "ضغطت من داخل التطبيق عند " + x + "," + y + " على " + describe(hit)
                    + (h1 || h2 ? "" : " (العنصر ما تفاعل مع اللمسة)"));
        }, 90);
    }

    /** يشغّل أمر الزر مباشرة (performClick) على أقرب عنصر قابل للضغط تحت النقطة، بدون لمس. */
    private static void click(Context c, Intent i, int x, int y) {
        View root = rootAt(x, y);
        if (root == null) {
            reply(c, i, false, "ما لقيت نافذة للتطبيق عند " + x + "," + y);
            return;
        }
        View hit = deepest(root, x, y);
        View v = hit;
        while (v != null && !(v.isClickable() && v.isEnabled())) {
            ViewParent p = v.getParent();
            v = p instanceof View ? (View) p : null;
        }
        if (v == null) {
            reply(c, i, false, "ما فيه عنصر قابل للضغط تحت النقطة (" + describe(hit) + ")، الواجهة ممكن مبنية بطريقة ما تدعم هذا");
            return;
        }
        boolean done = v.performClick();
        reply(c, i, done, done ? "شغّلت أمر الزر مباشرة على " + describe(v)
                : "العنصر " + describe(v) + " ما عنده أمر ضغط");
    }

    /** يرد بالـ PendingIntent اللي أرسله «ضغطة مجدولة»، عشان ما تمنعه قيود رؤية التطبيقات. */
    private static void reply(Context c, Intent req, boolean ok, String msg) {
        Intent fill = new Intent()
                .putExtra("id", req.getStringExtra("id"))
                .putExtra("ok", ok)
                .putExtra("msg", msg);
        try {
            @SuppressWarnings("deprecation")
            PendingIntent pi = req.getParcelableExtra("pi");
            if (pi != null) {
                pi.send(c, 0, fill);
                return;
            }
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
        String to = req.getStringExtra("reply");
        c.sendBroadcast(fill.setAction(REPLY).setPackage(to != null ? to : SELF));
    }

    // ---------------------------------------------------------------- النوافذ والعناصر

    @SuppressWarnings("unchecked")
    private static List<View> roots() {
        List<View> out = new ArrayList<>();
        try {
            Class<?> g = Class.forName("android.view.WindowManagerGlobal");
            Object inst = g.getMethod("getInstance").invoke(null);
            Field f = g.getDeclaredField("mViews");
            f.setAccessible(true);
            Object views = f.get(inst);
            if (views instanceof List) out.addAll((List<View>) views);
            else if (views instanceof View[]) {
                for (View v : (View[]) views) out.add(v);
            }
        } catch (Throwable ignored) {
            // نستخدم الشاشة الحالية بدالها
        }
        Activity a = resumed.get();
        if (a != null && a.getWindow() != null && !out.contains(a.getWindow().getDecorView())) {
            out.add(0, a.getWindow().getDecorView());
        }
        return out;
    }

    private static boolean contains(View v, int x, int y, int[] loc) {
        v.getLocationOnScreen(loc);
        return x >= loc[0] && y >= loc[1] && x < loc[0] + v.getWidth() && y < loc[1] + v.getHeight();
    }

    /** النافذة اللي فوق تحت النقطة. إذا الشاشة مطفية والنوافذ مخفية، ياخذ الشاشة الحالية. */
    private static View rootAt(int x, int y) {
        List<View> roots = roots();
        int[] loc = new int[2];
        for (int k = roots.size() - 1; k >= 0; k--) {
            View v = roots.get(k);
            if (v == null || !v.isShown() || v.getWindowVisibility() != View.VISIBLE) continue;
            if (contains(v, x, y, loc)) return v;
        }
        Activity a = resumed.get();
        if (a != null && a.getWindow() != null) {
            View d = a.getWindow().getDecorView();
            if (d.getWidth() > 0 && contains(d, x, y, loc)) return d;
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
                if (contains(ch, x, y, loc)) return deepest(ch, x, y);
            }
        }
        return v;
    }

    private static String describe(View v) {
        if (v == null) return "?";
        String name = v.getClass().getSimpleName();
        CharSequence t = v instanceof TextView ? ((TextView) v).getText() : v.getContentDescription();
        if (t == null || t.length() == 0) return name;
        return name + " «" + (t.length() > 40 ? t.subSequence(0, 40) : t) + "»";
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
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d != null && d.supportsSource(InputDevice.SOURCE_TOUCHSCREEN)) return id;
        }
        return 0;
    }
}
