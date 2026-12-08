package com.autotap3;

import android.Manifest;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.NotificationManager;
import android.app.TimePickerDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.text.InputType;
import android.util.DisplayMetrics;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public class MainActivity extends Activity {

    private static final int NUM = InputType.TYPE_CLASS_NUMBER;
    private static final int TXT = InputType.TYPE_CLASS_TEXT;

    private SharedPreferences p;
    private float dp;
    private final Handler h = new Handler(Looper.getMainLooper());

    private TextView status, logView;
    private Button appBtn, dateBtn;
    private CheckBox daily, outOn, restart, close, sleepAfter, lsposed, primeTap, resetTouch, completeTouch;
    private LinearLayout outBox, advBox;
    private EditText waitButton, waitSuccess, tries, retryGap, pressMs, pointDelay, preTapDelay;
    private final Button[] timeBtn = new Button[2];
    private final EditText[] button = new EditText[2];
    private final EditText[] success = new EditText[2];
    private final EditText[] which = new EditText[2];
    private final EditText[] second = new EditText[2];
    private final TextView[] regionText = new TextView[2];
    private final TextView[] pointText = new TextView[2];
    private final TextView[] recText = new TextView[2];
    private final TextView[] macroText = new TextView[2];

    private final Runnable refresher = new Runnable() {
        @Override
        public void run() {
            refresh();
            h.postDelayed(this, 2000);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        p = Store.prefs(this);
        dp = getResources().getDisplayMetrics().density;
        setTitle("ضغطة مجدولة 3.9");
        setContentView(buildUi());
        load();
        RunService.channels(this);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        h.post(refresher);
    }

    @Override
    protected void onPause() {
        super.onPause();
        h.removeCallbacks(refresher);
        save();
        if (p.getBoolean("armed", false)) Scheduler.schedule(this, true);
    }

    // ---------------------------------------------------------------- الواجهة

    private View buildUi() {
        ScrollView sv = new ScrollView(this);
        LinearLayout root = vbox();
        root.setPadding(px(14), px(10), px(14), px(40));
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sv.addView(root);

        status = text(root, "", 15, true);
        status.setPadding(px(12), px(10), px(12), px(10));
        GradientDrawable sbg = new GradientDrawable();
        sbg.setColor(0xFFE3F2FD);
        sbg.setCornerRadius(px(10));
        status.setBackground(sbg);

        LinearLayout s1 = section(root, "التطبيق والموعد");
        appBtn = button(s1, "اختر التطبيق", v -> pickApp());
        daily = check(s1, "كرر يومياً");
        dateBtn = button(s1, "التاريخ", v -> pickDate());
        daily.setOnCheckedChangeListener((v, on) -> dateBtn.setVisibility(on ? View.GONE : View.VISIBLE));

        for (int s = 0; s <= 1; s++) {
            final int slot = s;
            LinearLayout sec = section(root, Store.slotName(s));
            LinearLayout box = sec;
            if (s == 1) {
                outOn = check(sec, "فعّل الخروج");
                outBox = vbox();
                sec.addView(outBox);
                box = outBox;
                outOn.setOnCheckedChangeListener((v, on) -> outBox.setVisibility(on ? View.VISIBLE : View.GONE));
            }
            timeBtn[s] = button(box, "الوقت", v -> pickTime(slot));
            second[s] = field(box, "الثانية (0-59)", NUM);
            pointText[s] = text(box, "", 14, true);
            LinearLayout r0 = hbox(box);
            button(r0, "حدد مكان الضغطة بنفسك", v -> pickPoint(slot));
            button(r0, "امسح المكان", v -> {
                p.edit().remove("point" + Store.sfx(slot)).remove("rec" + Store.sfx(slot))
                        .remove("macro" + Store.sfx(slot)).apply();
                updatePointText(slot);
            });
            recText[s] = text(box, "", 14, true);
            LinearLayout rr = hbox(box);
            button(rr, "سجّل لمستك (محاكي لمس)", v -> pickRecord(slot));
            button(rr, "امسح التسجيل", v -> {
                p.edit().remove("rec" + Store.sfx(slot)).apply();
                updatePointText(slot);
            });
            macroText[s] = text(box, "", 14, true);
            LinearLayout rm = hbox(box);
            button(rm, "سجّل لمساتك " + MacroOverlay.SECONDS + " ثواني (ماكرو)", v -> pickMacro(slot));
            button(rm, "امسح الماكرو", v -> {
                p.edit().remove("macro" + Store.sfx(slot)).apply();
                updatePointText(slot);
            });
            button[s] = field(box, "نص الزر (اختياري إذا حددت مكان الضغطة)", TXT);
            success[s] = field(box, "رسالة تأكيد النجاح اللي تطلع بعد الضغط", TXT);
            which[s] = field(box, "رقم الزر إذا تكرر نفس النص في الشاشة (0 = بدون)", NUM);
            regionText[s] = text(box, "", 13, false);
            LinearLayout r1 = hbox(box);
            button(r1, "حدد منطقة الزر", v -> pickRegion(slot));
            button(r1, "امسح المنطقة", v -> {
                p.edit().remove("region" + Store.sfx(slot)).apply();
                updateRegionText(slot);
            });
            LinearLayout r2 = hbox(box);
            button(r2, "فحص (بدون ضغط)", v -> runNow(slot, true));
            button(r2, "تجربة (ضغط فعلي)", v -> confirmRun(slot));
        }

        button(root, "إعدادات متقدمة ▾", v ->
                advBox.setVisibility(advBox.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        advBox = section(root, "متقدم");
        advBox.setVisibility(View.GONE);
        waitButton = field(advBox, "انتظار ظهور الزر (ثواني)", NUM);
        waitSuccess = field(advBox, "انتظار علامة النجاح بعد آخر ضغطة (ثواني)", NUM);
        tries = field(advBox, "أقصى عدد ضغطات", NUM);
        retryGap = field(advBox, "يعيد الضغط بعد كم ثانية إذا ما أثرت الضغطة", NUM);
        preTapDelay = field(advBox, "بعد ما يجهز الزر: كم ثانية ينتظر قبل ما يضغط", NUM);
        resetTouch = check(advBox, "صفّر اللمس قبل فتح التطبيق (يطفي الشاشة ثانية ويشغلها، مثل إعادة التشغيل)");
        primeTap = check(advBox, "لمسة تنبيه على مكان فاضي في التطبيق قبل الضغط (عشان يدخل اللمس للتطبيق)");
        completeTouch = check(advBox, "لمسة إكمال على شريط الحالة بعد كل ضغطة (تقفل الضغطة لو علّقت، مثل لمستك بيدك)");
        pressMs = field(advBox, "مدة الضغطة بالملي ثانية (0 = لمسة خاطفة)", NUM);
        restart = check(advBox, "أعد فتح التطبيق من جديد قبل الضغط");
        close = check(advBox, "اطلع من التطبيق بعد الضغط");
        sleepAfter = check(advBox, "طفّ الشاشة بعد ما يخلص (إذا كانت مطفية قبل)");
        pointDelay = field(advBox, "إذا حددت مكان الضغطة بدون نص: كم ثانية ينتظر بعد ما يفتح التطبيق", NUM);
        text(advBox, "إضافة LSPosed", 15, true);
        lsposed = check(advBox, "اضغط من داخل التطبيق عبر LSPosed (بدل لمس الشاشة بالروت)");
        button(advBox, "افحص إضافة LSPosed", v -> checkLsposed());

        LinearLayout a1 = hbox(root);
        button(a1, "حفظ وجدولة", v -> saveAndSchedule());
        button(a1, "إيقاف", v -> stopAll());
        button(root, "جرّب الجدولة بعد دقيقة (بدون ضغط)", v -> testSchedule());
        LinearLayout a2 = hbox(root);
        button(a2, "طلب الصلاحيات بالروت", v -> grantPerms());
        button(a2, "جرّب شكل العلامة", v -> demoMark());
        LinearLayout a3 = hbox(root);
        button(a3, "نسخ تقرير التشخيص", v -> copyReport());
        button(a3, "مسح السجل", v -> {
            p.edit().remove("log").apply();
            refresh();
        });

        text(root, "السجل (الأحدث فوق)", 15, true);
        logView = text(root, "", 12, false);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextIsSelectable(true);
        return sv;
    }

    private int px(float v) {
        return (int) (v * dp + 0.5f);
    }

    private LinearLayout vbox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout hbox(LinearLayout parent) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        parent.addView(l, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        return l;
    }

    private TextView text(LinearLayout parent, String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, px(6), 0, px(2));
        parent.addView(t, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        return t;
    }

    private LinearLayout section(LinearLayout root, String title) {
        LinearLayout box = vbox();
        box.setPadding(px(12), px(8), px(12), px(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFF7F7F7);
        bg.setCornerRadius(px(10));
        bg.setStroke(px(1), 0xFFDDDDDD);
        box.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = px(12);
        root.addView(box, lp);
        TextView t = text(box, title, 17, true);
        t.setTextColor(0xFF1565C0);
        return box;
    }

    private EditText field(LinearLayout parent, String label, int type) {
        text(parent, label, 13, false);
        EditText e = new EditText(this);
        e.setInputType(type);
        e.setSingleLine(true);
        parent.addView(e, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        return e;
    }

    private Button button(LinearLayout parent, String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = parent.getOrientation() == LinearLayout.HORIZONTAL
                ? new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                : new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        parent.addView(b, lp);
        return b;
    }

    private CheckBox check(LinearLayout parent, String s) {
        CheckBox c = new CheckBox(this);
        c.setText(s);
        parent.addView(c);
        return c;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    // ---------------------------------------------------------------- القراءة والحفظ

    private void load() {
        String label = p.getString("label", "");
        appBtn.setText(label.isEmpty() ? "اختر التطبيق" : "التطبيق: " + label);
        daily.setChecked(p.getBoolean("daily", true));
        dateBtn.setVisibility(daily.isChecked() ? View.GONE : View.VISIBLE);
        updateDateText();
        for (int s = 0; s <= 1; s++) {
            String x = Store.sfx(s);
            button[s].setText(p.getString("button" + x, ""));
            success[s].setText(p.getString("success" + x, ""));
            which[s].setText(String.valueOf(p.getInt("which" + x, 0)));
            second[s].setText(String.valueOf(p.getInt("second" + x, 0)));
            updateTimeText(s);
            updateRegionText(s);
            updatePointText(s);
        }
        outOn.setChecked(p.getBoolean("outOn", false));
        outBox.setVisibility(outOn.isChecked() ? View.VISIBLE : View.GONE);
        waitButton.setText(String.valueOf(p.getInt("waitButton", 60)));
        waitSuccess.setText(String.valueOf(p.getInt("waitSuccess", 30)));
        tries.setText(String.valueOf(p.getInt("tries", 3)));
        retryGap.setText(String.valueOf(p.getInt("retryGap", 6)));
        pressMs.setText(String.valueOf(p.getInt("pressMs", 80)));
        restart.setChecked(p.getBoolean("restart", true));
        close.setChecked(p.getBoolean("close", true));
        sleepAfter.setChecked(p.getBoolean("sleepAfter", true));
        pointDelay.setText(String.valueOf(p.getInt("pointDelay", 3)));
        preTapDelay.setText(String.valueOf(p.getInt("preTapDelay", 1)));
        resetTouch.setChecked(p.getBoolean("resetTouch", true));
        primeTap.setChecked(p.getBoolean("primeTap", true));
        completeTouch.setChecked(p.getBoolean("completeTouch", true));
        lsposed.setChecked(p.getBoolean("lsposed", false));
    }

    private static int num(EditText t, int def, int min, int max) {
        try {
            int v = Integer.parseInt(t.getText().toString().trim());
            return Math.max(min, Math.min(max, v));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private void save() {
        SharedPreferences.Editor e = p.edit();
        e.putBoolean("daily", daily.isChecked()).putBoolean("outOn", outOn.isChecked());
        for (int s = 0; s <= 1; s++) {
            String x = Store.sfx(s);
            e.putString("button" + x, button[s].getText().toString().trim());
            e.putString("success" + x, success[s].getText().toString().trim());
            e.putInt("which" + x, num(which[s], 0, 0, 50));
            e.putInt("second" + x, num(second[s], 0, 0, 59));
        }
        e.putInt("waitButton", num(waitButton, 60, 5, 600));
        e.putInt("waitSuccess", num(waitSuccess, 30, 3, 300));
        e.putInt("tries", num(tries, 3, 1, 10));
        e.putInt("retryGap", num(retryGap, 6, 2, 120));
        e.putInt("pressMs", num(pressMs, 80, 0, 1000));
        e.putBoolean("restart", restart.isChecked()).putBoolean("close", close.isChecked())
                .putBoolean("sleepAfter", sleepAfter.isChecked())
                .putBoolean("lsposed", lsposed.isChecked())
                .putBoolean("resetTouch", resetTouch.isChecked())
                .putBoolean("primeTap", primeTap.isChecked())
                .putBoolean("completeTouch", completeTouch.isChecked());
        e.putInt("pointDelay", num(pointDelay, 3, 0, 120));
        e.putInt("preTapDelay", num(preTapDelay, 1, 0, 60));
        e.commit();
    }

    private String validate(int slot) {
        String name = Store.slotName(slot);
        if (p.getString("pkg", "").isEmpty()) return "اختر التطبيق أول";
        String b = p.getString("button" + Store.sfx(slot), "");
        String ok = p.getString("success" + Store.sfx(slot), "");
        boolean hasPoint = Store.point(p.getString("point" + Store.sfx(slot), "")) != null;
        if (b.isEmpty() && !hasPoint) return "اكتب نص زر " + name + " أو حدد مكان الضغطة بنفسك";
        if (ok.isEmpty() && !hasPoint) return "اكتب رسالة تأكيد النجاح لـ" + name + "، الضغط لحاله ما يكفي عشان أتأكد";
        if (!ok.isEmpty() && !b.isEmpty() && UiTree.norm(b).contains(UiTree.norm(ok))) {
            return "رسالة النجاح لـ" + name + " لازم تختلف عن نص الزر";
        }
        return null;
    }

    private void updateTimeText(int s) {
        String x = Store.sfx(s);
        int hh = p.getInt("hour" + x, s == 1 ? 16 : 8), mm = p.getInt("minute" + x, 0);
        int h12 = hh % 12 == 0 ? 12 : hh % 12;
        timeBtn[s].setText(String.format(Locale.US, "الوقت: %02d:%02d %s", h12, mm, hh < 12 ? "AM" : "PM"));
    }

    private void updateDateText() {
        Calendar c = Calendar.getInstance();
        int y = p.getInt("year", c.get(Calendar.YEAR));
        int m = p.getInt("month", c.get(Calendar.MONTH));
        int d = p.getInt("day", c.get(Calendar.DAY_OF_MONTH));
        dateBtn.setText(String.format(Locale.US, "التاريخ: %04d-%02d-%02d", y, m + 1, d));
    }

    private void updateRegionText(int s) {
        String r = p.getString("region" + Store.sfx(s), "");
        regionText[s].setText(r.isEmpty() ? "المنطقة: كل الشاشة" : "المنطقة: " + r);
    }

    private void updatePointText(int s) {
        String r = p.getString("point" + Store.sfx(s), "");
        pointText[s].setText(r.isEmpty() ? "مكان الضغطة: يدوّر على الزر بالنص" : "📍 مكان الضغطة: " + r + " (حددته بنفسك)");
        Touch.Rec rec = Touch.Rec.decode(p.getString("rec" + Store.sfx(s), ""));
        recText[s].setText(rec == null ? "محاكي اللمس: ما فيه لمسة مسجلة"
                : "🖐 لمستك المسجلة عند " + rec.x + "," + rec.y + " (" + rec.durMs + " ملي ثانية)، بيعيدها بالضبط");
        Macro m = Macro.decode(p.getString("macro" + Store.sfx(s), ""));
        macroText[s].setText(m == null ? "ماكرو اللمس: ما فيه ماكرو مسجل"
                : "🎬 ماكرو: " + m.taps.size() + " لمسات في " + m.totalMs + " ملي ثانية، بيعيدها كلها بنفس الترتيب (له الأولوية)");
    }

    private void refresh() {
        updatePointText(0);
        updatePointText(1);
        String st;
        long next = p.getLong("next", 0);
        if (RunService.isRunning()) {
            st = "⏳ فيه تنفيذ شغال الحين";
        } else if (p.getBoolean("armed", false) && next > 0) {
            st = "الموعد القادم (" + Store.slotName(p.getInt("nextSlot", 0)) + "):\n"
                    + Scheduler.fmt(next) + "\n" + Scheduler.until(next);
        } else {
            st = "ما فيه موعد مجدول";
        }
        status.setText(st);
        String[] lines = p.getString("log", "").split("\n");
        StringBuilder sb = new StringBuilder();
        for (int i = lines.length - 1; i >= 0; i--) {
            if (lines[i].length() > 0) sb.append(lines[i]).append('\n');
        }
        logView.setText(sb.toString());
    }

    // ---------------------------------------------------------------- الأزرار

    private void pickApp() {
        PackageManager pm = getPackageManager();
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> list = pm.queryIntentActivities(q, 0);
        final List<String[]> apps = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : list) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
            apps.add(new String[]{ri.loadLabel(pm).toString(), pkg});
        }
        Collections.sort(apps, (a, b) -> a[0].compareToIgnoreCase(b[0]));
        String[] names = new String[apps.size()];
        for (int i = 0; i < names.length; i++) names[i] = apps.get(i)[0];
        new AlertDialog.Builder(this)
                .setTitle("اختر التطبيق")
                .setItems(names, (d, i) -> {
                    p.edit().putString("pkg", apps.get(i)[1]).putString("label", apps.get(i)[0]).apply();
                    appBtn.setText("التطبيق: " + apps.get(i)[0]);
                })
                .show();
    }

    private void pickTime(int s) {
        String x = Store.sfx(s);
        new TimePickerDialog(this, (v, hh, mm) -> {
            p.edit().putInt("hour" + x, hh).putInt("minute" + x, mm).apply();
            updateTimeText(s);
        }, p.getInt("hour" + x, s == 1 ? 16 : 8), p.getInt("minute" + x, 0), false).show();
    }

    private void pickDate() {
        Calendar c = Calendar.getInstance();
        new DatePickerDialog(this, (v, y, m, d) -> {
            p.edit().putInt("year", y).putInt("month", m).putInt("day", d).apply();
            updateDateText();
        }, p.getInt("year", c.get(Calendar.YEAR)), p.getInt("month", c.get(Calendar.MONTH)),
                p.getInt("day", c.get(Calendar.DAY_OF_MONTH))).show();
    }

    private void pickRegion(int s) {
        save();
        String pkg = p.getString("pkg", "");
        if (pkg.isEmpty()) {
            toast("اختر التطبيق أول");
            return;
        }
        if (!Overlay.allowed(this)) {
            toast("لازم إذن الرسم فوق التطبيقات، اضغط «طلب الصلاحيات بالروت»");
            return;
        }
        Intent li = getPackageManager().getLaunchIntentForPackage(pkg);
        if (li == null) {
            toast("التطبيق المختار غير موجود");
            return;
        }
        toast("روح للصفحة اللي فيها الزر، أداة التحديد تطلع بعد 8 ثواني");
        RegionPicker.showLater(this, "region" + Store.sfx(s), 8000);
        startActivity(li);
    }

    private void pickPoint(int s) {
        save();
        String pkg = p.getString("pkg", "");
        if (pkg.isEmpty()) {
            toast("اختر التطبيق أول");
            return;
        }
        if (!Overlay.allowed(this)) {
            toast("لازم إذن الرسم فوق التطبيقات، اضغط «طلب الصلاحيات بالروت»");
            return;
        }
        Intent li = getPackageManager().getLaunchIntentForPackage(pkg);
        if (li == null) {
            toast("التطبيق المختار غير موجود");
            return;
        }
        toast("روح للصفحة اللي فيها الزر، بعد 8 ثواني تطلع لك طبقة تلمس فيها مكان الزر");
        PointPicker.showLater(this, "point" + Store.sfx(s), 8000);
        startActivity(li);
    }

    private void pickRecord(int s) {
        save();
        String pkg = p.getString("pkg", "");
        if (pkg.isEmpty()) {
            toast("اختر التطبيق أول");
            return;
        }
        if (!Overlay.allowed(this)) {
            toast("لازم إذن الرسم فوق التطبيقات، اضغط «طلب الصلاحيات بالروت»");
            return;
        }
        Intent li = getPackageManager().getLaunchIntentForPackage(pkg);
        if (li == null) {
            toast("التطبيق المختار غير موجود");
            return;
        }
        new AlertDialog.Builder(this)
                .setMessage("بفتح التطبيق. روح للصفحة اللي فيها الزر.\n\nبعد 8 ثواني يطلع شريط أحمر مكتوب فيه «أسجّل». وقتها المس الزر مرة وحدة مثل ما تضغطه عادي.\n\nالتطبيق ما بيتأثر بلمستك وقت التسجيل.")
                .setPositiveButton("ابدأ", (d, w) -> {
                    RecordOverlay.showLater(this, s, 8000);
                    startActivity(li);
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void pickMacro(int s) {
        save();
        String pkg = p.getString("pkg", "");
        if (pkg.isEmpty()) {
            toast("اختر التطبيق أول");
            return;
        }
        if (!Overlay.allowed(this)) {
            toast("لازم إذن الرسم فوق التطبيقات، اضغط «طلب الصلاحيات بالروت»");
            return;
        }
        Intent li = getPackageManager().getLaunchIntentForPackage(pkg);
        if (li == null) {
            toast("التطبيق المختار غير موجود");
            return;
        }
        new AlertDialog.Builder(this)
                .setMessage("بفتح التطبيق. بعد 8 ثواني يطلع شريط أحمر فوق.\n\n"
                        + "لما يطلع، سوّ لمساتك بالترتيب، مثلاً المس مكان فاضي وبعدين الزر. التسجيل يبدأ من أول لمسة ويكمل "
                        + MacroOverlay.SECONDS + " ثواني، فارفع إصبعك قبل ما تخلص.\n\n"
                        + "⚠️ لمساتك وقت التسجيل توصل للتطبيق عادي. يعني إذا ضغطت زر التسجيل الحقيقي، بيتسجل فعلاً.")
                .setPositiveButton("ابدأ", (d, w) -> {
                    MacroOverlay.showLater(this, s, 8000);
                    startActivity(li);
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void checkLsposed() {
        save();
        final String pkg = p.getString("pkg", "");
        if (pkg.isEmpty()) {
            toast("اختر التطبيق أول");
            return;
        }
        Intent li = getPackageManager().getLaunchIntentForPackage(pkg);
        if (li == null) {
            toast("التطبيق المختار غير موجود");
            return;
        }
        toast("بفتح التطبيق وأشوف هل الإضافة شغالة داخله...");
        startActivity(li);
        new Thread(() -> {
            String r = null;
            for (int i = 0; i < 4 && r == null; i++) {
                android.os.SystemClock.sleep(1500);
                r = Lsp.request(this, pkg, "ping", -1, -1, 1500);
            }
            final String msg = r != null ? "✅ إضافة LSPosed شغالة: " + r
                    : "❌ الإضافة ما ردت. فعّل «ضغطة مجدولة» في LSPosed، وعلّم على التطبيق في قائمة النطاق، وبعدها أعد تشغيل الجوال أو اقفل التطبيق إجبارياً وافتحه";
            Store.log(this, msg);
            runOnUiThread(() -> {
                toast(msg);
                refresh();
            });
        }).start();
    }

    private void confirmRun(int slot) {
        new AlertDialog.Builder(this)
                .setMessage("هذي بتفتح التطبيق وتضغط الزر فعلياً. تكمل؟")
                .setPositiveButton("اضغط", (d, w) -> runNow(slot, false))
                .setNegativeButton("لا", null)
                .show();
    }

    private void runNow(int slot, boolean check) {
        save();
        if (slot == 1 && !outOn.isChecked()) {
            toast("فعّل الخروج أول");
            return;
        }
        String err = validate(slot);
        boolean canCheck = !p.getString("pkg", "").isEmpty()
                && (p.getString("button" + Store.sfx(slot), "").length() > 0
                || Store.point(p.getString("point" + Store.sfx(slot), "")) != null);
        if (err != null && !(check && canCheck)) {
            toast(err);
            return;
        }
        Intent i = new Intent(this, RunService.class).putExtra("slot", slot).putExtra("check", check);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
        else startService(i);
        toast(check ? "بيفتح التطبيق ويعلّم مكان الزر بدون ضغط" : "بيفتح التطبيق ويضغط الزر");
    }

    private void testSchedule() {
        save();
        if (p.getString("pkg", "").isEmpty()
                || (p.getString("button", "").isEmpty() && Store.point(p.getString("point", "")) == null)) {
            toast("اختر التطبيق واكتب نص زر الدخول أو حدد مكانه أول");
            return;
        }
        Scheduler.testIn(this, 0, 60000);
        new AlertDialog.Builder(this)
                .setMessage("طفّ الشاشة الحين وخلّ الجوال على جنب.\n\nبعد دقيقة بيصحى لحاله ويفتح التطبيق ويحط دائرة على زر الدخول بدون ما يضغط، وبعدها يطفي الشاشة.\n\nبعدها افتح «ضغطة مجدولة» وشوف السجل.")
                .setPositiveButton("تمام", null)
                .show();
    }

    private void saveAndSchedule() {
        save();
        String err = validate(0);
        if (err == null && outOn.isChecked()) err = validate(1);
        if (err != null) {
            toast(err);
            return;
        }
        p.edit().putBoolean("armed", true).commit();
        String msg = Scheduler.schedule(this);
        if (!p.getBoolean("armed", false)) toast("الموعد فات، غيّر التاريخ أو الوقت");
        else toast(msg + "\n" + Scheduler.until(p.getLong("next", 0)));
        refresh();
    }

    private void stopAll() {
        Scheduler.disarm(this);
        RunService.cancelled = true;
        Store.log(this, "تم الإيقاف وإلغاء الجدولة");
        toast("تم الإيقاف وإلغاء الجدولة");
        refresh();
    }

    private void demoMark() {
        if (!Overlay.allowed(this)) {
            toast("ما فيه إذن الرسم فوق التطبيقات، اضغط «طلب الصلاحيات بالروت»");
            return;
        }
        DisplayMetrics m = getResources().getDisplayMetrics();
        Overlay.mark(this, m.widthPixels / 2, m.heightPixels / 2, "1", 4000);
    }

    private void grantPerms() {
        toast("أطلب الروت... وافق إذا طلع لك طلب");
        final String pkg = getPackageName();
        final String u = Root.userArg();
        new Thread(() -> {
            String sh = "id\n"
                    + "appops set " + u + pkg + " SYSTEM_ALERT_WINDOW allow\n"
                    + "pm grant " + u + pkg + " android.permission.POST_NOTIFICATIONS 2>/dev/null\n"
                    + "appops set " + u + pkg + " POST_NOTIFICATION allow 2>/dev/null\n"
                    + "appops set " + u + pkg + " SCHEDULE_EXACT_ALARM allow 2>/dev/null\n"
                    + "appops set " + u + pkg + " RUN_IN_BACKGROUND allow 2>/dev/null\n"
                    + "appops set " + u + pkg + " RUN_ANY_IN_BACKGROUND allow 2>/dev/null\n"
                    + "dumpsys deviceidle whitelist +" + pkg + " >/dev/null 2>&1\n";
            boolean ok = Root.run(sh, 30000).contains("uid=0");
            String msg = ok ? "الروت شغال وانعطت الأذونات" + (Root.user() != 0 ? " (ملف العمل، المستخدم " + Root.user() + ")" : "")
                    : Root.user() != 0
                    ? "ما انعطت صلاحية الروت. التطبيق في ملف العمل: افتح Magisk في الملف الأساسي ← الإعدادات ← وضع تعدد المستخدمين ← «بإدارة المالك»، وبعدها اضغط الزر مرة ثانية ووافق"
                    : "ما انعطت صلاحية الروت، وافق عليها من مدير الروت (Magisk أو KernelSU)";
            Store.log(this, msg);
            runOnUiThread(() -> {
                toast(msg);
                if (ok && p.getBoolean("armed", false)) Scheduler.schedule(this, true);
                refresh();
            });
        }).start();
    }

    private void copyReport() {
        toast("أجمع التقرير...");
        new Thread(() -> {
            StringBuilder r = new StringBuilder("AutoTap 3.9\n");
            r.append("Android ").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT)
                    .append(") user=").append(Root.user()).append(' ').append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
            String me = getPackageName();
            r.append(Root.run("id\nwm size\nwm density\ngetprop ro.build.display.id\n"
                    + "dumpsys power | grep -m1 mWakefulness=\n"
                    + "echo guard=$(cat " + Scheduler.guardFile() + " 2>/dev/null) test=$(cat " + Scheduler.testFile() + " 2>/dev/null)\n"
                    + "echo wakelocks=$(cat /sys/power/wake_lock 2>/dev/null | tr ' ' '\\n' | grep autotap3)\n"
                    + "echo rtc=$(cat /sys/class/rtc/rtc0/wakealarm 2>/dev/null) now=$(date +%s)\n"
                    + "echo guards=$(ps -A -o ARGS 2>/dev/null | grep -c '[a]utotap3_')\n"
                    + "dumpsys package " + me + " | grep -m1 'stopped='\n"
                    + "dumpsys deviceidle whitelist | grep -c " + me + "\n"
                    + "echo '--- alarms'\n"
                    + "dumpsys alarm | grep -B1 -A3 " + me + " | head -n 24", 25000));
            r.append("overlay=").append(Overlay.allowed(this));
            if (Build.VERSION.SDK_INT >= 31) {
                r.append(" exactAlarm=").append(((AlarmManager) getSystemService(Context.ALARM_SERVICE)).canScheduleExactAlarms());
            }
            if (Build.VERSION.SDK_INT >= 24) {
                r.append(" notifications=").append(((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).areNotificationsEnabled());
            }
            r.append(" batteryFree=").append(((PowerManager) getSystemService(Context.POWER_SERVICE)).isIgnoringBatteryOptimizations(getPackageName()));
            r.append("\n--- الإعدادات\n");
            for (Map.Entry<String, ?> e : new TreeMap<>(p.getAll()).entrySet()) {
                if (!"log".equals(e.getKey())) r.append(e.getKey()).append('=').append(e.getValue()).append('\n');
            }
            r.append("--- السجل\n").append(p.getString("log", ""));
            runOnUiThread(() -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("report", r.toString()));
                toast("انتسخ التقرير، الصقه في المحادثة");
            });
        }).start();
    }
}
