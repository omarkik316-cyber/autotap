package com.autotap4;

import android.content.Context;
import android.content.Intent;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.os.Process;
import android.os.UserHandle;
import android.os.UserManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** قائمة التطبيقات وتشغيلها، بما فيها تطبيقات ملف العمل. */
final class Apps {

    static final class App {
        String label, pkg;
        long user; // الرقم التسلسلي للملف (أساسي أو عمل)
        boolean work;
    }

    private Apps() {
    }

    static List<App> list(Context ctx) {
        LauncherApps la = (LauncherApps) ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE);
        UserManager um = (UserManager) ctx.getSystemService(Context.USER_SERVICE);
        UserHandle me = Process.myUserHandle();
        List<App> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (UserHandle u : la.getProfiles()) {
            for (LauncherActivityInfo info : la.getActivityList(null, u)) {
                String pkg = info.getComponentName().getPackageName();
                long serial = um.getSerialNumberForUser(u);
                if (pkg.equals(ctx.getPackageName()) || !seen.add(pkg + "@" + serial)) continue;
                App a = new App();
                a.pkg = pkg;
                a.user = serial;
                a.work = !u.equals(me);
                a.label = info.getLabel() + (a.work ? " 💼 (العمل)" : "");
                out.add(a);
            }
        }
        Collections.sort(out, (a, b) -> a.label.compareToIgnoreCase(b.label));
        return out;
    }

    static UserHandle user(Context ctx, long serial) {
        UserManager um = (UserManager) ctx.getSystemService(Context.USER_SERVICE);
        UserHandle u = serial < 0 ? null : um.getUserForSerialNumber(serial);
        return u != null ? u : Process.myUserHandle();
    }

    /** يفتح التطبيق (من ملفه الصحيح). يرجع false إذا ما لقاه. */
    static boolean launch(Context ctx, String pkg, long serial) {
        try {
            LauncherApps la = (LauncherApps) ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE);
            UserHandle u = user(ctx, serial);
            List<LauncherActivityInfo> l = la.getActivityList(pkg, u);
            if (!l.isEmpty()) {
                la.startMainActivity(l.get(0).getComponentName(), u, null, null);
                return true;
            }
        } catch (Exception e) {
            Prefs.log(ctx, "ما قدرت أفتح التطبيق من ملفه: " + e.getMessage());
        }
        Intent li = ctx.getPackageManager().getLaunchIntentForPackage(pkg);
        if (li == null) return false;
        li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        ctx.startActivity(li);
        return true;
    }

    /** رقم المستخدم للأوامر بالروت (0 للأساسي، 10 أو غيره للعمل). */
    static int userId(Context ctx, long serial) {
        return user(ctx, serial).hashCode();
    }
}
