package com.autotap4;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * نقطة دخول إضافة LSPosed. كل الشغل في HookCore عشان نقدر نختبره على المحاكي.
 * فعّل الإضافة في LSPosed وعلّم على التطبيق المستهدف بس.
 */
public class Hook implements IXposedHookLoadPackage {

    private static boolean hooked;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if ("com.autotap4".equals(lp.packageName)) return;
        if (lp.processName != null && !lp.processName.equals(lp.packageName)) return; // العملية الرئيسية بس
        synchronized (Hook.class) {
            if (hooked) return;
            hooked = true;
        }
        HookCore.setLogger(XposedBridge::log);
        XposedHelpers.findAndHookMethod(Activity.class, "onResume", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                HookCore.install((Activity) param.thisObject);
            }
        });
        // التنبيهات المؤقتة (Toast): كثير من التطبيقات تعرض رسالة النجاح فيها
        try {
            XposedHelpers.findAndHookMethod(Toast.class, "show", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    HookCore.onToast(toastText((Toast) param.thisObject));
                }
            });
        } catch (Throwable t) {
            XposedBridge.log("AutoTap: ما قدرت أتابع التنبيهات: " + t);
        }
        XposedBridge.log("AutoTap: انحملت في " + lp.packageName);
    }

    private static CharSequence toastText(Toast t) {
        try {
            Object v = XposedHelpers.getObjectField(t, "mText"); // أندرويد 11 وفوق
            if (v instanceof CharSequence) return (CharSequence) v;
        } catch (Throwable ignored) {
            // نجرب من العرض نفسه
        }
        try {
            return firstText(t.getView());
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static CharSequence firstText(View v) {
        if (v instanceof TextView) return ((TextView) v).getText();
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                CharSequence t = firstText(g.getChildAt(i));
                if (t != null && t.length() > 0) return t;
            }
        }
        return null;
    }
}
