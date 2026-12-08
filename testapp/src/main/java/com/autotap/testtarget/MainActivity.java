package com.autotap.testtarget;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.widget.Toast;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        final Handler h = new Handler(Looper.getMainLooper());
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(20, 40, 20, 20);
        TextView title = new TextView(this);
        title.setText("تطبيق التجربة");
        title.setTextSize(22);
        root.addView(title);
        final TextView result = new TextView(this);
        result.setTextSize(20);
        final Button btn = new Button(this);
        btn.setText("تسجيل الحضور");
        btn.setEnabled(false); // كأنه يحمّل
        root.addView(btn, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 130));
        root.addView(result);
        // زر «الخروج»: عنصر ما يستقبل إلا اللمس (مثل تطبيقات React Native)، ورسالة النجاح تنبيه مؤقت (Toast)
        final TextView out = new TextView(this);
        out.setText("تسجيل الخروج");
        out.setTextSize(20);
        out.setGravity(Gravity.CENTER);
        out.setBackgroundColor(0xFFFFE0B2);
        out.setOnTouchListener((v, e) -> {
            if (e.getAction() == MotionEvent.ACTION_UP) {
                Log.i("TESTTARGET", "OUT user=" + Process.myUserHandle().hashCode());
                Toast.makeText(this, "تم تسجيل الخروج بنجاح", Toast.LENGTH_LONG).show();
                // نفس اللي تسويه الإضافة بمتابعة Toast، عشان الاختبار يغطي رسالة النجاح المؤقتة
                com.autotap4.HookCore.onToast("تم تسجيل الخروج بنجاح");
            }
            return true;
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 130);
        lp.topMargin = 40;
        root.addView(out, lp);
        setContentView(root);
        final int user = Process.myUserHandle().hashCode();
        h.postDelayed(() -> btn.setEnabled(true), 2000);
        btn.setOnClickListener(v -> {
            Log.i("TESTTARGET", "CLICK user=" + user);
            btn.setEnabled(false);
            h.postDelayed(() -> {
                result.setText("تم تسجيل الحضور بنجاح");
                Log.i("TESTTARGET", "DONE user=" + user);
            }, 1500);
        });
        Log.i("TESTTARGET", "START user=" + user);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // نفس كود إضافة LSPosed، عشان الاختبار يغطي الضغط من داخل التطبيق
        com.autotap4.HookCore.setLogger(s -> Log.i("TESTTARGET", s));
        com.autotap4.HookCore.install(this);
    }
}
