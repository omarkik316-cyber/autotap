package com.autotap3;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** يوصله منبه أندرويد ويشغّل خدمة التنفيذ. */
public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        Store.log(ctx, "⏰ وصل المنبه");
        Intent s = new Intent(ctx, RunService.class)
                .putExtra("at", intent.getLongExtra("at", -1))
                .putExtra("test", intent.getBooleanExtra("test", false))
                .putExtra("slot", intent.getIntExtra("slot", 0));
        if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(s);
        else ctx.startService(s);
    }
}
