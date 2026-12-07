package com.autotap3;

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
import android.view.View;
import android.view.WindowManager;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** علامات الضغط اللي تنرسم فوق الشاشة. */
final class Overlay {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final List<View> VIEWS = new ArrayList<>();

    private Overlay() {
    }

    static boolean allowed(Context c) {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(c);
    }

    @SuppressWarnings("deprecation")
    static WindowManager.LayoutParams params(int w, int h, boolean touchable) {
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        int flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        if (!touchable) flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(w, h, type, flags, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        // عشان الإحداثيات تطابق الشاشة حتى في الجوالات اللي فيها نوتش
        if (Build.VERSION.SDK_INT >= 30) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            lp.setFitInsetsTypes(0);
        } else if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        return lp;
    }

    /** يرسم دائرة عند (x,y) مع رقم الضغطة والإحداثيات، وتختفي بعد showMs. */
    static void mark(Context ctx, int x, int y, String label, long showMs) {
        final Context app = ctx.getApplicationContext();
        MAIN.post(() -> {
            try {
                WindowManager wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
                float dp = app.getResources().getDisplayMetrics().density;
                int size = (int) (150 * dp);
                final MarkView v = new MarkView(app, label, x, y);
                WindowManager.LayoutParams lp = params(size, size, false);
                lp.x = x - size / 2;
                lp.y = y - size / 2;
                lp.alpha = 0.8f; // أندرويد 12+ يمنع اللمس من تحت النوافذ الأعتم من كذا
                wm.addView(v, lp);
                VIEWS.add(v);
                MAIN.postDelayed(() -> {
                    if (VIEWS.remove(v)) {
                        try {
                            wm.removeView(v);
                        } catch (Exception ignored) {
                            // انشالت
                        }
                    }
                }, showMs);
            } catch (Exception e) {
                Store.log(app, "ما قدرت أرسم علامة الضغطة: " + e.getMessage());
            }
        });
    }

    /** يشيل كل العلامات وينتظر لين تنشال فعلاً. ينادى من خيط غير الرئيسي. */
    static void clearSync(Context ctx) {
        final Context app = ctx.getApplicationContext();
        final CountDownLatch done = new CountDownLatch(1);
        MAIN.post(() -> {
            WindowManager wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
            for (View v : new ArrayList<>(VIEWS)) {
                try {
                    wm.removeView(v);
                } catch (Exception ignored) {
                    // انشالت
                }
            }
            VIEWS.clear();
            done.countDown();
        });
        try {
            done.await(1500, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    static final class MarkView extends View {
        private final String label;
        private final String coords;
        private final float dp;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();

        MarkView(Context c, String label, int x, int y) {
            super(c);
            this.label = label;
            this.coords = x + "," + y;
            this.dp = c.getResources().getDisplayMetrics().density;
        }

        @Override
        protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = 24 * dp;
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x55FF1744);
            c.drawCircle(cx, cy, r, p);

            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(4 * dp);
            p.setColor(Color.WHITE);
            c.drawCircle(cx, cy, r, p);
            p.setStrokeWidth(2 * dp);
            p.setColor(0xFFFF1744);
            c.drawCircle(cx, cy, r, p);
            c.drawLine(cx - r - 10 * dp, cy, cx - 6 * dp, cy, p);
            c.drawLine(cx + 6 * dp, cy, cx + r + 10 * dp, cy, p);
            c.drawLine(cx, cy - r - 10 * dp, cx, cy - 6 * dp, p);
            c.drawLine(cx, cy + 6 * dp, cx, cy + r + 10 * dp, p);
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(cx, cy, 3 * dp, p);

            pill(c, label, cx, cy - r - 22 * dp, 15 * dp);
            pill(c, coords, cx, cy + r + 28 * dp, 12 * dp);
        }

        private void pill(Canvas c, String s, float cx, float cy, float textSize) {
            p.setTextSize(textSize);
            p.setTextAlign(Paint.Align.CENTER);
            float w = p.measureText(s) + 14 * dp;
            float h = textSize + 8 * dp;
            rect.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xCC000000);
            c.drawRoundRect(rect, h / 2, h / 2, p);
            p.setColor(Color.WHITE);
            Paint.FontMetrics fm = p.getFontMetrics();
            c.drawText(s, cx, cy - (fm.ascent + fm.descent) / 2, p);
        }
    }
}
