package com.autotap4;

import android.content.Context;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.List;

/**
 * التشغيل عبر إضافة LSPosed: كل شي يصير من داخل التطبيق المستهدف نفسه.
 * إذا كانت خدمة إمكانية الوصول شغالة (base مو null) نستخدمها للقراءة ونرجع لها لو الإضافة ما قدرت،
 * وإذا ما كانت موجودة (مثل ملف العمل في Shelter) تشتغل الإضافة لحالها.
 */
final class LspUi implements Runner.Ui {

    private final Context ctx;
    private final Runner.Ui base;
    private final Runnable relaunch;
    private final String pkg, text;
    private final long user;
    private final int which;
    private boolean warned;

    LspUi(Context ctx, Runner.Ui base, Runnable relaunch, String pkg, long user, String text, int which) {
        this.ctx = ctx.getApplicationContext();
        this.base = base;
        this.relaunch = relaunch;
        this.pkg = pkg;
        this.user = user;
        this.text = text;
        this.which = which;
    }

    private boolean fellBack(String what) {
        if (!warned) {
            log("الإضافة ما قدرت (" + what + "): " + Lsp.lastError
                    + (base != null ? " — أكمل بإمكانية الوصول" : ""));
            warned = true;
        }
        return base != null;
    }

    // ---------------------------------------------------------------- القراءة

    @Override
    public boolean appShown(String p) {
        if (base != null) return base.appShown(p);
        Boolean r = Lsp.shown(ctx, pkg, user);
        return r != null && r;
    }

    @Override
    public String foreground() {
        if (base != null) return base.foreground();
        return Lsp.lastError.isEmpty() ? "ما وصلني رد من الإضافة" : Lsp.lastError;
    }

    @Override
    public List<Runner.Btn> find(String p, String t) {
        if (base != null) return base.find(p, t);
        return Lsp.find(ctx, pkg, user, t);
    }

    @Override
    public boolean hasText(String p, String t, long since) {
        if (base != null) return base.hasText(p, t, since);
        Boolean r = Lsp.has(ctx, pkg, user, t, since);
        return r != null && r;
    }

    @Override
    public List<String> texts(String p) {
        if (base != null) return base.texts(p);
        List<String> l = Lsp.texts(ctx, pkg, user);
        return l == null ? new ArrayList<>() : l;
    }

    // ---------------------------------------------------------------- الضغط

    @Override
    public boolean tap(int x, int y, int ms) {
        String r = Lsp.tap(ctx, pkg, user, x, y, ms);
        if (r != null) {
            log("عبر الإضافة: " + r);
            return true;
        }
        return fellBack("لمسة") && base.tap(x, y, ms);
    }

    @Override
    public boolean click(Runner.Btn b) {
        // الأفضل: يلقى الزر بنصه من داخل التطبيق، بدون إحداثيات
        String r = Norm.norm(text).isEmpty() ? null : Lsp.clickText(ctx, pkg, user, text, which);
        if (r == null && b != null) r = Lsp.clickAt(ctx, pkg, user, b.x, b.y);
        if (r != null) {
            log("عبر الإضافة: " + r);
            return true;
        }
        return fellBack("أمر الضغط") && base.click(b);
    }

    // ---------------------------------------------------------------- الباقي

    @Override
    public void mark(int x, int y, String label) {
        if (base != null) base.mark(x, y, label);
        else Marks.mark(ctx, x, y, label);
    }

    @Override
    public void log(String s) {
        if (base != null) base.log(s);
        else Prefs.log(ctx, s);
    }

    @Override
    public long now() {
        return base != null ? base.now() : SystemClock.elapsedRealtime();
    }

    @Override
    public void sleep(long ms) {
        if (base != null) {
            base.sleep(ms);
            return;
        }
        SystemClock.sleep(ms);
        if (RunService.cancelled) throw new RunService.Cancelled();
    }

    @Override
    public void launchAgain() {
        if (base != null) base.launchAgain();
        else if (relaunch != null) relaunch.run();
    }
}
