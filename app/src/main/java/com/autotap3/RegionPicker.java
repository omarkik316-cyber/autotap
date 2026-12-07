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

/** طبقة شفافة فوق التطبيق تسحب فيها مربع حول الزر. */
@SuppressLint("ViewConstructor")
final class RegionPicker extends View {

    private final String key;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int[] loc = new int[2];
    private float x1, y1, x2, y2;
    private boolean dragging;

    private RegionPicker(Context c, String key) {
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
                wm.addView(new RegionPicker(app, key), lp);
            } catch (Exception e) {
                Store.log(app, "ما قدرت أعرض أداة التحديد: " + e.getMessage());
            }
        }, delayMs);
    }

    @Override
    protected void onDraw(Canvas c) {
        float sd = getResources().getDisplayMetrics().scaledDensity;
        c.drawColor(0x33000000);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(18 * sd);
        paint.setColor(0xDD000000);
        float ty = getHeight() / 8f;
        c.drawRect(0, ty - 30 * sd, getWidth(), ty + 14 * sd, paint);
        paint.setColor(0xFFFFFFFF);
        c.drawText("اسحب مربع حول الزر (لمسة وحدة = إلغاء)", getWidth() / 2f, ty, paint);
        if (dragging) {
            getLocationOnScreen(loc);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x33FF1744);
            float l = Math.min(x1, x2) - loc[0], t = Math.min(y1, y2) - loc[1];
            float r = Math.max(x1, x2) - loc[0], b = Math.max(y1, y2) - loc[1];
            c.drawRect(l, t, r, b, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3 * sd);
            paint.setColor(0xFFFF1744);
            c.drawRect(l, t, r, b, paint);
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_DOWN) {
            x1 = e.getRawX();
            y1 = e.getRawY();
            dragging = true;
        }
        x2 = e.getRawX();
        y2 = e.getRawY();
        invalidate();
        if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
            ((WindowManager) getContext().getSystemService(Context.WINDOW_SERVICE)).removeView(this);
            boolean ok = Math.abs(x2 - x1) > 40 && Math.abs(y2 - y1) > 40;
            if (ok) {
                String v = (int) Math.min(x1, x2) + "," + (int) Math.min(y1, y2) + ","
                        + (int) Math.max(x1, x2) + "," + (int) Math.max(y1, y2);
                Store.prefs(getContext()).edit().putString(key, v).commit();
                Store.log(getContext(), "انحفظت المنطقة: " + v);
            }
            Toast.makeText(getContext(), ok ? "انحفظت المنطقة، ارجع لتطبيق الضغطة" : "تم الإلغاء", Toast.LENGTH_LONG).show();
        }
        return true;
    }
}
