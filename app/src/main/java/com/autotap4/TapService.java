package com.autotap4;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * خدمة إمكانية الوصول: نفس الطريقة اللي تستخدمها برامج الضغط التلقائي.
 * تقرأ عناصر الشاشة، تلمس بـ dispatchGesture، وتضغط بالأمر المباشر ACTION_CLICK.
 */
public class TapService extends AccessibilityService {

    static volatile TapService instance;

    private final Handler main = new Handler(Looper.getMainLooper());
    /** نصوص التنبيهات (Toast) والنوافذ اللي طلعت مؤخراً: {وقت، حزمة، نص}. */
    private final List<Object[]> recent = Collections.synchronizedList(new ArrayList<Object[]>());

    static boolean on() {
        return instance != null;
    }

    @Override
    protected void onServiceConnected() {
        instance = this;
        Prefs.log(this, "خدمة الضغط اشتغلت");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        int t = e.getEventType();
        if (t != AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED && t != AccessibilityEvent.TYPE_ANNOUNCEMENT
                && t != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        StringBuilder sb = new StringBuilder();
        for (CharSequence cs : e.getText()) sb.append(cs).append(' ');
        if (sb.length() == 0) return;
        recent.add(new Object[]{SystemClock.elapsedRealtime(), String.valueOf(e.getPackageName()), sb.toString()});
        while (recent.size() > 60) recent.remove(0);
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public boolean onUnbind(Intent intent) {
        instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }

    // ---------------------------------------------------------------- قراءة الشاشة

    private List<AccessibilityNodeInfo> roots(String pkg) {
        List<AccessibilityNodeInfo> out = new ArrayList<>();
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                AccessibilityNodeInfo r = w.getRoot();
                if (r != null && (pkg == null || pkg.contentEquals(String.valueOf(r.getPackageName())))) out.add(r);
            }
        } catch (Exception ignored) {
            // نجرب النافذة النشطة
        }
        if (out.isEmpty()) {
            AccessibilityNodeInfo r = getRootInActiveWindow();
            if (r != null && (pkg == null || pkg.contentEquals(String.valueOf(r.getPackageName())))) out.add(r);
        }
        return out;
    }

    boolean appShown(String pkg) {
        return !roots(pkg).isEmpty();
    }

    String foreground() {
        AccessibilityNodeInfo r = getRootInActiveWindow();
        return r == null ? "?" : String.valueOf(r.getPackageName());
    }

    private interface Visitor {
        void visit(AccessibilityNodeInfo n);
    }

    private static void walk(AccessibilityNodeInfo n, Visitor v, int depth) {
        if (n == null || depth > 80) return;
        v.visit(n);
        for (int i = 0; i < n.getChildCount(); i++) walk(n.getChild(i), v, depth + 1);
    }

    List<Runner.Btn> find(String pkg, String text) {
        final String want = Norm.norm(text);
        final List<Runner.Btn> out = new ArrayList<>();
        final List<AccessibilityNodeInfo> targets = new ArrayList<>();
        for (AccessibilityNodeInfo root : roots(pkg)) {
            walk(root, n -> {
                if (!n.isVisibleToUser()) return;
                if (!want.equals(Norm.norm(n.getText())) && !want.equals(Norm.norm(n.getContentDescription()))) return;
                AccessibilityNodeInfo click = n;
                boolean enabled = n.isEnabled();
                while (click != null && !click.isClickable()) click = click.getParent();
                AccessibilityNodeInfo target = click != null ? click : n;
                if (click != null) enabled = enabled && click.isEnabled();
                for (AccessibilityNodeInfo t : targets) if (t.equals(target)) return; // نفس الزر
                targets.add(target);
                Rect r = new Rect();
                n.getBoundsInScreen(r);
                if (click != null) {
                    Rect cr = new Rect();
                    click.getBoundsInScreen(cr);
                    if (!r.intersect(cr)) r = cr;
                }
                if (r.isEmpty()) return;
                out.add(new Runner.Btn(r.centerX(), r.centerY(), enabled, target));
            }, 0);
        }
        Collections.sort(out, (a, b) -> a.y != b.y ? a.y - b.y : a.x - b.x);
        return out;
    }

    List<String> texts(String pkg) {
        final Set<String> out = new LinkedHashSet<>();
        for (AccessibilityNodeInfo root : roots(pkg)) {
            walk(root, n -> {
                if (out.size() >= 40 || !n.isVisibleToUser()) return;
                String a = Norm.clean(n.getText()), b = Norm.clean(n.getContentDescription());
                if (!a.isEmpty()) out.add(a);
                if (!b.isEmpty()) out.add(b);
            }, 0);
        }
        return new ArrayList<>(out);
    }

    /** since بتوقيت elapsedRealtime: التنبيهات اللي طلعت بعده بس تنحسب. */
    boolean hasText(String pkg, String text, long since) {
        final String want = Norm.norm(text);
        if (want.isEmpty()) return false;
        final boolean[] found = {false};
        for (AccessibilityNodeInfo root : roots(pkg)) {
            walk(root, n -> {
                if (found[0]) return;
                if (Norm.norm(n.getText()).contains(want) || Norm.norm(n.getContentDescription()).contains(want)) {
                    found[0] = true;
                }
            }, 0);
            if (found[0]) return true;
        }
        synchronized (recent) {
            for (Object[] r : recent) {
                if ((Long) r[0] >= since && Norm.norm((String) r[2]).contains(want)) return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- الضغط

    /** لمسة إصبع بـ dispatchGesture (مثل برامج الضغط). لا تناديها من الخيط الرئيسي. */
    boolean tap(int x, int y, int ms) {
        return gesture(x, y, x, y, ms);
    }

    boolean swipe(int x1, int y1, int x2, int y2, int ms) {
        return gesture(x1, y1, x2, y2, ms);
    }

    private boolean gesture(int x1, int y1, int x2, int y2, int ms) {
        Path p = new Path();
        p.moveTo(x1, y1);
        if (x1 != x2 || y1 != y2) p.lineTo(x2, y2);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, Math.max(1, ms)))
                .build();
        final CountDownLatch done = new CountDownLatch(1);
        final boolean[] ok = {false};
        boolean sent = dispatchGesture(g, new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription d) {
                ok[0] = true;
                done.countDown();
            }

            @Override
            public void onCancelled(GestureDescription d) {
                done.countDown();
            }
        }, main);
        if (!sent) return false;
        try {
            done.await(ms + 3000L, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return ok[0];
    }

    boolean click(Runner.Btn b) {
        return b.ref instanceof AccessibilityNodeInfo
                && ((AccessibilityNodeInfo) b.ref).performAction(AccessibilityNodeInfo.ACTION_CLICK);
    }

    // ---------------------------------------------------------------- العلامات فوق الشاشة

    void mark(int x, int y, String label) {
        Marks.mark(this, x, y, label);
    }

    void showPicker(String key, long delayMs) {
        Marks.showPicker(this, key, delayMs);
    }

    // ---------------------------------------------------------------- واجهة التشغيل

    /** يربط خطوات التشغيل بالخدمة. */
    Runner.Ui ui(final Context logCtx, final Runnable relaunch) {
        return new Runner.Ui() {
            public boolean appShown(String pkg) {
                return TapService.this.appShown(pkg);
            }

            public String foreground() {
                return TapService.this.foreground();
            }

            public List<Runner.Btn> find(String pkg, String text) {
                return TapService.this.find(pkg, text);
            }

            public boolean hasText(String pkg, String text, long since) {
                return TapService.this.hasText(pkg, text, since);
            }

            public List<String> texts(String pkg) {
                return TapService.this.texts(pkg);
            }

            public boolean tap(int x, int y, int ms) {
                return TapService.this.tap(x, y, ms);
            }

            public boolean click(Runner.Btn b) {
                return TapService.this.click(b);
            }

            public void mark(int x, int y, String label) {
                TapService.this.mark(x, y, label);
            }

            public void log(String s) {
                Prefs.log(logCtx, s);
            }

            public long now() {
                return SystemClock.elapsedRealtime();
            }

            public void sleep(long ms) {
                SystemClock.sleep(ms);
                if (RunService.cancelled) throw new RunService.Cancelled();
            }

            public void launchAgain() {
                relaunch.run();
            }
        };
    }
}
