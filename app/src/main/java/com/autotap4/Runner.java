package com.autotap4;

import java.util.Collections;
import java.util.List;

/**
 * خطوات التشغيل: ينتظر التطبيق، يلقى الزر، يضغطه، ويتأكد من رسالة النجاح.
 * ما فيه شي خاص بأندرويد هنا عشان نقدر نختبره.
 */
final class Runner {

    /** اللي يحتاجه التشغيل من الشاشة. التنفيذ الحقيقي في TapService. */
    interface Ui {
        boolean appShown(String pkg);

        String foreground();

        /** كل العناصر الظاهرة في التطبيق اللي نصها يطابق text، من فوق لتحت. */
        List<Btn> find(String pkg, String text);

        /** هل النص ظاهر في التطبيق، أو طلع تنبيه (Toast) فيه بعد الوقت since. */
        boolean hasText(String pkg, String text, long since);

        List<String> texts(String pkg);

        /** لمسة إصبع عند النقطة (مثل برامج الضغط). */
        boolean tap(int x, int y, int ms);

        /** أمر الضغط المباشر على العنصر (ACTION_CLICK). */
        boolean click(Btn b);

        void mark(int x, int y, String label);

        void log(String s);

        long now();

        void sleep(long ms);

        /** يفتح التطبيق مرة ثانية إذا ما ظهر. */
        void launchAgain();
    }

    static final class Btn {
        final int x, y;
        final boolean enabled;
        final Object ref;

        Btn(int x, int y, boolean enabled, Object ref) {
            this.x = x;
            this.y = y;
            this.enabled = enabled;
            this.ref = ref;
        }
    }

    static final class Config {
        String pkg = "";
        String button = "";
        String success = "";
        int which;          // 0: لازم زر واحد بهذا النص
        int[] point;        // مكان حددته أنت، أو null
        int waitApp = 60;   // ثواني انتظار التطبيق والزر
        int waitSuccess = 20;
        int retryGap = 6;
        int tries = 3;
        int preTapDelay = 1;
        boolean checkOnly;
    }

    enum Result { CONFIRMED, TAPPED_NO_CHECK, NOT_CONFIRMED, NOT_FOUND, FOUND_ONLY, ALREADY_DONE }

    private Runner() {
    }

    static Btn pick(List<Btn> all, int which) {
        if (which > 0) return all.size() >= which ? all.get(which - 1) : null;
        return all.size() == 1 ? all.get(0) : null;
    }

    private static boolean near(Btn a, Btn b) {
        return Math.abs(a.x - b.x) <= 8 && Math.abs(a.y - b.y) <= 8;
    }

    private static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) {
            if (sb.length() > 600) break;
            sb.append(" [").append(s).append(']');
        }
        return sb.length() == 0 ? " (ولا نص)" : sb.toString();
    }

    static Result run(Ui ui, Config c) {
        boolean byText = !Norm.norm(c.button).isEmpty();
        boolean hasSuccess = !Norm.norm(c.success).isEmpty();
        long end = ui.now() + c.waitApp * 1000L;

        // ١) ينتظر التطبيق يظهر، وإذا ما ظهر يحاول يفتحه مرة ثانية
        int seen = 0, relaunched = 0;
        long nextRelaunch = ui.now() + 8000;
        while (true) {
            if (ui.appShown(c.pkg)) {
                if (++seen >= 2) break;
            } else {
                seen = 0;
                if (ui.now() >= nextRelaunch && relaunched < 3) {
                    relaunched++;
                    ui.log("التطبيق ما ظهر، أفتحه مرة ثانية (" + relaunched + ")");
                    ui.launchAgain();
                    nextRelaunch = ui.now() + 8000;
                }
            }
            if (ui.now() >= end) {
                ui.log("التطبيق ما ظهر خلال " + c.waitApp + " ثانية. الظاهر: " + ui.foreground());
                return Result.NOT_FOUND;
            }
            ui.sleep(500);
        }

        // ٢) ينتظر الزر يظهر ويكون جاهز وثابت
        Btn b = null;
        if (byText) {
            Btn prev = null;
            boolean saidBusy = false, saidMany = false;
            while (true) {
                List<Btn> all = ui.find(c.pkg, c.button);
                Btn cur = pick(all, c.which);
                if (cur != null && cur.enabled) {
                    if (prev != null && near(prev, cur)) {
                        b = cur;
                        break;
                    }
                    prev = cur;
                } else {
                    prev = null;
                    if (cur != null && !saidBusy) {
                        ui.log("الزر ظاهر بس معطّل، أنتظره يتفعّل");
                        saidBusy = true;
                    }
                    if (cur == null && all.size() > 1 && !saidMany) {
                        ui.log("فيه " + all.size() + " عناصر بنفس النص، حدد رقم الزر أو مكانه");
                        saidMany = true;
                    }
                }
                if (ui.now() >= end) {
                    if (cur != null) {
                        ui.log("الزر ظل معطّل، بضغطه على أي حال");
                        b = cur;
                        break;
                    }
                    ui.log("ما لقيت زر مكتوب عليه «" + c.button + "». النصوص الظاهرة:" + join(ui.texts(c.pkg)));
                    return Result.NOT_FOUND;
                }
                ui.sleep(500);
            }
        }

        int x = c.point != null ? c.point[0] : b.x;
        int y = c.point != null ? c.point[1] : b.y;

        if (hasSuccess && ui.hasText(c.pkg, c.success, ui.now())) {
            ui.log("رسالة النجاح ظاهرة من قبل الضغط، فما ضغطت");
            return Result.ALREADY_DONE;
        }
        if (c.checkOnly) {
            ui.mark(x, y, "هنا ✓");
            ui.log("بضغط عند " + x + "," + y + (c.point != null ? " (المكان اللي حددته)" : ""));
            return Result.FOUND_ONLY;
        }

        int delay = c.preTapDelay + (byText ? 0 : 2);
        if (delay > 0) {
            ui.sleep(delay * 1000L);
            if (byText) {
                Btn nb = pick(ui.find(c.pkg, c.button), c.which);
                if (nb != null) {
                    b = nb;
                    if (c.point == null) {
                        x = nb.x;
                        y = nb.y;
                    }
                }
            }
        }

        int tries = Math.max(1, c.tries);
        for (int attempt = 1; attempt <= tries; attempt++) {
            long t0 = ui.now();
            String how;
            boolean ok;
            if (attempt % 3 == 2 && b != null && c.point == null) {
                ok = ui.click(b);
                how = "أمر الضغط المباشر";
                if (!ok) {
                    ok = ui.tap(x, y, 100);
                    how = "لمسة (الأمر المباشر ما انقبل)";
                }
            } else {
                int ms = attempt % 3 == 0 ? 160 : 90;
                ok = ui.tap(x, y, ms);
                how = "لمسة " + ms + " ملي ثانية";
            }
            ui.mark(x, y, String.valueOf(attempt));
            ui.log("ضغطة " + attempt + " عند " + x + "," + y + ": " + how + (ok ? "" : " (النظام ما قبلها)"));

            if (!hasSuccess) {
                ui.sleep(1500);
                ui.log("ما حددت رسالة نجاح، فما أقدر أتأكد");
                return Result.TAPPED_NO_CHECK;
            }

            boolean last = attempt >= tries;
            long gapEnd = t0 + Math.max(2, c.retryGap) * 1000L;
            long stop = t0 + Math.max(3, c.waitSuccess) * 1000L;
            boolean retry = false, saidBusy = false;
            while (ui.now() < stop) {
                ui.sleep(500);
                if (ui.hasText(c.pkg, c.success, t0)) {
                    ui.log("ظهرت رسالة النجاح");
                    return Result.CONFIRMED;
                }
                if (last) continue;
                if (byText) {
                    Btn nb = pick(ui.find(c.pkg, c.button), c.which);
                    if (nb == null) continue; // الزر اختفى، ننتظر رسالة النجاح
                    if (!nb.enabled) {
                        if (!saidBusy) {
                            ui.log("الزر صار معطّل بعد الضغط: التطبيق استلم الضغطة، أنتظر رده");
                            saidBusy = true;
                        }
                        gapEnd = ui.now() + Math.max(2, c.retryGap) * 1000L;
                        continue;
                    }
                    b = nb;
                    if (c.point == null) {
                        x = nb.x;
                        y = nb.y;
                    }
                }
                if (ui.now() >= gapEnd) {
                    retry = true;
                    break;
                }
            }
            if (!retry) break;
            ui.log("ما ظهرت رسالة النجاح، أعيد الضغط بطريقة ثانية");
        }
        ui.log("النصوص الظاهرة الحين:" + join(ui.texts(c.pkg)));
        return Result.NOT_CONFIRMED;
    }

    static List<Btn> none() {
        return Collections.emptyList();
    }
}
