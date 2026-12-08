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

/** طبقة فوق التطبيق: تلمس مكان الزر بإصبعك، تقدر تسحب لين تضبطه، وترفع إصبعك عشان ينحفظ. */
@SuppressLint("ViewConstructor")
final class PointPicker extends View {

    private final String key;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int[] loc = new int[2];
    private float rx, ry;
    private boolean touching;
    private boolean cancel;

    private PointPicker(Context c, String key) {
        super(c);
        this.key = key;
    }

    static void showLater(Context ctx, String key, long delayMs) {
        final Context app = ctx.getApplicationContext();
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            try {
                WindowManager wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
                WindowManager.LayoutParams lp = Overlay.params(
                        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, true);
                wm.addView(new PointPicker(app, key), lp);
            } catch (Exception e) {
                Store.log(app, "ما قدرت أعرض أداة تحديد المكان: " + e.getMessage());
            }
        }, delayMs);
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
        paint.setTextSize(17 * sd);
        paint.setColor(0xDD000000);
        float ty = getHeight() / 8f;
        c.drawRect(0, ty - 44 * sd, getWidth(), bandBottom(), paint);
        paint.setColor(0xFFFFFFFF);
        c.drawText("المس مكان الزر، اسحب لين تضبطه، وارفع إصبعك للحفظ", getWidth() / 2f, ty - 16 * sd, paint);
        paint.setTextSize(14 * sd);
        paint.setColor(0xFFFFCDD2);
        c.drawText("(المس هذا الشريط للإلغاء)", getWidth() / 2f, ty + 8 * sd, paint);

        if (touching) {
            getLocationOnScreen(loc);
            float x = rx - loc[0], y = ry - loc[1];
            float r = 26 * getResources().getDisplayMetrics().density;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2 * sd);
            paint.setColor(0xFFFF1744);
            c.drawLine(0, y, getWidth(), y, paint);
            c.drawLine(x, 0, x, getHeight(), paint);
            paint.setStrokeWidth(4 * sd);
            c.drawCircle(x, y, r, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setTextSize(15 * sd);
            paint.setColor(0xCC000000);
            String s = (int) rx + "," + (int) ry;
            float ly = y + r + 30 * sd > getHeight() ? y - r - 14 * sd : y + r + 30 * sd;
            float w = paint.measureText(s) / 2 + 10 * sd;
            c.drawRect(x - w, ly - 20 * sd, x + w, ly + 8 * sd, paint);
            paint.setColor(0xFFFFFFFF);
            c.drawText(s, x, ly, paint);
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        getLocationOnScreen(loc);
        if (e.getAction() == MotionEvent.ACTION_DOWN) {
            cancel = e.getRawY() - loc[1] < bandBottom();
        }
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
                // مكان جديد يلغي اللمسة المسجلة القديمة (كانت على المكان القديم)
                Store.prefs(getContext()).edit().putString(key, v).remove(key.replace("point", "rec"))
                        .remove(key.replace("point", "macro")).commit();
                Store.log(getContext(), "انحفظ مكان الضغطة: " + v);
                Toast.makeText(getContext(), "انحفظ المكان " + v + "، ارجع لتطبيق الضغطة", Toast.LENGTH_LONG).show();
            }
        }
        return true;
    }
}
