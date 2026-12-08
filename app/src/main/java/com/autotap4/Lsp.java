package com.autotap4;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Process;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * يكلّم إضافة LSPosed اللي شغالة داخل التطبيق المستهدف (HookCore).
 * إذا كان التطبيق في نفس الملف: بث مباشر. وإذا كان في ملف ثاني (العمل): عن طريق الروت.
 */
final class Lsp {

    /** آخر سبب فشل، للسجل. */
    static volatile String lastError = "";

    private static final Pattern DATA = Pattern.compile("data=\"(.*?)\"", Pattern.DOTALL);

    private Lsp() {
    }

    /** طلب: اسم العملية وبقية القيم. */
    static final class Req {
        final Map<String, Object> extras = new LinkedHashMap<>();

        Req(String op) {
            extras.put("op", op);
        }

        Req put(String k, Object v) {
            extras.put(k, v);
            return this;
        }
    }

    static boolean sameProfile(Context ctx, long userSerial) {
        return Apps.user(ctx, userSerial).equals(Process.myUserHandle());
    }

    /**
     * يرسل الطلب وينتظر الرد. يرجع محتوى الرد إذا نجح، أو null مع ضبط lastError.
     * لا تناديه من الخيط الرئيسي.
     */
    static String send(Context ctx, String pkg, long userSerial, Req req, long timeoutMs) {
        lastError = "";
        if (pkg == null || pkg.isEmpty()) {
            lastError = "ما فيه تطبيق مختار";
            return null;
        }
        String reply = sameProfile(ctx, userSerial)
                ? direct(ctx, pkg, req, timeoutMs)
                : viaRoot(ctx, pkg, userSerial, req, timeoutMs);
        if (reply == null) {
            if (lastError.isEmpty()) lastError = "الإضافة ما ردت";
            return null;
        }
        if (reply.startsWith("OK|")) return reply.substring(3);
        lastError = reply.startsWith("ERR|") ? reply.substring(4) : reply;
        return null;
    }

    /** بث مرتب داخل نفس الملف: الرد يجي في نتيجة البث. */
    private static String direct(Context ctx, String pkg, Req req, long timeoutMs) {
        final Context app = ctx.getApplicationContext();
        Intent i = new Intent(HookCore.ACTION).setPackage(pkg).addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
        for (Map.Entry<String, Object> e : req.extras.entrySet()) {
            Object v = e.getValue();
            if (v instanceof Integer) i.putExtra(e.getKey(), (Integer) v);
            else if (v instanceof Long) i.putExtra(e.getKey(), (Long) v);
            else i.putExtra(e.getKey(), String.valueOf(v));
        }
        final String[] out = new String[1];
        final CountDownLatch done = new CountDownLatch(1);
        try {
            app.sendOrderedBroadcast(i, null, new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent in) {
                    out[0] = getResultData();
                    done.countDown();
                }
            }, null, 0, null, null);
            done.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            lastError = "ما قدرت أرسل للإضافة: " + e.getMessage();
            return null;
        }
        return out[0];
    }

    /** ملف ثاني (العمل): نرسل البث بالروت ونقرأ الرد من مخرجات am. */
    private static String viaRoot(Context ctx, String pkg, long userSerial, Req req, long timeoutMs) {
        if (!Root.available()) {
            lastError = "التطبيق المستهدف في ملف ثاني (العمل)، ويحتاج روت عشان توصله الطلبات."
                    + " ثبّت «ضغطة مجدولة» داخل نفس الملف، أو فعّل الروت";
            return null;
        }
        List<String> args = new ArrayList<>();
        args.add("am broadcast --user " + Apps.userId(ctx, userSerial)
                + " -a " + HookCore.ACTION + " -p " + sh(pkg) + " --receiver-foreground");
        for (Map.Entry<String, Object> e : req.extras.entrySet()) {
            Object v = e.getValue();
            if (v instanceof Integer) args.add("--ei " + e.getKey() + " " + v);
            else if (v instanceof Long) args.add("--el " + e.getKey() + " " + v);
            else args.add("--es " + e.getKey() + " " + sh(String.valueOf(v)));
        }
        StringBuilder cmd = new StringBuilder();
        for (String a : args) cmd.append(a).append(' ');
        String out = Root.run(cmd.toString(), timeoutMs + 3000);
        Matcher m = DATA.matcher(out);
        String last = null;
        while (m.find()) last = m.group(1);
        if (last == null && out.contains("Broadcast completed")) lastError = "الإضافة ما ردت (التطبيق مو شغال أو الإضافة مو مفعّلة عليه)";
        return last;
    }

    /** نص آمن للشل. */
    private static String sh(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    // ---------------------------------------------------------------- العمليات

    static String ping(Context c, String pkg, long user, long timeout) {
        return send(c, pkg, user, new Req("ping"), timeout);
    }

    static Boolean shown(Context c, String pkg, long user) {
        String r = send(c, pkg, user, new Req("shown"), 4000);
        return r == null ? null : "1".equals(r);
    }

    static List<Runner.Btn> find(Context c, String pkg, long user, String text) {
        List<Runner.Btn> out = new ArrayList<>();
        String r = send(c, pkg, user, new Req("find").put("text", text), 5000);
        if (r == null || r.isEmpty()) return out;
        for (String part : r.split(";")) {
            String[] a = part.split(",");
            if (a.length != 3) continue;
            try {
                out.add(new Runner.Btn(Integer.parseInt(a[0]), Integer.parseInt(a[1]), "1".equals(a[2]), null));
            } catch (NumberFormatException ignored) {
                // نتجاهل الجزء الخربان
            }
        }
        return out;
    }

    static List<String> texts(Context c, String pkg, long user) {
        List<String> out = new ArrayList<>();
        String r = send(c, pkg, user, new Req("texts"), 5000);
        if (r == null || r.isEmpty()) return out;
        for (String s : r.split(HookCore.SEP)) if (!s.isEmpty()) out.add(s);
        return out;
    }

    static Boolean has(Context c, String pkg, long user, String text, long since) {
        String r = send(c, pkg, user, new Req("has").put("text", text).put("since", since), 5000);
        return r == null ? null : "1".equals(r);
    }

    static String tap(Context c, String pkg, long user, int x, int y, int ms) {
        return send(c, pkg, user, new Req("tap").put("x", x).put("y", y).put("ms", ms), ms + 5000L);
    }

    static String clickAt(Context c, String pkg, long user, int x, int y) {
        return send(c, pkg, user, new Req("click").put("x", x).put("y", y), 5000);
    }

    static String clickText(Context c, String pkg, long user, String text, int which) {
        return send(c, pkg, user, new Req("text").put("text", text).put("which", which), 5000);
    }
}
