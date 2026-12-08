package com.autotap4;

import android.os.SystemClock;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/** الروت اختياري: يفعّل الخدمة لحالها ويعيد تشغيل التطبيق. كل شي ثاني يشتغل بدونه. */
final class Root {

    private static volatile Boolean available;

    private Root() {
    }

    static boolean available() {
        Boolean a = available;
        if (a == null) {
            a = run("id", 15000).contains("uid=0");
            available = a;
        }
        return a;
    }

    /** يفعّل خدمة الضغط بالروت (لو الجوال طفاها). يرجع true إذا الروت اشتغل. */
    static boolean enableService(android.content.Context ctx) {
        String pkg = ctx.getPackageName();
        // الأوامر لازم تتوجّه لنفس الملف اللي فيه التطبيق (الأساسي أو العمل)، وإلا تروح للملف الأساسي
        int u = android.os.Process.myUserHandle().hashCode();
        String su = u == 0 ? "" : "--user " + u + " ";
        String me = pkg + "/" + TapService.class.getName();
        StringBuilder sh = new StringBuilder();
        if (u == 0) {
            // خدمة إمكانية الوصول ما تشتغل إلا في الملف الأساسي
            sh.append("cur=$(settings get secure enabled_accessibility_services)\n")
                    .append("case \"$cur\" in *").append(me).append("*) ;; null|\"\") settings put secure enabled_accessibility_services ").append(me).append(";; ")
                    .append("*) settings put secure enabled_accessibility_services \"$cur:").append(me).append("\";; esac\n")
                    .append("settings put secure accessibility_enabled 1\n");
        }
        sh.append("appops set ").append(su).append(pkg).append(" SCHEDULE_EXACT_ALARM allow 2>/dev/null\n")
                .append("appops set ").append(su).append(pkg).append(" SYSTEM_ALERT_WINDOW allow 2>/dev/null\n")
                .append("pm grant ").append(su).append(pkg).append(" android.permission.SYSTEM_ALERT_WINDOW 2>/dev/null\n")
                .append("dumpsys deviceidle whitelist +").append(pkg).append(" >/dev/null 2>&1\n")
                .append("id");
        return run(sh.toString(), 20000).contains("uid=0");
    }

    static String run(String script, long timeoutMs) {
        Process p = null;
        try {
            p = new ProcessBuilder("su").redirectErrorStream(true).start();
            final InputStream in = p.getInputStream();
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            Thread reader = new Thread(() -> {
                byte[] buf = new byte[4096];
                try {
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        synchronized (out) {
                            out.write(buf, 0, n);
                        }
                    }
                } catch (Exception ignored) {
                    // انتهى
                }
            });
            reader.start();
            OutputStream os = p.getOutputStream();
            os.write((script + "\nexit\n").getBytes("UTF-8"));
            os.flush();
            os.close();
            long end = SystemClock.elapsedRealtime() + timeoutMs;
            while (true) {
                try {
                    p.exitValue();
                    break;
                } catch (IllegalThreadStateException running) {
                    if (SystemClock.elapsedRealtime() > end) {
                        p.destroy();
                        break;
                    }
                    SystemClock.sleep(50);
                }
            }
            reader.join(1500);
            synchronized (out) {
                return out.toString("UTF-8");
            }
        } catch (Exception e) {
            if (p != null) p.destroy();
            return "";
        }
    }
}
