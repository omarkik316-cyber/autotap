package com.autotap3;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

/**
 * يسجّل لمسة إصبعك: يشغّل التسجيل من شاشة اللمس، ويعرض طبقة شفافة فوق التطبيق.
 * الطبقة تمسك اللمسة عشان التطبيق ما يتأثر وقت التسجيل.
 */
@SuppressLint("ViewConstructor")
final class RecordOverlay extends View {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final int slot;
    private final String dev;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int[] loc = new int[2];
    private float rx, ry;
    private boolean touching, cancel, finished;

    private RecordOverlay(Context c, int slot, String dev) {
        super(c);
        this.slot = slot;
        this.dev = dev;
    }

    private static void toast(Context app, String s) {
        MAIN.post(() -> Toast.makeText(app, s, Toast.LENGTH_LONG).show());
    }

    static void showLater(Context ctx, int slot, long delayMs) {
        final Context app = ctx.getApplicationContext();
        MAIN.postDelayed(() -> new Thread(() -> {
            String dev = Touch.findTouchscreen();
            if (dev == null) {
                Store.log(app, "محاكي اللمس: ما لقيت شاشة اللمس (يحتاج روت)");
                toast(app, "ما لقيت شاشة اللمس، تأكد إن الروت شغال");
                return;
            }
            if (!Touch.start(dev)) {
                Store.log(app, "محاكي اللمس: ما قدرت أبدأ التسجيل من " + dev);
                toast(app, "ما قدرت أبدأ التسجيل");
                return;
            }
            MAIN.post(() -> {
                try {
                    WindowManager wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
                    WindowManager.LayoutParams lp = Overlay.params(
                            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, true);
                    RecordOverlay v = new RecordOverlay(app, slot, dev);
                    wm.addView(v, lp);
                    MAIN.postDelayed(v::expire, 55000);
                } catch (Exception e) {
                    Store.log(app, "ما قدرت أعرض طبقة التسجيل: " + e.getMessage());
                    new Thread(() -> Touch.stop(dev)).start();
                }
            });
        }, "autotap3-rec").start(), delayMs);
    }

    private void expire() {
        if (finished) return;
        finished = true;
        remove();
        final Context app = getContext();
        new Thread(() -> Touch.stop(dev)).start();
        Toast.makeText(app, "انتهى وقت التسجيل، جرّب مرة ثانية", Toast.LENGTH_LONG).show();
    }

    private void remove() {
        try {
            ((WindowManager) getContext().getSystemService(Context.WINDOW_SERVICE)).removeView(this);
        } catch (Exception ignored) {
            // انشالت
        }
    }

    private float bandBottom() {
        return getHeight() / 8f + 18 * getResources().getDisplayMetrics().scaledDensity;
    }

    @Override
    protected void onDraw(Canvas c) {
        float sd = getResources().getDisplayMetrics().scaledDensity;
        c.drawColor(0x22000000);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.CENTER);
        float ty = getHeight() / 8f;
        paint.setColor(0xDDB71C1C);
        c.drawRect(0, ty - 44 * sd, getWidth(), bandBottom(), paint);
        paint.setColor(0xFFFFFFFF);
        paint.setTextSize(17 * sd);
        c.drawText("🔴 أسجّل: المس الزر مرة وحدة مثل ما تضغطه عادي", getWidth() / 2f, ty - 16 * sd, paint);
        paint.setTextSize(14 * sd);
        paint.setColor(0xFFFFCDD2);
        c.drawText("(المس هذا الشريط للإلغاء)", getWidth() / 2f, ty + 8 * sd, paint);
        if (touching) {
            getLocationOnScreen(loc);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(4 * sd);
            paint.setColor(0xFFFF1744);
            c.drawCircle(rx - loc[0], ry - loc[1], 26 * getResources().getDisplayMetrics().density, paint);
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (finished) return true;
        getLocationOnScreen(loc);
        if (e.getAction() == MotionEvent.ACTION_DOWN) {
            cancel = e.getRawY() - loc[1] < bandBottom();
            rx = e.getRawX();
            ry = e.getRawY();
        }
        touching = !cancel;
        invalidate();
        if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
            finished = true;
            remove();
            final Context app = getContext();
            final boolean cancelled = cancel || e.getAction() == MotionEvent.ACTION_CANCEL;
            final int x = (int) rx, y = (int) ry;
            new Thread(() -> {
                byte[] raw = Touch.stop(dev);
                if (cancelled) {
                    toast(app, "تم الإلغاء");
                    return;
                }
                Touch.Rec r = Touch.parse(raw, dev, x, y);
                if (r == null) {
                    Store.log(app, "محاكي اللمس: ما قدرت أطلع لمسة كاملة من التسجيل (" + raw.length + " بايت من " + dev + ")");
                    toast(app, "ما قدرت أسجل اللمسة، جرّب مرة ثانية");
                    return;
                }
                String s = Store.sfx(slot);
                Store.prefs(app).edit()
                        .putString("rec" + s, r.encode())
                        .putString("point" + s, x + "," + y)
                        .remove("macro" + s)
                        .commit();
                Store.log(app, "محاكي اللمس: انحفظت لمستك لـ" + Store.slotName(slot) + " عند " + x + "," + y
                        + " (مدتها " + r.durMs + " ملي ثانية، من " + dev + ")");
                toast(app, "انحفظت لمستك عند " + x + "," + y + "، ارجع لتطبيق الضغطة");
            }, "autotap3-rec-stop").start();
        }
        return true;
    }
}
