package com.autotap3;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

/**
 * تسجيل ماكرو اللمس: شريط أحمر فوق الشاشة (ما يمسك اللمس، لمساتك توصل للتطبيق عادي)،
 * والتسجيل يبدأ من أول لمسة ويكمل ٣ ثواني.
 */
@SuppressLint("ViewConstructor")
final class MacroOverlay extends View {

    static final int SECONDS = 3;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private MacroOverlay(Context c) {
        super(c);
    }

    private static void toast(Context app, String s) {
        MAIN.post(() -> Toast.makeText(app, s, Toast.LENGTH_LONG).show());
    }

    @SuppressWarnings("deprecation")
    static void showLater(Context ctx, int slot, long delayMs) {
        final Context app = ctx.getApplicationContext();
        MAIN.postDelayed(() -> {
            final WindowManager wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
            final DisplayMetrics real = new DisplayMetrics();
            wm.getDefaultDisplay().getRealMetrics(real);
            final MacroOverlay banner = new MacroOverlay(app);
            float dp = app.getResources().getDisplayMetrics().density;
            WindowManager.LayoutParams lp = Overlay.params(WindowManager.LayoutParams.MATCH_PARENT, (int) (64 * dp), false);
            lp.alpha = 0.8f; // أندرويد 12+ يمنع اللمس تحت النوافذ الأعتم من كذا
            try {
                wm.addView(banner, lp);
            } catch (Exception e) {
                Store.log(app, "ما قدرت أعرض شريط التسجيل: " + e.getMessage());
                return;
            }
            new Thread(() -> {
                String[] ts = Macro.touchscreen();
                Macro m = null;
                String err = null;
                if (ts == null) {
                    err = "ما لقيت شاشة اللمس، تأكد إن الروت شغال";
                } else {
                    byte[] raw = Macro.record(ts[0], SECONDS);
                    m = Macro.parse(raw, ts[0], Integer.parseInt(ts[1]), Integer.parseInt(ts[2]),
                            real.widthPixels, real.heightPixels);
                    if (m == null) {
                        err = "ما قدرت أطلع لمسات كاملة من التسجيل، جرّب مرة ثانية وارفع إصبعك قبل ما تخلص الثلاث ثواني";
                        Store.log(app, "ماكرو اللمس: فشل التسجيل (" + raw.length + " بايت من " + ts[0] + ")");
                    }
                }
                MAIN.post(() -> {
                    try {
                        wm.removeView(banner);
                    } catch (Exception ignored) {
                        // انشالت
                    }
                });
                if (m == null) {
                    toast(app, err);
                    return;
                }
                String s = Store.sfx(slot);
                int[] last = m.lastTap();
                Store.prefs(app).edit()
                        .putString("macro" + s, m.encode())
                        .putString("point" + s, last[0] + "," + last[1])
                        .remove("rec" + s)
                        .commit();
                StringBuilder where = new StringBuilder();
                for (int i = 0; i < m.taps.size(); i++) {
                    where.append(i == 0 ? "" : "، ").append(i + 1).append(") ").append(m.taps.get(i)[0]).append(',').append(m.taps.get(i)[1]);
                }
                Store.log(app, "ماكرو اللمس لـ" + Store.slotName(slot) + ": " + m.taps.size() + " لمسات في "
                        + m.totalMs + " ملي ثانية: " + where);
                toast(app, "انحفظت " + m.taps.size() + " لمسات، ارجع لتطبيق الضغطة");
            }, "autotap3-macro").start();
        }, delayMs);
    }

    @Override
    protected void onDraw(Canvas c) {
        float sd = getResources().getDisplayMetrics().scaledDensity;
        c.drawColor(0xEEB71C1C);
        paint.setColor(0xFFFFFFFF);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(16 * sd);
        c.drawText("🔴 أسجّل لمساتك: ابدأ الحين، عندك " + SECONDS + " ثواني من أول لمسة",
                getWidth() / 2f, getHeight() / 2f - 2 * sd, paint);
        paint.setTextSize(12 * sd);
        paint.setColor(0xFFFFCDD2);
        c.drawText("لمساتك توصل للتطبيق عادي، والشريط يختفي لما يخلص", getWidth() / 2f, getHeight() / 2f + 16 * sd, paint);
    }
}
