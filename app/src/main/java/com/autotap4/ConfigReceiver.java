package com.autotap4;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/**
 * ضبط وتشغيل بأوامر الروت (للاختبار والأتمتة). غير مكشوف لباقي التطبيقات:
 * ما يقدر يرسل له إلا النظام أو الروت.
 * مثال: am broadcast -n com.autotap4/.ConfigReceiver --esa set 's:button=تسجيل,i:tries=3' --ez run true
 */
public class ConfigReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent in) {
        SharedPreferences.Editor e = Prefs.get(ctx).edit();
        String[] set = in.getStringArrayExtra("set");
        if (set != null) {
            for (String kv : set) {
                int c = kv.indexOf(':'), eq = kv.indexOf('=');
                if (c < 0 || eq < c) continue;
                String type = kv.substring(0, c), key = kv.substring(c + 1, eq), val = kv.substring(eq + 1);
                switch (type) {
                    case "i":
                        e.putInt(key, Integer.parseInt(val.trim()));
                        break;
                    case "l":
                        e.putLong(key, Long.parseLong(val.trim()));
                        break;
                    case "b":
                        e.putBoolean(key, Boolean.parseBoolean(val.trim()));
                        break;
                    case "r":
                        e.remove(key);
                        break;
                    default:
                        e.putString(key, val);
                }
            }
        }
        e.commit();
        if (in.getBooleanExtra("clearLog", false)) Prefs.get(ctx).edit().remove("log").commit();
        if (in.getBooleanExtra("schedule", false)) {
            Prefs.get(ctx).edit().putBoolean("armed", true).commit();
            setResultData(Scheduler.schedule(ctx, false));
        }
        if (in.getBooleanExtra("run", false)) {
            RunService.start(ctx, new Intent(ctx, RunService.class)
                    .putExtra("slot", in.getIntExtra("slot", 0))
                    .putExtra("check", in.getBooleanExtra("check", false)));
        }
        if (in.getBooleanExtra("ping", false)) {
            final PendingResult pr = goAsync();
            final Context app = ctx.getApplicationContext();
            new Thread(() -> {
                try {
                    String r = Lsp.ping(app, Prefs.get(app).getString("pkg", ""), Prefs.get(app).getLong("user", -1), 3000);
                    pr.setResultData(r != null ? "LSP_OK " + r : "LSP_FAIL " + Lsp.lastError);
                } finally {
                    pr.finish();
                }
            }).start();
            return;
        }
        if (in.getBooleanExtra("dump", false)) {
            setResultData("service=" + TapService.on() + " running=" + RunService.isRunning() + "\n"
                    + Prefs.get(ctx).getString("log", ""));
        }
    }
}
