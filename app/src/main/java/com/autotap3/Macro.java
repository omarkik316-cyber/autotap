package com.autotap3;

import android.content.Context;
import android.os.Build;
import android.util.Base64;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ماكرو اللمس: يسجّل كل لمساتك لمدة ٣ ثواني من شاشة اللمس نفسها (/dev/input)،
 * ويعيدها كلها بنفس الترتيب والتوقيت.
 */
final class Macro {

    private static final String BIN = "/data/local/tmp/autotap3_macro.bin";
    private static final int EV_SYN = 0, EV_KEY = 1, EV_ABS = 3, EV_MSC = 4;
    private static final int SYN_REPORT = 0, BTN_TOUCH = 0x14a, MSC_TIMESTAMP = 5;
    private static final int ABS_MT_SLOT = 0x2f, ABS_MT_POSITION_X = 0x35, ABS_MT_POSITION_Y = 0x36, ABS_MT_TRACKING_ID = 0x39;
    /** فجوة أقل من كذا بين الأحداث تنكتب مع بعض (ملي ثانية). */
    private static final int MERGE_MS = 10;

    final List<int[]> segments = new ArrayList<>(); // {أول حدث، عددها، انتظار قبلها بالملي ثانية}
    final List<int[]> taps = new ArrayList<>();     // أماكن نزول الإصبع على الشاشة {x,y}
    String dev;
    int size;
    int totalMs;
    byte[] events;

    private Macro() {
    }

    /** جهاز شاشة اللمس وأقصى قيم الإحداثيات الخام فيه: {dev, maxX, maxY}. */
    static String[] touchscreen() {
        String out = Root.run("getevent -lp 2>/dev/null", 15000);
        String cur = null, mx = null, my = null;
        Pattern max = Pattern.compile("max\\s+(\\d+)");
        for (String line : out.split("\n")) {
            String l = line.trim();
            if (l.startsWith("add device")) {
                if (cur != null && mx != null && my != null) break;
                int i = l.indexOf("/dev/input/");
                cur = i >= 0 ? l.substring(i).trim() : null;
                mx = null;
                my = null;
            } else if (cur != null && (l.contains("ABS_MT_POSITION_X") || l.contains("ABS_MT_POSITION_Y"))) {
                Matcher m = max.matcher(l);
                if (m.find()) {
                    if (l.contains("ABS_MT_POSITION_X")) mx = m.group(1);
                    else my = m.group(1);
                }
            }
        }
        if (cur == null || mx == null || my == null) return null;
        return new String[]{cur, mx, my};
    }

    /**
     * يسجّل: يبدأ يقرأ من شاشة اللمس، ينتظر أول لمسة (لين 20 ثانية)، وبعدها يكمل ٣ ثواني ويوقف.
     * يرجع الأحداث الخام. ينادى من خيط غير الرئيسي.
     */
    static byte[] record(String dev, int seconds) {
        String out = Root.run("pkill -f 'cat " + dev + "' 2>/dev/null\nrm -f " + BIN + "\n"
                + "(timeout 30 cat " + dev + " > " + BIN + " &)\n"
                + "i=0; while [ ! -s " + BIN + " ] && [ $i -lt 200 ]; do sleep 0.1; i=$((i+1)); done\n"
                + "sleep " + seconds + "\n"
                + "pkill -f 'cat " + dev + "' 2>/dev/null\nsleep 0.2\n"
                + "echo B64START\nbase64 " + BIN + " 2>/dev/null || toybox base64 " + BIN + "\necho B64END\n"
                + "rm -f " + BIN, (seconds + 40) * 1000L);
        int a = out.indexOf("B64START"), b = out.indexOf("B64END");
        if (a < 0 || b < a) return new byte[0];
        try {
            return Base64.decode(out.substring(a + 8, b).replaceAll("\\s", ""), Base64.DEFAULT);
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

    /**
     * يطلع الماكرو من التسجيل: من أول لمسة لين آخر مرة ترتفع فيها كل الأصابع.
     * maxX/maxY أقصى الإحداثيات الخام، و screenW/screenH مقاس الشاشة، عشان نعرف أماكن اللمسات.
     */
    static Macro parse(byte[] raw, String dev, int maxX, int maxY, int screenW, int screenH) {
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

        // أول نزول إصبع وبداية إطاره
        int downAt = -1;
        for (int i = 0; i < n && downAt < 0; i++) {
            if ((type[i] == EV_ABS && code[i] == ABS_MT_TRACKING_ID && value[i] != -1)
                    || (type[i] == EV_KEY && code[i] == BTN_TOUCH && value[i] == 1)) downAt = i;
        }
        if (downAt < 0) return null;
        int start = downAt;
        while (start > 0 && !(type[start - 1] == EV_SYN && code[start - 1] == SYN_REPORT)) start--;

        // نتابع الأصابع لين آخر إطار ما فيه ولا إصبع
        int slot = 0;
        Set<Integer> active = new HashSet<>();
        boolean btn = false, newDown = false;
        int[] lastX = new int[64], lastY = new int[64];
        java.util.Arrays.fill(lastX, -1);
        java.util.Arrays.fill(lastY, -1);
        int downSlot = 0;
        int end = -1;
        Macro m = new Macro();
        for (int i = start; i < n; i++) {
            if (type[i] == EV_ABS) {
                if (code[i] == ABS_MT_SLOT) slot = Math.max(0, Math.min(63, value[i]));
                else if (code[i] == ABS_MT_TRACKING_ID) {
                    if (value[i] == -1) active.remove(slot);
                    else if (active.add(slot)) {
                        newDown = true;
                        downSlot = slot;
                    }
                } else if (code[i] == ABS_MT_POSITION_X) lastX[slot] = value[i];
                else if (code[i] == ABS_MT_POSITION_Y) lastY[slot] = value[i];
            } else if (type[i] == EV_KEY && code[i] == BTN_TOUCH) {
                if (value[i] == 1 && !btn && active.isEmpty()) {
                    newDown = true;
                    downSlot = slot;
                }
                btn = value[i] == 1;
            } else if (type[i] == EV_SYN && code[i] == SYN_REPORT) {
                if (newDown && lastX[downSlot] >= 0 && lastY[downSlot] >= 0) {
                    m.taps.add(new int[]{
                            (int) ((long) lastX[downSlot] * screenW / (maxX + 1)),
                            (int) ((long) lastY[downSlot] * screenH / (maxY + 1)), i});
                }
                newDown = false;
                if (active.isEmpty() && !btn) end = i;
            }
        }
        if (end < 0) return null;
        // نشيل اللمسات اللي بدت بعد آخر رفع كامل للأصابع (ما تكملت)
        for (int k = m.taps.size() - 1; k >= 0; k--) {
            if (m.taps.get(k)[2] > end) m.taps.remove(k);
        }
        if (m.taps.isEmpty()) return null;

        // نبني الأحداث من جديد بدون أختام الوقت القديمة، ونقسمها حسب التوقيت
        List<Integer> keep = new ArrayList<>();
        for (int i = start; i <= end; i++) {
            if (type[i] == EV_MSC && code[i] == MSC_TIMESTAMP) continue;
            keep.add(i);
        }
        ByteBuffer out = ByteBuffer.allocate(keep.size() * size).order(ByteOrder.LITTLE_ENDIAN);
        long segStartUs = -1, prevFrameUs = -1;
        int segFirst = 0, count = 0, sleepMs = 0, frameFirst = 0;
        for (int k = 0; k < keep.size(); k++) {
            int i = keep.get(k);
            for (int z = 0; z < size - 8; z++) out.put((byte) 0);
            out.putShort((short) type[i]);
            out.putShort((short) code[i]);
            out.putInt(value[i]);
            if (k == frameFirst) {
                // أول حدث في إطار جديد: نقرر هل نبدأ قطعة جديدة
                if (prevFrameUs >= 0 && (us[i] - prevFrameUs) / 1000 >= MERGE_MS) {
                    m.segments.add(new int[]{segFirst, k - segFirst, sleepMs});
                    sleepMs = (int) ((us[i] - prevFrameUs) / 1000);
                    segFirst = k;
                }
                if (segStartUs < 0) segStartUs = us[i];
                prevFrameUs = us[i];
            }
            if (type[i] == EV_SYN && code[i] == SYN_REPORT) frameFirst = k + 1;
            count = k + 1;
        }
        m.segments.add(new int[]{segFirst, count - segFirst, sleepMs});
        m.dev = dev;
        m.size = size;
        m.events = out.array();
        m.totalMs = (int) ((us[end] - us[start]) / 1000);
        return m;
    }

    String encode() {
        StringBuilder seg = new StringBuilder(), tp = new StringBuilder();
        for (int[] s : segments) seg.append(seg.length() > 0 ? ";" : "").append(s[0]).append(':').append(s[1]).append(':').append(s[2]);
        for (int[] t : taps) tp.append(tp.length() > 0 ? ";" : "").append(t[0]).append(':').append(t[1]);
        return dev + "|" + size + "|" + totalMs + "|" + seg + "|" + tp + "|" + Base64.encodeToString(events, Base64.NO_WRAP);
    }

    static Macro decode(String s) {
        if (s == null || s.isEmpty()) return null;
        try {
            String[] a = s.split("\\|");
            if (a.length != 6) return null;
            Macro m = new Macro();
            m.dev = a[0];
            m.size = Integer.parseInt(a[1]);
            m.totalMs = Integer.parseInt(a[2]);
            for (String x : a[3].split(";")) {
                String[] p = x.split(":");
                m.segments.add(new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])});
            }
            for (String x : a[4].split(";")) {
                String[] p = x.split(":");
                m.taps.add(new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[1])});
            }
            m.events = Base64.decode(a[5], Base64.NO_WRAP);
            return m;
        } catch (Exception e) {
            return null;
        }
    }

    int[] lastTap() {
        return taps.get(taps.size() - 1);
    }

    /** سكربت الإعادة: يكتب كل قطعة لشاشة اللمس وينتظر بينها نفس الوقت اللي سجلته. */
    String script(String file) {
        StringBuilder sh = new StringBuilder();
        for (int[] s : segments) {
            if (s[2] > 0) {
                int wait = Math.max(0, s[2] - 2); // تقريباً وقت تشغيل dd
                sh.append("sleep ").append(String.format(Locale.US, "%.3f", wait / 1000.0)).append('\n');
            }
            sh.append("dd if='").append(file).append("' of=").append(dev).append(" bs=").append(size)
                    .append(" skip=").append(s[0]).append(" count=").append(s[1]).append(" 2>/dev/null\n");
        }
        sh.append("echo M_OK");
        return sh.toString();
    }

    /** يعيد الماكرو. يرجع true إذا انكتب كامل. */
    boolean replay(Context ctx) {
        try {
            File f = new File(ctx.getFilesDir(), "macro.bin");
            try (FileOutputStream o = new FileOutputStream(f)) {
                o.write(events);
            }
            return Root.run(script(f.getAbsolutePath()), totalMs + 20000L).contains("M_OK");
        } catch (Exception e) {
            return false;
        }
    }
}
