package com.autotap3;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/** يرجع يضبط المنبه بعد إعادة التشغيل أو تحديث التطبيق أو تغيير الوقت. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        SharedPreferences p = Store.prefs(ctx);
        if (!p.getBoolean("armed", false)) return;
        long next = p.getLong("next", 0);
        if (next > 0 && next < System.currentTimeMillis() - 60000
                && Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            Store.log(ctx, "فات موعد " + Store.slotName(p.getInt("nextSlot", 0)) + " والجوال طافي، ما تم تنفيذه");
        }
        Scheduler.schedule(ctx);
    }
}
