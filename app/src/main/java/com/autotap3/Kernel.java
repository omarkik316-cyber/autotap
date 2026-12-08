package com.autotap3;

import android.content.Context;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * لمسات على مستوى شاشة اللمس نفسها (/dev/input) بدون تسجيل:
 * أندرويد يشوفها جاية من جهاز اللمس الحقيقي، مثل إصبعك.
 * كل لمسة برقم إصبع جديد، عشان ما تتعارض مع لمسة قبلها ظلت معلقة.
 */
final class Kernel {

    private static final int EV_SYN = 0, EV_KEY = 1, EV_ABS = 3;
    private static final int SYN_REPORT = 0, SYN_MT_REPORT = 2;
    private static final int BTN_TOUCH = 0x14a, BTN_TOOL_FINGER = 0x145;
    private static final int ABS_MT_TOUCH_MAJOR = 0x30, ABS_MT_POSITION_X = 0x35, ABS_MT_POSITION_Y = 0x36;
    private static final int ABS_MT_TRACKING_ID = 0x39, ABS_MT_PRESSURE = 0x3a;

    static final class Dev {
        String path;
        int maxX, maxY, maxPressure;
        boolean typeB, pressure, major, btnTouch, btnFinger;
        int size;
    }

    private static volatile Dev cached;
    private static int nextId = (int) (System.currentTimeMillis() % 20000) + 3000;

    private Kernel() {
    }

    private static int max(String block, String code) {
        Matcher m = Pattern.compile(code + "\\s*:[^\\n]*?max\\s+(\\d+)").matcher(block);
        return m.find() ? Integer.parseInt(m.group(1)) : -1;
    }

    /** يقرأ مواصفات شاشة اللمس من مخرجات getevent -lp. */
    static Dev parse(String getevent) {
        String[] blocks = getevent.split("(?=add device)");
        for (String b : blocks) {
            if (!b.contains("ABS_MT_POSITION_X")) continue;
            int i = b.indexOf("/dev/input/");
            if (i < 0) continue;
            int e = i;
            while (e < b.length() && !Character.isWhitespace(b.charAt(e))) e++;
            Dev d = new Dev();
            d.path = b.substring(i, e);
            d.maxX = max(b, "ABS_MT_POSITION_X");
            d.maxY = max(b, "ABS_MT_POSITION_Y");
            if (d.maxX <= 0 || d.maxY <= 0) continue;
            d.typeB = b.contains("ABS_MT_TRACKING_ID") || b.contains("ABS_MT_SLOT");
            d.maxPressure = max(b, "ABS_MT_PRESSURE");
            d.pressure = d.maxPressure > 0;
            d.major = b.contains("ABS_MT_TOUCH_MAJOR");
            d.btnTouch = b.contains("BTN_TOUCH");
            d.btnFinger = b.contains("BTN_TOOL_FINGER");
            d.size = Build.SUPPORTED_64_BIT_ABIS.length > 0 ? 24 : 16;
            return d;
        }
        return null;
    }

    static Dev dev() {
        Dev d = cached;
        if (d == null) {
            d = parse(Root.run("getevent -lp 2>/dev/null", 15000));
            cached = d;
        }
        return d;
    }

    private static void put(ByteBuffer bb, int size, int type, int code, int value) {
        for (int k = 0; k < size - 8; k++) bb.put((byte) 0);
        bb.putShort((short) type);
        bb.putShort((short) code);
        bb.putInt(value);
    }

    /** أحداث نزول الإصبع ورفعه عند الإحداثيات الخام {down, up}. */
    static byte[][] build(Dev d, int rx, int ry, int id) {
        ByteBuffer down = ByteBuffer.allocate(d.size * 10).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer up = ByteBuffer.allocate(d.size * 6).order(ByteOrder.LITTLE_ENDIAN);
        if (d.typeB) {
            put(down, d.size, EV_ABS, ABS_MT_TRACKING_ID, id);
            put(down, d.size, EV_ABS, ABS_MT_POSITION_X, rx);
            put(down, d.size, EV_ABS, ABS_MT_POSITION_Y, ry);
            if (d.major) put(down, d.size, EV_ABS, ABS_MT_TOUCH_MAJOR, 6);
            if (d.pressure) put(down, d.size, EV_ABS, ABS_MT_PRESSURE, Math.max(1, Math.min(60, d.maxPressure / 2)));
            if (d.btnTouch) put(down, d.size, EV_KEY, BTN_TOUCH, 1);
            if (d.btnFinger) put(down, d.size, EV_KEY, BTN_TOOL_FINGER, 1);
            put(down, d.size, EV_SYN, SYN_REPORT, 0);

            put(up, d.size, EV_ABS, ABS_MT_TRACKING_ID, -1);
            if (d.btnTouch) put(up, d.size, EV_KEY, BTN_TOUCH, 0);
            if (d.btnFinger) put(up, d.size, EV_KEY, BTN_TOOL_FINGER, 0);
            put(up, d.size, EV_SYN, SYN_REPORT, 0);
        } else {
            put(down, d.size, EV_ABS, ABS_MT_POSITION_X, rx);
            put(down, d.size, EV_ABS, ABS_MT_POSITION_Y, ry);
            if (d.major) put(down, d.size, EV_ABS, ABS_MT_TOUCH_MAJOR, 6);
            put(down, d.size, EV_SYN, SYN_MT_REPORT, 0);
            if (d.btnTouch) put(down, d.size, EV_KEY, BTN_TOUCH, 1);
            put(down, d.size, EV_SYN, SYN_REPORT, 0);

            put(up, d.size, EV_SYN, SYN_MT_REPORT, 0);
            if (d.btnTouch) put(up, d.size, EV_KEY, BTN_TOUCH, 0);
            put(up, d.size, EV_SYN, SYN_REPORT, 0);
        }
        byte[] a = new byte[down.position()], b = new byte[up.position()];
        System.arraycopy(down.array(), 0, a, 0, a.length);
        System.arraycopy(up.array(), 0, b, 0, b.length);
        return new byte[][]{a, b};
    }

    @SuppressWarnings("deprecation")
    static int[] screen(Context ctx) {
        DisplayMetrics m = new DisplayMetrics();
        ((WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(m);
        return new int[]{m.widthPixels, m.heightPixels};
    }

    private static synchronized int newId() {
        nextId = nextId >= 60000 ? 3000 : nextId + 1;
        return nextId;
    }

    /** لمسة عند (x,y) بإحداثيات الشاشة. يرجع true إذا انكتبت. */
    static boolean tap(Context ctx, int x, int y, int holdMs) {
        Dev d = dev();
        if (d == null) return false;
        int[] s = screen(ctx);
        int rx = (int) Math.max(0, Math.min(d.maxX, (long) x * (d.maxX + 1) / Math.max(1, s[0])));
        int ry = (int) Math.max(0, Math.min(d.maxY, (long) y * (d.maxY + 1) / Math.max(1, s[1])));
        byte[][] ev = build(d, rx, ry, newId());
        try {
            File down = new File(ctx.getFilesDir(), "k_down.bin"), up = new File(ctx.getFilesDir(), "k_up.bin");
            try (FileOutputStream o = new FileOutputStream(down)) {
                o.write(ev[0]);
            }
            try (FileOutputStream o = new FileOutputStream(up)) {
                o.write(ev[1]);
            }
            String out = Root.run("cat '" + down.getAbsolutePath() + "' > " + d.path + " && echo D_OK\n"
                    + "sleep " + String.format(Locale.US, "%.3f", Math.max(20, holdMs) / 1000.0) + "\n"
                    + "cat '" + up.getAbsolutePath() + "' > " + d.path + " && echo U_OK", 10000);
            return out.contains("D_OK") && out.contains("U_OK");
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * لمسة الإكمال: لمسة حقيقية سريعة على شريط الحالة فوق (ما ينضغط فيه شي).
     * تقفل أي ضغطة ظلت معلقة على الزر، مثل لما تلمس الشاشة بيدك.
     */
    static boolean neutralTouch(Context ctx) {
        int[] s = screen(ctx);
        int sb = 0;
        int id = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
        if (id > 0) sb = ctx.getResources().getDimensionPixelSize(id);
        int y = Math.max(3, sb > 0 ? sb / 3 : 8);
        return tap(ctx, Math.max(3, s[0] * 3 / 100), y, 40);
    }
}
