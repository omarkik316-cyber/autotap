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
        String me = ctx.getPackageName() + "/" + TapService.class.getName();
        String out = run("cur=$(settings get secure enabled_accessibility_services)\n"
                + "case \"$cur\" in *" + me + "*) ;; null|\"\") settings put secure enabled_accessibility_services " + me + ";; "
                + "*) settings put secure enabled_accessibility_services \"$cur:" + me + "\";; esac\n"
                + "settings put secure accessibility_enabled 1\n"
                + "appops set " + ctx.getPackageName() + " SCHEDULE_EXACT_ALARM allow 2>/dev/null\n"
                + "appops set " + ctx.getPackageName() + " SYSTEM_ALERT_WINDOW allow 2>/dev/null\n"
                + "dumpsys deviceidle whitelist +" + ctx.getPackageName() + " >/dev/null 2>&1\n"
                + "id", 20000);
        return out.contains("uid=0");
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
