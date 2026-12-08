package com.autotap3;

import android.content.Context;
import android.os.Build;
import android.util.Base64;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * محاكي اللمس: يسجّل لمسة إصبعك الحقيقية من شاشة اللمس نفسها (/dev/input) ويرجّعها لها.
 * أندرويد والتطبيق يشوفون اللمسة جاية من جهاز اللمس الحقيقي، مثل إصبعك بالضبط.
 */
final class Touch {

    private static final String REC_BIN = "/data/local/tmp/autotap3_rec.bin";

    private static final int EV_SYN = 0, EV_KEY = 1, EV_ABS = 3, EV_MSC = 4;
    private static final int SYN_REPORT = 0, BTN_TOUCH = 0x14a, ABS_MT_TRACKING_ID = 0x39, MSC_TIMESTAMP = 5;

    private Touch() {
    }

    /** لمسة مسجلة جاهزة للإعادة. */
    static final class Rec {
        String dev;
        int size;    // حجم الحدث الواحد بالبايت (24 للجوالات 64 بت)
        int durMs;   // المدة بين نزول الإصبع ورفعه
        int x, y;    // مكانها على الشاشة
        byte[] down; // أحداث نزول الإصبع
        byte[] up;   // أحداث رفع الإصبع

        String encode() {
            return dev + "|" + size + "|" + durMs + "|" + x + "," + y + "|"
                    + Base64.encodeToString(down, Base64.NO_WRAP) + "|" + Base64.encodeToString(up, Base64.NO_WRAP);
        }

        static Rec decode(String s) {
            if (s == null || s.isEmpty()) return null;
            try {
                String[] a = s.split("\\|");
                if (a.length != 6) return null;
                Rec r = new Rec();
                r.dev = a[0];
                r.size = Integer.parseInt(a[1]);
                r.durMs = Integer.parseInt(a[2]);
                String[] xy = a[3].split(",");
                r.x = Integer.parseInt(xy[0]);
                r.y = Integer.parseInt(xy[1]);
                r.down = Base64.decode(a[4], Base64.NO_WRAP);
                r.up = Base64.decode(a[5], Base64.NO_WRAP);
                return r;
            } catch (Exception e) {
                return null;
            }
        }
    }

    /** يلقى جهاز شاشة اللمس (اللي يدعم ABS_MT_POSITION_X). */
    static String findTouchscreen() {
        String out = Root.run("getevent -lp 2>/dev/null", 15000);
        String cur = null;
        for (String line : out.split("\n")) {
            String l = line.trim();
            if (l.startsWith("add device")) {
                int i = l.indexOf("/dev/input/");
                cur = i >= 0 ? l.substring(i).trim() : null;
            } else if (cur != null && l.contains("ABS_MT_POSITION_X")) {
                return cur;
            }
        }
        return null;
    }

    /** يبدأ يسجّل كل اللي يصير على شاشة اللمس (لين ينادى stop أو تمر دقيقة). */
    static boolean start(String dev) {
        String out = Root.run("pkill -f 'cat " + dev + "' 2>/dev/null\n"
                + "rm -f " + REC_BIN + "\n"
                + "setsid sh -c 'exec timeout 60 cat " + dev + " > " + REC_BIN + "' </dev/null >/dev/null 2>&1 &\n"
                + "sleep 0.4\necho REC_OK", 15000);
        return out.contains("REC_OK");
    }

    /** يوقف التسجيل ويرجع الأحداث الخام. */
    static byte[] stop(String dev) {
        String out = Root.run("sleep 0.3\npkill -f 'cat " + dev + "' 2>/dev/null\nsleep 0.2\n"
                + "echo B64START\nbase64 " + REC_BIN + " 2>/dev/null || toybox base64 " + REC_BIN + "\necho B64END\n"
                + "rm -f " + REC_BIN, 20000);
        int a = out.indexOf("B64START"), b = out.indexOf("B64END");
        if (a < 0 || b < a) return new byte[0];
        String b64 = out.substring(a + 8, b).replaceAll("\\s", "");
        try {
            return Base64.decode(b64, Base64.DEFAULT);
        } catch (IllegalArgumentException e) {
            return new byte[0];
        }
    }

    private static boolean plausible(byte[] raw, int size) {
        if (raw.length == 0 || raw.length % size != 0) return false;
        ByteBuffer bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        for (int off = 0; off < raw.length; off += size) {
            int type = bb.getShort(off + size - 8) & 0xffff;
            if (type != EV_SYN && type != EV_KEY && type != EV_ABS && type != EV_MSC) return false;
        }
        return true;
    }

    /** يطلع أول لمسة كاملة (نزول ورفع) من التسجيل. يرجع null إذا ما لقى. */
    static Rec parse(byte[] raw, String dev, int x, int y) {
        int size = Build.SUPPORTED_64_BIT_ABIS.length > 0 ? 24 : 16;
        if (!plausible(raw, size)) size = size == 24 ? 16 : 24;
        if (!plausible(raw, size)) return null;

        ByteBuffer bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        int n = raw.length / size;
        int[] type = new int[n], code = new int[n], value = new int[n];
        long[] us = new long[n];
        for (int i = 0; i < n; i++) {
            int off = i * size;
            long sec = size == 24 ? bb.getLong(off) : bb.getInt(off) & 0xffffffffL;
            long usec = size == 24 ? bb.getLong(off + 8) : bb.getInt(off + 4) & 0xffffffffL;
            us[i] = sec * 1000000L + usec;
            type[i] = bb.getShort(off + size - 8) & 0xffff;
            code[i] = bb.getShort(off + size - 6) & 0xffff;
            value[i] = bb.getInt(off + size - 4);
        }

        int downAt = -1;
        for (int i = 0; i < n && downAt < 0; i++) {
            if ((type[i] == EV_ABS && code[i] == ABS_MT_TRACKING_ID && value[i] != -1)
                    || (type[i] == EV_KEY && code[i] == BTN_TOUCH && value[i] == 1)) downAt = i;
        }
        if (downAt < 0) return null;
        int start = downAt;
        while (start > 0 && !(type[start - 1] == EV_SYN && code[start - 1] == SYN_REPORT)) start--;

        int upAt = -1;
        for (int i = downAt + 1; i < n && upAt < 0; i++) {
            if ((type[i] == EV_ABS && code[i] == ABS_MT_TRACKING_ID && value[i] == -1)
                    || (type[i] == EV_KEY && code[i] == BTN_TOUCH && value[i] == 0)) upAt = i;
        }
        if (upAt < 0) return null;
        int upStart = upAt;
        while (upStart > downAt && !(type[upStart - 1] == EV_SYN && code[upStart - 1] == SYN_REPORT)) upStart--;
        int upEnd = upAt;
        while (upEnd < n && !(type[upEnd] == EV_SYN && code[upEnd] == SYN_REPORT)) upEnd++;
        if (upEnd >= n) return null;

        Rec r = new Rec();
        r.dev = dev;
        r.size = size;
        r.x = x;
        r.y = y;
        r.durMs = (int) Math.max(30, Math.min(400, (us[upStart] - us[start]) / 1000));
        r.down = pack(type, code, value, start, upStart - 1, size);
        r.up = pack(type, code, value, upStart, upEnd, size);
        return r;
    }

    /** يبني الأحداث من جديد بأوقات صفر (الكيرنل يحط الوقت الصحيح) ويشيل أختام الوقت القديمة. */
    private static byte[] pack(int[] type, int[] code, int[] value, int from, int to, int size) {
        List<Integer> keep = new ArrayList<>();
        for (int i = from; i <= to; i++) {
            if (type[i] == EV_MSC && code[i] == MSC_TIMESTAMP) continue;
            keep.add(i);
        }
        ByteBuffer bb = ByteBuffer.allocate(keep.size() * size).order(ByteOrder.LITTLE_ENDIAN);
        for (int i : keep) {
            for (int k = 0; k < size - 8; k++) bb.put((byte) 0);
            bb.putShort((short) type[i]);
            bb.putShort((short) code[i]);
            bb.putInt(value[i]);
        }
        return bb.array();
    }

    /** يرجّع اللمسة المسجلة لشاشة اللمس. يرجع true إذا انكتبت. */
    static boolean replay(Context ctx, Rec r) {
        try {
            File dir = ctx.getFilesDir();
            File down = new File(dir, "touch_down.bin"), up = new File(dir, "touch_up.bin");
            try (FileOutputStream o = new FileOutputStream(down)) {
                o.write(r.down);
            }
            try (FileOutputStream o = new FileOutputStream(up)) {
                o.write(r.up);
            }
            String sh = "cat '" + down.getAbsolutePath() + "' > " + r.dev + " && echo D_OK\n"
                    + "sleep " + String.format(Locale.US, "%.3f", r.durMs / 1000.0) + "\n"
                    + "cat '" + up.getAbsolutePath() + "' > " + r.dev + " && echo U_OK";
            String out = Root.run(sh, 10000);
            return out.contains("D_OK") && out.contains("U_OK");
        } catch (Exception e) {
            return false;
        }
    }
}
