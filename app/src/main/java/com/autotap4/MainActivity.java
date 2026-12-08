package com.autotap4;

import android.Manifest;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

public class MainActivity extends Activity {

    private static final int NUM = InputType.TYPE_CLASS_NUMBER, TXT = InputType.TYPE_CLASS_TEXT;
    private static final String VERSION = "4.2";

    private SharedPreferences p;
    private float dp;
    private final Handler h = new Handler(Looper.getMainLooper());

    private TextView status, service, logView;
    private Button appBtn, dateBtn;
    private CheckBox daily, outOn, restart, close, sleepAfter, lsposed;
    private LinearLayout outBox, advBox;
    private EditText waitApp, waitSuccess, tries, retryGap, preTapDelay;
    private final Button[] timeBtn = new Button[2];
    private final EditText[] second = new EditText[2], button = new EditText[2], success = new EditText[2], which = new EditText[2];
    private final TextView[] pointText = new TextView[2];

    private final Runnable refresher = new Runnable() {
        @Override
        public void run() {
            refresh();
            h.postDelayed(this, 1500);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        p = Prefs.get(this);
        if (work() && !p.contains("lsposed")) {
            // داخل ملف العمل ما فيه إمكانية وصول أصلاً، فوضع LSPosed هو الطريق
            p.edit().putBoolean("lsposed", true).commit();
        }
        dp = getResources().getDisplayMetrics().density;
        setTitle("ضغطة مجدولة " + VERSION);
        setContentView(ui());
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

    // ---------------------------------------------------------------- بناء الشاشة

    private View ui() {
        ScrollView sv = new ScrollView(this);
        LinearLayout root = vbox();
        root.setPadding(px(14), px(10), px(14), px(40));
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sv.addView(root);

        service = text(root, "", 15, true);
        LinearLayout sr = hbox(root);
        button(sr, "إعدادات إمكانية الوصول", v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        button(sr, "فعّل بالروت", v -> enableByRoot());

        status = text(root, "", 15, true);
        status.setPadding(px(12), px(10), px(12), px(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFE3F2FD);
        bg.setCornerRadius(px(10));
        status.setBackground(bg);

        LinearLayout s1 = section(root, "التطبيق والموعد");
        appBtn = button(s1, "اختر التطبيق", v -> pickApp());
        daily = check(s1, "كرر يومياً");
        dateBtn = button(s1, "التاريخ", v -> pickDate());
        daily.setOnCheckedChangeListener((v, on) -> dateBtn.setVisibility(on ? View.GONE : View.VISIBLE));

        for (int s = 0; s <= 1; s++) {
            final int slot = s;
            LinearLayout sec = section(root, Prefs.name(s));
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
            button[s] = field(box, "نص الزر مثل ما هو مكتوب (اختياري إذا حددت مكانه)", TXT);
            success[s] = field(box, "رسالة النجاح اللي تطلع بعد الضغط", TXT);
            pointText[s] = text(box, "", 14, true);
            LinearLayout r0 = hbox(box);
            button(r0, "حدد مكان الضغطة بنفسك", v -> pickPoint(slot));
            button(r0, "امسح المكان", v -> {
                p.edit().remove("point" + Prefs.sfx(slot)).apply();
                refresh();
            });
            which[s] = field(box, "رقم الزر إذا تكرر نفس النص (0 = بدون)", NUM);
            LinearLayout r1 = hbox(box);
            button(r1, "فحص (بدون ضغط)", v -> runNow(slot, true));
            button(r1, "تجربة (ضغط فعلي)", v -> new AlertDialog.Builder(this)
                    .setMessage("بيفتح التطبيق ويضغط الزر فعلياً. تكمل؟")
                    .setPositiveButton("اضغط", (d, w) -> runNow(slot, false))
                    .setNegativeButton("لا", null).show());
        }

        button(root, "إعدادات متقدمة ▾", v ->
                advBox.setVisibility(advBox.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        advBox = section(root, "متقدم");
        advBox.setVisibility(View.GONE);
        waitApp = field(advBox, "انتظار التطبيق والزر (ثواني)", NUM);
        waitSuccess = field(advBox, "انتظار رسالة النجاح بعد آخر ضغطة (ثواني)", NUM);
        tries = field(advBox, "أقصى عدد ضغطات (كل ضغطة بطريقة)", NUM);
        retryGap = field(advBox, "يعيد الضغط بعد كم ثانية إذا ما أثرت", NUM);
        preTapDelay = field(advBox, "انتظار قبل الضغط بعد ما يجهز الزر (ثواني)", NUM);
        close = check(advBox, "يطلع للشاشة الرئيسية بعد الضغط");
        sleepAfter = check(advBox, "يطفي الشاشة بعد ما يخلص (إذا كانت مطفية)");
        restart = check(advBox, "يقفل التطبيق ويفتحه من جديد قبل الضغط (يحتاج روت)");
        text(advBox, "إضافة LSPosed", 15, true);
        lsposed = check(advBox, "اضغط من داخل التطبيق عبر LSPosed (وإذا ما ردت يرجع للطريقة العادية)");
        button(advBox, "افحص إضافة LSPosed", v -> checkLsposed());

        LinearLayout a1 = hbox(root);
        button(a1, "حفظ وجدولة", v -> saveAndSchedule());
        button(a1, "إيقاف", v -> {
            Scheduler.disarm(this);
            RunService.cancelled = true;
            Prefs.log(this, "تم الإيقاف وإلغاء الجدولة");
            refresh();
        });
        LinearLayout a2 = hbox(root);
        button(a2, "نسخ تقرير التشخيص", v -> copyReport());
        button(a2, "مسح السجل", v -> {
            p.edit().remove("log").apply();
            refresh();
        });
        text(root, "السجل (الأحدث فوق)", 15, true);
        logView = text(root, "", 12, false);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextIsSelectable(true);
        return sv;
    }

    private static boolean work() {
        return android.os.Process.myUserHandle().hashCode() != 0;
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
        parent.addView(l, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return l;
    }

    private TextView text(LinearLayout parent, String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, px(6), 0, px(2));
        parent.addView(t, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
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
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = px(12);
        root.addView(box, lp);
        text(box, title, 17, true).setTextColor(0xFF1565C0);
        return box;
    }

    private EditText field(LinearLayout parent, String label, int type) {
        text(parent, label, 13, false);
        EditText e = new EditText(this);
        e.setInputType(type);
        e.setSingleLine(true);
        parent.addView(e, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return e;
    }

    private Button button(LinearLayout parent, String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        parent.addView(b, parent.getOrientation() == LinearLayout.HORIZONTAL
                ? new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                : new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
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
        updateDate();
        for (int s = 0; s <= 1; s++) {
            String x = Prefs.sfx(s);
            second[s].setText(String.valueOf(p.getInt("second" + x, 0)));
            button[s].setText(p.getString("button" + x, ""));
            success[s].setText(p.getString("success" + x, ""));
            which[s].setText(String.valueOf(p.getInt("which" + x, 0)));
            updateTime(s);
        }
        outOn.setChecked(p.getBoolean("outOn", false));
        outBox.setVisibility(outOn.isChecked() ? View.VISIBLE : View.GONE);
        waitApp.setText(String.valueOf(p.getInt("waitApp", 60)));
        waitSuccess.setText(String.valueOf(p.getInt("waitSuccess", 20)));
        tries.setText(String.valueOf(p.getInt("tries", 3)));
        retryGap.setText(String.valueOf(p.getInt("retryGap", 6)));
        preTapDelay.setText(String.valueOf(p.getInt("preTapDelay", 1)));
        close.setChecked(p.getBoolean("close", true));
        sleepAfter.setChecked(p.getBoolean("sleepAfter", true));
        restart.setChecked(p.getBoolean("restart", false));
        lsposed.setChecked(p.getBoolean("lsposed", false));
    }

    private static int num(EditText t, int def, int min, int max) {
        try {
            return Math.max(min, Math.min(max, Integer.parseInt(t.getText().toString().trim())));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private void save() {
        SharedPreferences.Editor e = p.edit();
        e.putBoolean("daily", daily.isChecked()).putBoolean("outOn", outOn.isChecked());
        for (int s = 0; s <= 1; s++) {
            String x = Prefs.sfx(s);
            e.putInt("second" + x, num(second[s], 0, 0, 59));
            e.putString("button" + x, button[s].getText().toString().trim());
            e.putString("success" + x, success[s].getText().toString().trim());
            e.putInt("which" + x, num(which[s], 0, 0, 50));
        }
        e.putInt("waitApp", num(waitApp, 60, 5, 600));
        e.putInt("waitSuccess", num(waitSuccess, 20, 3, 300));
        e.putInt("tries", num(tries, 3, 1, 10));
        e.putInt("retryGap", num(retryGap, 6, 2, 120));
        e.putInt("preTapDelay", num(preTapDelay, 1, 0, 60));
        e.putBoolean("close", close.isChecked()).putBoolean("sleepAfter", sleepAfter.isChecked())
                .putBoolean("restart", restart.isChecked()).putBoolean("lsposed", lsposed.isChecked());
        e.commit();
    }

    private String validate(int slot) {
        String x = Prefs.sfx(slot), name = Prefs.name(slot);
        if (p.getString("pkg", "").isEmpty()) return "اختر التطبيق أول";
        String b = p.getString("button" + x, ""), ok = p.getString("success" + x, "");
        boolean pt = Prefs.point(p.getString("point" + x, "")) != null;
        if (b.isEmpty() && !pt) return "اكتب نص زر " + name + " أو حدد مكانه";
        if (!ok.isEmpty() && !b.isEmpty() && Norm.norm(b).contains(Norm.norm(ok))) return "رسالة النجاح لازم تختلف عن نص الزر";
        return null;
    }

    private void updateTime(int s) {
        String x = Prefs.sfx(s);
        int hh = p.getInt("hour" + x, s == 1 ? 16 : 8), mm = p.getInt("minute" + x, 0);
        timeBtn[s].setText(String.format(Locale.US, "الوقت: %02d:%02d %s", hh % 12 == 0 ? 12 : hh % 12, mm, hh < 12 ? "AM" : "PM"));
    }

    private void updateDate() {
        Calendar c = Calendar.getInstance();
        dateBtn.setText(String.format(Locale.US, "التاريخ: %04d-%02d-%02d", p.getInt("year", c.get(Calendar.YEAR)),
                p.getInt("month", c.get(Calendar.MONTH)) + 1, p.getInt("day", c.get(Calendar.DAY_OF_MONTH))));
    }

    private void refresh() {
        boolean lsp = p.getBoolean("lsposed", false);
        service.setText(TapService.on() ? "✅ خدمة الضغط شغالة"
                : lsp ? (work() ? "💼 نسخة ملف العمل: تشتغل بإضافة LSPosed (افحصها من الإعدادات المتقدمة)"
                : "ℹ️ بدون إمكانية الوصول: يشتغل بإضافة LSPosed (افحصها من الإعدادات المتقدمة)")
                : "❌ خدمة الضغط مو مفعّلة: فعّلها من إعدادات إمكانية الوصول، أو فعّل وضع LSPosed من الإعدادات المتقدمة");
        service.setTextColor(TapService.on() ? 0xFF2E7D32 : lsp ? 0xFF1565C0 : 0xFFC62828);
        long next = p.getLong("next", 0);
        if (RunService.isRunning()) status.setText("⏳ فيه تشغيل شغال الحين");
        else if (p.getBoolean("armed", false) && next > 0) {
            status.setText("الموعد القادم (" + Prefs.name(p.getInt("nextSlot", 0)) + "):\n" + Scheduler.fmt(next) + "\n" + Scheduler.until(next));
        } else status.setText("ما فيه موعد مجدول");
        for (int s = 0; s <= 1; s++) {
            String pt = p.getString("point" + Prefs.sfx(s), "");
            pointText[s].setText(pt.isEmpty() ? "مكان الضغطة: يدوّر على الزر بالنص" : "📍 مكان الضغطة: " + pt + " (حددته بنفسك)");
        }
        String[] lines = p.getString("log", "").split("\n");
        StringBuilder sb = new StringBuilder();
        for (int i = lines.length - 1; i >= 0; i--) if (!lines[i].isEmpty()) sb.append(lines[i]).append('\n');
        logView.setText(sb.toString());
    }

    // ---------------------------------------------------------------- الأزرار

    private void enableByRoot() {
        toast("أطلب الروت...");
        final boolean work = android.os.Process.myUserHandle().hashCode() != 0;
        new Thread(() -> {
            String msg = Root.enableService(this)
                    ? (work ? "تم إعطاء الأذونات لنسخة ملف العمل. خدمة إمكانية الوصول ما تشتغل هنا، استخدم وضع LSPosed"
                    : "تم، الخدمة بتشتغل خلال ثواني")
                    : "ما انعطى الروت" + (work ? " لملف العمل. في Magisk: الإعدادات ← وضع تعدد المستخدمين ← «بإدارة المالك»"
                    : ". فعّل الخدمة من الإعدادات بيدك");
            Prefs.log(this, msg);
            runOnUiThread(() -> toast(msg));
        }).start();
    }

    /** ما فيه إذن رسم فوق التطبيقات: نعطيه طرق ثانية بدل ما يوقف. */
    private void noOverlay(final int slot) {
        new AlertDialog.Builder(this)
                .setTitle("يحتاج إذن «الرسم فوق التطبيقات»")
                .setMessage("أداة تحديد المكان ترسم طبقة فوق التطبيق، فتحتاج هذا الإذن.\n\n"
                        + "وإذا ما تبي الإذن: اكتب نص الزر بدل المكان، أو اضغط «فحص (بدون ضغط)» "
                        + "وخذ الإحداثيات من السجل واكتبها يدوياً.")
                .setPositiveButton("افتح إعدادات الإذن", (d, w) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                android.net.Uri.parse("package:" + getPackageName())));
                    } catch (Exception e) {
                        toast("ما قدرت أفتح الإعدادات: " + e.getMessage());
                    }
                })
                .setNeutralButton("اكتب الإحداثيات", (d, w) -> manualPoint(slot))
                .setNegativeButton("إلغاء", null)
                .show();
    }

    /** إدخال مكان الضغطة بالأرقام، بدون أي إذن. */
    private void manualPoint(final int slot) {
        final EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setHint("مثال: 540,1200");
        e.setText(p.getString("point" + Prefs.sfx(slot), ""));
        new AlertDialog.Builder(this)
                .setTitle("مكان الضغطة (x,y)")
                .setMessage("اكتب الإحداثيات مثل ما طلعت في السجل بعد «فحص (بدون ضغط)»")
                .setView(e)
                .setPositiveButton("حفظ", (d, w) -> {
                    int[] xy = Prefs.point(e.getText().toString());
                    if (xy == null) {
                        toast("اكتبها كذا: 540,1200");
                        return;
                    }
                    p.edit().putString("point" + Prefs.sfx(slot), xy[0] + "," + xy[1]).commit();
                    Prefs.log(this, "انحفظ مكان الضغطة يدوياً: " + xy[0] + "," + xy[1]);
                    refresh();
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
        final long user = p.getLong("user", -1);
        if (!Lsp.sameProfile(this, user)) {
            Prefs.log(this, "التطبيق المستهدف في ملف ثاني، فالطلبات بتمر عبر الروت");
        }
        toast("بفتح التطبيق وأشوف هل الإضافة شغالة داخله...");
        Apps.launch(this, pkg, user);
        new Thread(() -> {
            String r = null;
            for (int i = 0; i < 5 && r == null; i++) {
                android.os.SystemClock.sleep(1500);
                r = Lsp.ping(this, pkg, user, 1500);
            }
            final String msg = r != null ? "✅ إضافة LSPosed " + r
                    : "❌ الإضافة ما ردت (" + Lsp.lastError + "). فعّل «ضغطة مجدولة» في LSPosed، وعلّم على التطبيق في النطاق، وبعدها اقفل التطبيق إجبارياً وافتحه";
            Prefs.log(this, msg);
            runOnUiThread(() -> {
                toast(msg);
                refresh();
            });
        }).start();
    }

    private void pickApp() {
        final List<Apps.App> apps = Apps.list(this);
        String[] names = new String[apps.size()];
        for (int i = 0; i < names.length; i++) names[i] = apps.get(i).label;
        new AlertDialog.Builder(this).setTitle("اختر التطبيق").setItems(names, (d, i) -> {
            Apps.App a = apps.get(i);
            p.edit().putString("pkg", a.pkg).putString("label", a.label).putLong("user", a.user).apply();
            appBtn.setText("التطبيق: " + a.label);
        }).show();
    }

    private void pickTime(int s) {
        String x = Prefs.sfx(s);
        new TimePickerDialog(this, (v, hh, mm) -> {
            p.edit().putInt("hour" + x, hh).putInt("minute" + x, mm).apply();
            updateTime(s);
        }, p.getInt("hour" + x, s == 1 ? 16 : 8), p.getInt("minute" + x, 0), false).show();
    }

    private void pickDate() {
        Calendar c = Calendar.getInstance();
        new DatePickerDialog(this, (v, y, m, d) -> {
            p.edit().putInt("year", y).putInt("month", m).putInt("day", d).apply();
            updateDate();
        }, p.getInt("year", c.get(Calendar.YEAR)), p.getInt("month", c.get(Calendar.MONTH)),
                p.getInt("day", c.get(Calendar.DAY_OF_MONTH))).show();
    }

    private void pickPoint(int s) {
        save();
        String pkg = p.getString("pkg", "");
        if (pkg.isEmpty()) {
            toast("اختر التطبيق أول");
            return;
        }
        if (!Marks.allowed(this)) {
            noOverlay(s);
            return;
        }
        toast("روح للصفحة اللي فيها الزر، بعد 7 ثواني تطلع طبقة تلمس فيها مكانه");
        Marks.showPicker(this, "point" + Prefs.sfx(s), 7000);
        Apps.launch(this, pkg, p.getLong("user", -1));
    }

    private void runNow(int slot, boolean check) {
        save();
        if (slot == 1 && !outOn.isChecked()) {
            toast("فعّل الخروج أول");
            return;
        }
        String err = validate(slot);
        if (err != null) {
            toast(err);
            return;
        }
        if (!TapService.on() && !p.getBoolean("lsposed", false)) {
            toast("فعّل خدمة الضغط أول، أو فعّل وضع LSPosed من الإعدادات المتقدمة");
            return;
        }
        RunService.start(this, new Intent(this, RunService.class).putExtra("slot", slot).putExtra("check", check));
        toast(check ? "بيفتح التطبيق ويعلّم مكان الضغطة بدون ضغط" : "بيفتح التطبيق ويضغط");
    }

    private void saveAndSchedule() {
        save();
        String err = validate(0);
        if (err == null && outOn.isChecked()) err = validate(1);
        if (err != null) {
            toast(err);
            return;
        }
        if (!TapService.on() && !p.getBoolean("lsposed", false)) {
            toast("⚠️ خدمة الضغط مو مفعّلة، فعّلها عشان يشتغل الموعد");
        }
        p.edit().putBoolean("armed", true).commit();
        String msg = Scheduler.schedule(this, false);
        toast(p.getBoolean("armed", false) ? msg + "\n" + Scheduler.until(p.getLong("next", 0)) : "الموعد فات، غيّر الوقت أو التاريخ");
        refresh();
    }

    private void copyReport() {
        StringBuilder r = new StringBuilder("ضغطة مجدولة " + VERSION + "\n");
        r.append("Android ").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT).append(") ")
                .append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
        r.append("user=").append(android.os.Process.myUserHandle().hashCode())
                .append(work() ? " (ملف العمل)" : " (الملف الأساسي)");
        r.append(" overlay=").append(Marks.allowed(this));
        r.append(" service=").append(TapService.on());
        if (Build.VERSION.SDK_INT >= 31) {
            r.append(" exactAlarm=").append(((AlarmManager) getSystemService(Context.ALARM_SERVICE)).canScheduleExactAlarms());
        }
        r.append("\n--- الإعدادات\n");
        for (Map.Entry<String, ?> e : new TreeMap<>(p.getAll()).entrySet()) {
            if (!"log".equals(e.getKey())) r.append(e.getKey()).append('=').append(e.getValue()).append('\n');
        }
        r.append("--- السجل\n").append(p.getString("log", ""));
        ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("report", r.toString()));
        toast("انتسخ التقرير، الصقه في المحادثة");
    }
}
