package com.autotap.testtarget;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.Log;
import android.view.Gravity;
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
        root.setPadding(40, 300, 40, 40);
        TextView title = new TextView(this);
        title.setText("تطبيق التجربة");
        title.setTextSize(22);
        root.addView(title);
        final TextView result = new TextView(this);
        result.setTextSize(20);
        final Button btn = new Button(this);
        btn.setText("تسجيل الحضور");
        btn.setEnabled(false); // كأنه يحمّل
        root.addView(btn, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 220));
        root.addView(result);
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
}
