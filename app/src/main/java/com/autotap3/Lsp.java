package com.autotap3;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** يكلّم إضافة LSPosed اللي شغالة داخل التطبيق المستهدف (انظر Hook). */
final class Lsp {

    static final String ACTION = "com.autotap3.LSP_REQUEST";
    static final String REPLY = "com.autotap3.LSP_REPLY";
    /** صلاحية بتوقيع التطبيق: ما يقدر يرسل طلب ضغط إلا «ضغطة مجدولة» نفسه. */
    static final String PERMISSION = "com.autotap3.permission.LSP";

    private Lsp() {
    }

    /**
     * يرسل طلب (ping أو tap عند x,y بإحداثيات الشاشة) وينتظر الرد.
     * يرجع رسالة الإضافة إذا نجح، أو null إذا ما ردت أو ما قدرت.
     * لا تناديه من الخيط الرئيسي.
     */
    static String request(Context ctx, String pkg, String op, int x, int y, long timeoutMs) {
        if (pkg == null || pkg.isEmpty()) return null;
        final Context app = ctx.getApplicationContext();
        final String id = UUID.randomUUID().toString();
        final String[] msg = new String[1];
        final boolean[] ok = new boolean[1];
        final CountDownLatch done = new CountDownLatch(1);

        BroadcastReceiver r = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                if (!id.equals(i.getStringExtra("id"))) return;
                msg[0] = i.getStringExtra("msg");
                ok[0] = i.getBooleanExtra("ok", false);
                done.countDown();
            }
        };
        IntentFilter f = new IntentFilter(REPLY);
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(r, f, Context.RECEIVER_EXPORTED);
        else app.registerReceiver(r, f);
        // الرد يجي عن طريق PendingIntent باسم تطبيقنا، عشان قيود رؤية التطبيقات في أندرويد 11+ ما تمنعه
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
        PendingIntent pi = PendingIntent.getBroadcast(app, 4242,
                new Intent(REPLY).setPackage(app.getPackageName()), flags);
        try {
            Intent i = new Intent(ACTION)
                    .setPackage(pkg)
                    .putExtra("id", id)
                    .putExtra("op", op)
                    .putExtra("x", x)
                    .putExtra("y", y)
                    .putExtra("reply", app.getPackageName())
                    .putExtra("pi", pi);
            app.sendBroadcast(i);
            done.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            try {
                app.unregisterReceiver(r);
            } catch (Exception ignored) {
                // انشال
            }
        }
        if (msg[0] != null && !ok[0]) {
            Store.log(app, "LSPosed ما قدر: " + msg[0]);
            return null;
        }
        return ok[0] ? msg[0] : null;
    }
}
