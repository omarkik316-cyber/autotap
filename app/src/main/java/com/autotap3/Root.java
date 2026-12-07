package com.autotap3;

import android.os.SystemClock;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** تشغيل أوامر بصلاحية الروت. */
final class Root {

    private Root() {
    }

    /** رقم المستخدم اللي التطبيق مثبت فيه: 0 للملف الأساسي، وغيره لملف العمل أو المستخدمين الثانيين. */
    static int user() {
        return android.os.Process.myUid() / 100000;
    }

    /** يضاف لأوامر am و appops عشان تشتغل على نفس الملف اللي فيه التطبيق (مهم لملف العمل). */
    static String userArg() {
        return "--user " + user() + " ";
    }

    /** يحط النص بين علامتي تنصيص آمنة للشل. */
    static String q(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    static boolean isRoot() {
        return run("id", 20000).contains("uid=0");
    }

    static String run(String script, long timeoutMs) {
        Process p = null;
        try {
            p = new ProcessBuilder("su").redirectErrorStream(true).start();
            final InputStream in = p.getInputStream();
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            Thread reader = new Thread(() -> {
                byte[] buf = new byte[8192];
                try {
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        synchronized (out) {
                            out.write(buf, 0, n);
                        }
                    }
                } catch (IOException ignored) {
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
            reader.join(2000);
            synchronized (out) {
                return out.toString("UTF-8");
            }
        } catch (Exception e) {
            if (p != null) p.destroy();
            return "";
        }
    }
}
