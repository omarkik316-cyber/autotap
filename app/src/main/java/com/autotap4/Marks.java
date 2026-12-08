package com.autotap4;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * العلامات فوق الشاشة وأداة تحديد المكان.
 * تشتغل بنافذة خدمة إمكانية الوصول إذا كانت شغالة، وإلا بنافذة عادية (تحتاج إذن الرسم فوق التطبيقات).
 */
final class Marks {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final List<View> shown = new ArrayList<>();

    private Marks() {
    }

    /** نوع النافذة المناسب: نافذة الخدمة إذا شغالة، وإلا نافذة عادية. */
    @SuppressWarnings("deprecation")
    static int type() {
        if (TapService.on()) return WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY;
        return Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    static boolean allowed(Context c) {
        return TapService.on() || Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(c);
    }

    static WindowManager.LayoutParams params(int w, int h, boolean touchable) {
        int flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        if (!touchable) flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(w, h, type(), flags, PixelFormat.TRANSLUCENT);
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
    /** نافذة الخدمة لازم تتفتح من سياق الخدمة نفسها، غيرها يرفضها النظام. */
    private static Context windowCtx(Context ctx) {
        TapService s = TapService.instance;
        return s != null ? s : ctx.getApplicationContext();
    }

    static void mark(final Context ctx, final int x, final int y, final String label) {
        final Context app = windowCtx(ctx);
        if (!allowed(app)) return;
        MAIN.post(() -> {
            try {
                WindowManager wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
                int size = (int) (140 * app.getResources().getDisplayMetrics().density);
                final MarkView v = new MarkView(app, label, x + "," + y);
                WindowManager.LayoutParams lp = params(size, size, false);
                lp.x = x - size / 2;
                lp.y = y - size / 2;
                wm.addView(v, lp);
                shown.add(v);
                MAIN.postDelayed(() -> {
                    if (shown.remove(v)) {
                        try {
                            wm.removeView(v);
                        } catch (Exception ignored) {
                            // انشالت
                        }
                    }
                }, 4000);
            } catch (Exception e) {
                Prefs.log(app, "ما قدرت أرسم العلامة: " + e.getMessage());
            }
        });
    }

    /** طبقة تلمس فيها مكان الزر عشان ينحفظ. */
    static void showPicker(final Context ctx, final String key, long delayMs) {
        final Context app = windowCtx(ctx);
        MAIN.postDelayed(() -> {
            try {
                WindowManager wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
                wm.addView(new Picker(app, key), params(WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT, true));
            } catch (Exception e) {
                Prefs.log(app, "ما قدرت أعرض أداة تحديد المكان: " + e.getMessage());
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
}
