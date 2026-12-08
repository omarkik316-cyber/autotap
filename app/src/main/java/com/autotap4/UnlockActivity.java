package com.autotap4;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowManager;

/**
 * شاشة شفافة: تشغّل الشاشة وتفتح قفل السحب، وبعدها تفتح التطبيق المستهدف وتختفي.
 * (فتح التطبيق من شاشة ظاهرة أضمن من فتحه من الخلفية.)
 */
public class UnlockActivity extends Activity {

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                    | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                    | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD);
        }
        KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        // إذا ما جا رد فتح القفل (يصير لما ينطلب مرتين ورا بعض)، نفتح التطبيق على أي حال
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(this::openTarget, 1500);
        if (Build.VERSION.SDK_INT >= 26 && km.isKeyguardLocked()) {
            km.requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
                @Override
                public void onDismissSucceeded() {
                    openTarget();
                }

                @Override
                public void onDismissError() {
                    openTarget();
                }

                @Override
                public void onDismissCancelled() {
                    openTarget();
                }
            });
        } else {
            openTarget();
        }
    }

    private boolean opened;

    private void openTarget() {
        if (opened) return;
        opened = true;
        String pkg = getIntent().getStringExtra("pkg");
        long user = getIntent().getLongExtra("user", -1);
        if (pkg != null && !pkg.isEmpty() && !Apps.launch(this, pkg, user)) {
            Prefs.log(this, "التطبيق المختار غير موجود");
        }
        finish();
        overridePendingTransition(0, 0);
    }
}
