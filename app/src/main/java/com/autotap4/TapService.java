package com.autotap4;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Toast;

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
    private final List<View> marks = new ArrayList<>();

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

    private WindowManager.LayoutParams overlay(int w, int h, boolean touchable) {
        int flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        if (!touchable) flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(w, h,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        if (Build.VERSION.SDK_INT >= 30) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            lp.setFitInsetsTypes(0);
        } else if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        return lp;
    }

    /** دائرة على مكان الضغطة، ما تمسك اللمس، وتختفي بعد ٤ ثواني. */
    void mark(final int x, final int y, final String label) {
        main.post(() -> {
            try {
                WindowManager wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
                int size = (int) (140 * getResources().getDisplayMetrics().density);
                final MarkView v = new MarkView(this, label, x + "," + y);
                WindowManager.LayoutParams lp = overlay(size, size, false);
                lp.x = x - size / 2;
                lp.y = y - size / 2;
                wm.addView(v, lp);
                marks.add(v);
                main.postDelayed(() -> {
                    if (marks.remove(v)) {
                        try {
                            wm.removeView(v);
                        } catch (Exception ignored) {
                            // انشالت
                        }
                    }
                }, 4000);
            } catch (Exception e) {
                Prefs.log(this, "ما قدرت أرسم العلامة: " + e.getMessage());
            }
        });
    }

    /** طبقة تلمس فيها مكان الزر عشان ينحفظ. */
    void showPicker(final String key, long delayMs) {
        main.postDelayed(() -> {
            try {
                WindowManager wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
                wm.addView(new Picker(this, key), overlay(WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT, true));
            } catch (Exception e) {
                Prefs.log(this, "ما قدرت أعرض أداة تحديد المكان: " + e.getMessage());
            }
        }, delayMs);
    }

    @SuppressLint("ViewConstructor")
    static final class MarkView extends View {
        private final String label, coords;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final float dp;

        MarkView(Context c, String label, String coords) {
            super(c);
            this.label = label;
            this.coords = coords;
            dp = c.getResources().getDisplayMetrics().density;
        }

        @Override
        protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = 22 * dp;
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x55FF1744);
            c.drawCircle(cx, cy, r, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3 * dp);
            p.setColor(0xFFFF1744);
            c.drawCircle(cx, cy, r, p);
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(cx, cy, 3 * dp, p);
            pill(c, label, cx, cy - r - 18 * dp, 14 * dp);
            pill(c, coords, cx, cy + r + 22 * dp, 11 * dp);
        }

        private void pill(Canvas c, String s, float cx, float cy, float size) {
            p.setTextSize(size);
            p.setTextAlign(Paint.Align.CENTER);
            float w = p.measureText(s) + 14 * dp, h = size + 8 * dp;
            rect.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
            p.setColor(0xCC000000);
            c.drawRoundRect(rect, h / 2, h / 2, p);
            p.setColor(Color.WHITE);
            Paint.FontMetrics fm = p.getFontMetrics();
            c.drawText(s, cx, cy - (fm.ascent + fm.descent) / 2, p);
        }
    }

    @SuppressLint("ViewConstructor")
    static final class Picker extends View {
        private final String key;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int[] loc = new int[2];
        private float rx, ry;
        private boolean touching, cancel;

        Picker(Context c, String key) {
            super(c);
            this.key = key;
        }

        private float band() {
            return getHeight() / 8f + 18 * getResources().getDisplayMetrics().scaledDensity;
        }

        @Override
        protected void onDraw(Canvas c) {
            float sd = getResources().getDisplayMetrics().scaledDensity;
            c.drawColor(0x22000000);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xDD000000);
            float ty = getHeight() / 8f;
            c.drawRect(0, ty - 44 * sd, getWidth(), band(), p);
            p.setColor(Color.WHITE);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(17 * sd);
            c.drawText("المس مكان الزر، اسحب لين تضبطه، وارفع إصبعك للحفظ", getWidth() / 2f, ty - 16 * sd, p);
            p.setTextSize(14 * sd);
            p.setColor(0xFFFFCDD2);
            c.drawText("(المس هذا الشريط للإلغاء)", getWidth() / 2f, ty + 8 * sd, p);
            if (touching) {
                getLocationOnScreen(loc);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(3 * sd);
                p.setColor(0xFFFF1744);
                float x = rx - loc[0], y = ry - loc[1];
                c.drawLine(0, y, getWidth(), y, p);
                c.drawLine(x, 0, x, getHeight(), p);
                c.drawCircle(x, y, 24 * getResources().getDisplayMetrics().density, p);
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent e) {
            getLocationOnScreen(loc);
            if (e.getAction() == MotionEvent.ACTION_DOWN) cancel = e.getRawY() - loc[1] < band();
            rx = e.getRawX();
            ry = e.getRawY();
            touching = !cancel;
            invalidate();
            if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
                ((WindowManager) getContext().getSystemService(Context.WINDOW_SERVICE)).removeView(this);
                if (cancel || e.getAction() == MotionEvent.ACTION_CANCEL) {
                    Toast.makeText(getContext(), "تم الإلغاء", Toast.LENGTH_LONG).show();
                } else {
                    String v = (int) rx + "," + (int) ry;
                    Prefs.get(getContext()).edit().putString(key, v).commit();
                    Prefs.log(getContext(), "انحفظ مكان الضغطة: " + v);
                    Toast.makeText(getContext(), "انحفظ المكان " + v + "، ارجع لتطبيق الضغطة", Toast.LENGTH_LONG).show();
                }
            }
            return true;
        }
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
