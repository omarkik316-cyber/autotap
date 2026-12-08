package com.autotap4;

import java.util.Locale;

/** توحيد النصوص للمقارنة: علامات الاتجاه، المسافات، الهمزات، التاء المربوطة، التشكيل، الأرقام. */
final class Norm {

    private Norm() {
    }

    static String clean(CharSequence cs) {
        if (cs == null) return "";
        return cs.toString()
                .replaceAll("[\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF]", "")
                .replaceAll("[\\s\\u00A0]+", " ")
                .trim();
    }

    static String norm(CharSequence cs) {
        String x = clean(cs).toLowerCase(Locale.ROOT).replaceAll("[\\u064B-\\u0652\\u0640]", "");
        StringBuilder sb = new StringBuilder(x.length());
        for (int i = 0; i < x.length(); i++) {
            char ch = x.charAt(i);
            if (ch == 'أ' || ch == 'إ' || ch == 'آ') ch = 'ا';
            else if (ch == 'ى') ch = 'ي';
            else if (ch == 'ة') ch = 'ه';
            else if (ch >= '٠' && ch <= '٩') ch = (char) ('0' + (ch - '٠'));
            else if (ch >= '۰' && ch <= '۹') ch = (char) ('0' + (ch - '۰'));
            sb.append(ch);
        }
        return sb.toString();
    }
}
