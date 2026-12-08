package com.autotap3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** منطق البحث عن الزر والضغط والتأكد، بدون أي شيء خاص بأندرويد عشان يسهل اختباره. */
final class Engine {

    interface Device {
        String dumpUi();

        /** attempt: رقم المحاولة، عشان كل محاولة تجرب طريقة ضغط مختلفة. */
        void tap(int x, int y, int attempt);

        /** يرسم علامة على الشاشة عند النقطة. */
        void mark(int x, int y, String label, long showMs);

        /** لمسة تنبيه على مكان فاضي، عشان التطبيق يستقبل اللمس قبل الضغطة الحقيقية. */
        void prime(int x, int y);

        /** يشيل كل العلامات (قبل أي ضغطة عشان ما تغطي على الزر). */
        void clearMarks();

        void log(String s);

        long now();

        void sleep(long ms);
    }

    enum Result {
        CONFIRMED, GONE_UNCONFIRMED, NOT_CONFIRMED, TAPPED_NO_CHECK, BUTTON_NOT_FOUND, FOUND_ONLY,
        SUCCESS_ALREADY_VISIBLE
    }

    static final class Config {
        String pkg = "";
        String button = "";
        String success = "";
        int which;          // 0 = لازم يكون فيه زر واحد بس بهذا الاسم
        int[] region;       // l,t,r,b أو null
        int tries = 3;
        int waitButton = 60;
        int waitSuccess = 30;
        int retryGap = 6;   // كم ثانية ينتظر قبل ما يعيد الضغط إذا الزر ما زال موجود
        int[] point;        // x,y حددها المستخدم بنفسه، أو null
        int pointDelay = 3; // انتظار بعد ظهور التطبيق قبل الضغط على النقطة (إذا ما فيه نص زر)
        int preTapDelay = 1; // انتظار بعد ما يجهز الزر وقبل أول ضغطة
        boolean primeTap = true; // لمسة تنبيه على مكان فاضي قبل الضغطة
        boolean checkOnly;
    }

    static final class Target {
        final UiTree.N node;
        final int x, y;
        final boolean ready;

        Target(UiTree.N node, int x, int y, boolean ready) {
            this.node = node;
            this.x = x;
            this.y = y;
            this.ready = ready;
        }
    }

    static final class Found {
        final UiTree tree;
        final List<Target> all;
        final Target target;

        Found(UiTree tree, List<Target> all, Target target) {
            this.tree = tree;
            this.all = all;
            this.target = target;
        }
    }

    private Engine() {
    }

    // ---------------------------------------------------------------- البحث

    /** كل العناصر اللي نصها يطابق نص الزر، مرتبة من فوق لتحت. */
    static List<Target> candidates(UiTree tree, Config c, boolean useRegion) {
        List<UiTree.N> matches = new ArrayList<>();
        String want = UiTree.norm(c.button);
        if (want.length() == 0) return new ArrayList<>();
        for (UiTree.N n : tree.nodes) {
            if (!c.pkg.equals(n.pkg) || !n.hasBounds()) continue;
            if (want.equals(UiTree.norm(n.text)) || want.equals(UiTree.norm(n.desc))) matches.add(n);
        }
        List<Target> out = new ArrayList<>();
        for (UiTree.N n : matches) {
            boolean nested = false;
            for (UiTree.N p = n.parent; p != null; p = p.parent) {
                if (matches.contains(p)) {
                    nested = true;
                    break;
                }
            }
            if (nested) continue;

            // أقرب عنصر قابل للضغط (الزر نفسه غالباً أبو النص)
            UiTree.N click = null;
            boolean ready = true;
            for (UiTree.N p = n; p != null; p = p.parent) {
                if (!p.enabled) ready = false;
                if (p.clickable) {
                    click = p;
                    break;
                }
            }
            if (click == null) ready = n.enabled;

            int l = n.l, t = n.t, r = n.r, b = n.b;
            if (click != null && click.hasBounds()) {
                int il = Math.max(l, click.l), it = Math.max(t, click.t);
                int ir = Math.min(r, click.r), ib = Math.min(b, click.b);
                if (ir > il && ib > it) {
                    l = il;
                    t = it;
                    r = ir;
                    b = ib;
                }
            }
            int x = (l + r) / 2, y = (t + b) / 2;
            if (useRegion && c.region != null) {
                int[] g = c.region;
                if (x < g[0] || y < g[1] || x > g[2] || y > g[3]) continue;
            }
            out.add(new Target(n, x, y, ready));
        }
        Collections.sort(out, (a, z) -> a.y != z.y ? a.y - z.y : a.x - z.x);
        return out;
    }

    static Target pick(List<Target> all, int which) {
        if (which > 0) return all.size() >= which ? all.get(which - 1) : null;
        return all.size() == 1 ? all.get(0) : null;
    }

    static Set<String> labels(UiTree tree, String pkg) {
        Set<String> out = new LinkedHashSet<>();
        for (UiTree.N n : tree.nodes) {
            if (!pkg.equals(n.pkg)) continue;
            String a = UiTree.clean(n.text), b = UiTree.clean(n.desc);
            if (a.length() > 0) out.add(a);
            if (b.length() > 0) out.add(b);
        }
        return out;
    }

    static boolean shows(UiTree tree, Config c) {
        String want = UiTree.norm(c.success);
        if (want.length() == 0) return false;
        for (String s : labels(tree, c.pkg)) if (UiTree.norm(s).contains(want)) return true;
        return false;
    }

    static String describe(UiTree tree, String pkg) {
        if (tree == null || !tree.ok) return "ما قدرت أقرأ الشاشة (ممكن فيها حركة مستمرة أو فيديو)";
        if (!tree.hasPkg(pkg)) {
            String fg = tree.firstPkg();
            if (fg.contains("systemui")) return "الظاهر شاشة القفل أو لوحة الإشعارات، التطبيق مو ظاهر. إذا جوالك عليه رمز قفل لازم يكون مفتوح";
            return "التطبيق مو ظاهر على الشاشة، الظاهر: " + fg;
        }
        StringBuilder sb = new StringBuilder();
        for (String s : labels(tree, pkg)) {
            if (sb.length() > 700) break;
            sb.append(" [").append(s).append(']');
        }
        return sb.length() == 0 ? "الشاشة ما فيها أي نص مقروء (ممكن الزر صورة)" : "النصوص الظاهرة:" + sb;
    }

    /** مكان فاضي داخل التطبيق ما عليه أي شي ينضغط، للمسة التنبيه. null إذا ما فيه. */
    static int[] blankPoint(UiTree tree, String pkg) {
        int l = Integer.MAX_VALUE, t = Integer.MAX_VALUE, r = 0, b = 0;
        for (UiTree.N n : tree.nodes) {
            if (!pkg.equals(n.pkg) || !n.hasBounds()) continue;
            l = Math.min(l, n.l);
            t = Math.min(t, n.t);
            r = Math.max(r, n.r);
            b = Math.max(b, n.b);
        }
        if (r <= l || b <= t) return null;
        double[] fy = {0.5, 0.45, 0.55, 0.4, 0.6, 0.35, 0.65, 0.3, 0.7, 0.25, 0.75, 0.8};
        double[] fx = {0.5, 0.15, 0.85};
        for (double yy : fy) {
            for (double xx : fx) {
                int x = l + (int) ((r - l) * xx), y = t + (int) ((b - t) * yy);
                boolean bad = false;
                for (UiTree.N n : tree.nodes) {
                    if (!n.hasBounds() || x < n.l || x >= n.r || y < n.t || y >= n.b) continue;
                    if (n.clickable || n.longClickable || n.checkable
                            || n.cls.contains("EditText") || n.cls.contains("WebView")) {
                        bad = true;
                        break;
                    }
                }
                if (!bad) return new int[]{x, y};
            }
        }
        return null;
    }

    /** يسوي لمسة التنبيه إذا لقى مكان فاضي. يرجع true إذا سواها. */
    private static boolean primeTouch(Device d, Config c, UiTree tree) {
        if (!c.primeTap || tree == null || !tree.ok) return false;
        int[] bp = blankPoint(tree, c.pkg);
        if (bp == null) {
            d.log("ما لقيت مكان فاضي آمن للمسة التنبيه، كملت بدونها");
            return false;
        }
        d.log("لمسة تنبيه على مكان فاضي في التطبيق عند " + bp[0] + "," + bp[1]);
        d.prime(bp[0], bp[1]);
        d.sleep(1000);
        return true;
    }

    private static boolean near(Target a, Target b) {
        return Math.abs(a.x - b.x) <= 8 && Math.abs(a.y - b.y) <= 8;
    }

    // ---------------------------------------------------------------- الانتظار

    /** ينتظر لين يظهر الزر ويكون جاهز وثابت في قراءتين ورا بعض. */
    static Found waitForButton(Device d, Config c) {
        long end = d.now() + c.waitButton * 1000L;
        Target prev = null;
        UiTree lastGood = null;
        List<Target> lastAll = new ArrayList<>();
        Target lastPick = null;
        boolean saidNotReady = false, saidAmbiguous = false;

        while (true) {
            UiTree tr = UiTree.parse(d.dumpUi());
            if (tr.ok) {
                lastGood = tr;
                List<Target> all = candidates(tr, c, true);
                Target t = pick(all, c.which);
                lastAll = all;
                lastPick = t;
                if (t != null && t.ready) {
                    if (prev != null && near(prev, t)) return new Found(tr, all, t);
                    prev = t;
                } else {
                    prev = null;
                    if (t != null && !saidNotReady) {
                        d.log("لقيت الزر بس لسه غير جاهز (معطّل)، أنتظره يتفعّل");
                        saidNotReady = true;
                    }
                    if (t == null && all.size() > 1 && !saidAmbiguous) {
                        d.log("لقيت " + all.size() + " عناصر بنفس النص وما حددت رقم الزر");
                        saidAmbiguous = true;
                    }
                }
            }
            if (d.now() >= end) break;
            d.sleep(prev != null ? 700 : 1500);
        }

        if (lastPick != null) {
            d.log("الزر ظل يبين غير جاهز طول " + c.waitButton + " ثانية، بضغطه على أي حال");
            return new Found(lastGood, lastAll, lastPick);
        }
        if (lastAll.size() > 1) {
            StringBuilder sb = new StringBuilder("لقيت " + lastAll.size() + " بنفس الاسم، حط رقم الزر المطلوب في الإعدادات:");
            for (int i = 0; i < lastAll.size(); i++) {
                sb.append("\n  ").append(i + 1).append(") عند ").append(lastAll.get(i).x).append(',').append(lastAll.get(i).y);
            }
            d.log(sb.toString());
        } else if (c.which > 0 && !lastAll.isEmpty()) {
            d.log("حددت الزر رقم " + c.which + " بس ما فيه إلا " + lastAll.size());
        } else {
            d.log("الزر ما ظهر خلال " + c.waitButton + " ثانية");
            if (c.region != null && lastGood != null && !candidates(lastGood, c, false).isEmpty()) {
                d.log("النص موجود بس برا المنطقة اللي حددتها، أعد تحديد المنطقة أو امسحها");
            }
            d.log(describe(lastGood, c.pkg));
        }
        return new Found(lastGood, lastAll, null);
    }

    // ---------------------------------------------------------------- التنفيذ

    static Result run(Device d, Config c) {
        if (c.point != null && UiTree.norm(c.button).isEmpty()) return runPoint(d, c);

        Found f = waitForButton(d, c);

        if (c.checkOnly) {
            if (c.point != null && f.target != null) {
                d.mark(c.point[0], c.point[1], "مكانك ✓", 10000);
                d.log("الزر ظهر، وبضغط على المكان اللي حددته " + c.point[0] + "," + c.point[1]);
                return Result.FOUND_ONLY;
            }
            for (int i = 0; i < f.all.size(); i++) {
                Target t = f.all.get(i);
                String tag = (i + 1) + (t == f.target ? " ✓" : "") + (t.ready ? "" : " معطّل");
                d.mark(t.x, t.y, tag, 10000);
            }
            if (f.target != null) {
                d.log("الزر اللي بضغطه عند " + f.target.x + "," + f.target.y + " (عليه علامة ✓)");
                return Result.FOUND_ONLY;
            }
            return Result.BUTTON_NOT_FOUND;
        }

        if (f.target == null) return Result.BUTTON_NOT_FOUND;

        if (shows(f.tree, c)) {
            d.log("رسالة النجاح ظاهرة قبل الضغط، فما ينفع أتأكد منها. ما ضغطت");
            return Result.SUCCESS_ALREADY_VISIBLE;
        }

        Set<String> before = labels(f.tree, c.pkg);
        Set<String> fresh = new LinkedHashSet<>();
        Target t = f.target;
        boolean gone = false;
        boolean saidBusy = false;
        int tries = Math.max(1, c.tries);
        boolean hasSuccess = UiTree.norm(c.success).length() > 0;

        if (c.preTapDelay > 0) {
            d.log("الزر جاهز، أنتظر " + c.preTapDelay + " ثانية لين تستقر الصفحة");
            d.sleep(c.preTapDelay * 1000L);
            UiTree tr = UiTree.parse(d.dumpUi());
            if (tr.ok) {
                if (shows(tr, c)) {
                    d.log("رسالة النجاح ظاهرة قبل الضغط، فما ينفع أتأكد منها. ما ضغطت");
                    return Result.SUCCESS_ALREADY_VISIBLE;
                }
                Target nt = pick(candidates(tr, c, true), c.which);
                if (nt != null) t = nt;
            }
        }

        if (primeTouch(d, c, f.tree)) {
            UiTree tr = UiTree.parse(d.dumpUi());
            if (tr.ok) {
                if (shows(tr, c)) {
                    d.log("رسالة النجاح ظاهرة بعد لمسة التنبيه، ما ضغطت");
                    return Result.SUCCESS_ALREADY_VISIBLE;
                }
                Target nt = pick(candidates(tr, c, true), c.which);
                if (nt != null) t = nt;
            }
        }

        for (int attempt = 1; attempt <= tries; attempt++) {
            int x = c.point != null ? c.point[0] : t.x;
            int y = c.point != null ? c.point[1] : t.y;
            d.clearMarks();
            d.tap(x, y, attempt);
            d.mark(x, y, String.valueOf(attempt), 5000);
            d.log("ضغطة رقم " + attempt + " عند " + x + "," + y + (c.point != null ? " (المكان اللي حددته)" : ""));
            if (!hasSuccess) {
                d.log("ما حددت رسالة نجاح، فما أقدر أتأكد");
                return Result.TAPPED_NO_CHECK;
            }

            long start = d.now();
            long end = start + c.waitSuccess * 1000L;
            long gapEnd = start + Math.max(2, c.retryGap) * 1000L;
            boolean last = attempt >= tries;
            boolean retry = false;
            int goneCount = 0;

            while (d.now() < end) {
                d.sleep(1000);
                UiTree tr = UiTree.parse(d.dumpUi());
                if (!tr.ok) continue;
                if (shows(tr, c)) {
                    d.log("ظهرت علامة النجاح");
                    return Result.CONFIRMED;
                }
                for (String s : labels(tr, c.pkg)) {
                    if (!before.contains(s) && fresh.size() < 15) fresh.add(s);
                }
                Target nt = pick(candidates(tr, c, true), c.which);
                if (nt == null) {
                    if (tr.hasPkg(c.pkg)) goneCount++;
                } else if (!nt.ready) {
                    // الزر صار رمادي ومعطّل: التطبيق استلم الضغطة ويشتغل عليها، ما نعيد الضغط عشان ما يتكرر
                    goneCount = 0;
                    if (!saidBusy) {
                        d.log("بعد الضغط صار الزر معطّل (رمادي): التطبيق استلم الضغطة، أنتظر رده");
                        saidBusy = true;
                    }
                    gapEnd = d.now() + Math.max(2, c.retryGap) * 1000L;
                } else {
                    goneCount = 0;
                    if (!last && d.now() >= gapEnd) {
                        d.log("الضغطة ما أثرت والزر لسه موجود، أعيد الضغط");
                        t = nt;
                        retry = true;
                        break;
                    }
                }
            }
            if (!retry) {
                gone = goneCount >= 2;
                break;
            }
        }

        if (fresh.isEmpty()) {
            d.log("ما ظهر أي نص جديد بعد الضغط");
        } else {
            StringBuilder sb = new StringBuilder("نصوص جديدة ظهرت بعد الضغط:");
            for (String s : fresh) sb.append(" [").append(s).append(']');
            d.log(sb.toString());
        }
        return gone ? Result.GONE_UNCONFIRMED : Result.NOT_CONFIRMED;
    }

    /** وضع النقطة: ما فيه نص زر، يضغط على المكان اللي حدده المستخدم بعد ما يظهر التطبيق. */
    static Result runPoint(Device d, Config c) {
        int x = c.point[0], y = c.point[1];
        long end = d.now() + c.waitButton * 1000L;
        UiTree last = null;
        int seen = 0;
        while (true) {
            UiTree tr = UiTree.parse(d.dumpUi());
            if (tr.ok) last = tr;
            if (tr.ok && tr.hasPkg(c.pkg)) {
                if (++seen >= 2) break;
            } else {
                seen = 0;
            }
            if (d.now() >= end) {
                d.log("التطبيق ما ظهر على الشاشة خلال " + c.waitButton + " ثانية");
                d.log(describe(last, c.pkg));
                return Result.BUTTON_NOT_FOUND;
            }
            d.sleep(1000);
        }
        if (c.pointDelay > 0) {
            d.log("التطبيق ظاهر، أنتظر " + c.pointDelay + " ثواني لين تكمل الصفحة");
            d.sleep(c.pointDelay * 1000L);
        }

        if (c.checkOnly) {
            d.mark(x, y, "مكانك ✓", 10000);
            d.log("بضغط هنا: " + x + "," + y);
            return Result.FOUND_ONLY;
        }

        UiTree now = UiTree.parse(d.dumpUi());
        if (now.ok && shows(now, c)) {
            d.log("رسالة النجاح ظاهرة قبل الضغط، فما ينفع أتأكد منها. ما ضغطت");
            return Result.SUCCESS_ALREADY_VISIBLE;
        }
        if (primeTouch(d, c, now)) {
            UiTree again = UiTree.parse(d.dumpUi());
            if (again.ok) now = again;
        }
        Set<String> before = now.ok ? labels(now, c.pkg) : new LinkedHashSet<String>();
        Set<String> fresh = new LinkedHashSet<>();
        boolean hasSuccess = UiTree.norm(c.success).length() > 0;
        int tries = Math.max(1, c.tries);

        for (int attempt = 1; attempt <= tries; attempt++) {
            d.clearMarks();
            d.tap(x, y, attempt);
            d.mark(x, y, String.valueOf(attempt), 5000);
            d.log("ضغطة رقم " + attempt + " عند " + x + "," + y + " (المكان اللي حددته)");
            if (!hasSuccess) {
                d.log("ما حددت رسالة نجاح، فما أقدر أتأكد");
                return Result.TAPPED_NO_CHECK;
            }
            long start = d.now();
            long stop = start + (attempt >= tries ? c.waitSuccess : Math.max(2, c.retryGap)) * 1000L;
            while (d.now() < stop) {
                d.sleep(1000);
                UiTree tr = UiTree.parse(d.dumpUi());
                if (!tr.ok) continue;
                if (shows(tr, c)) {
                    d.log("ظهرت علامة النجاح");
                    return Result.CONFIRMED;
                }
                for (String s : labels(tr, c.pkg)) {
                    if (!before.contains(s) && fresh.size() < 15) fresh.add(s);
                }
            }
            if (attempt < tries) d.log("ما ظهرت علامة النجاح، أعيد الضغط");
        }
        if (!fresh.isEmpty()) {
            StringBuilder sb = new StringBuilder("نصوص جديدة ظهرت بعد الضغط:");
            for (String s : fresh) sb.append(" [").append(s).append(']');
            d.log(sb.toString());
        }
        return Result.NOT_CONFIRMED;
    }
}
