package com.autotap3;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/** عناصر الشاشة كما يقرأها uiautomator dump، مع ربط كل عنصر بأبوه. */
final class UiTree {

    static final class N {
        String text = "";
        String desc = "";
        String pkg = "";
        String id = "";
        boolean enabled = true;
        boolean clickable = false;
        boolean longClickable = false;
        boolean checkable = false;
        String cls = "";
        int l, t, r, b;
        N parent;

        boolean hasBounds() {
            return r > l && b > t;
        }
    }

    final List<N> nodes = new ArrayList<>();
    boolean ok;

    static UiTree parse(String raw) {
        UiTree tree = new UiTree();
        if (raw == null) return tree;
        int start = raw.indexOf("<?xml");
        if (start < 0) start = raw.indexOf("<hierarchy");
        if (start < 0) return tree;
        int end = raw.lastIndexOf("</hierarchy>");
        String xml = end > start ? raw.substring(start, end + "</hierarchy>".length()) : raw.substring(start);
        try {
            Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                    .parse(new ByteArrayInputStream(xml.getBytes("UTF-8")));
            walk(doc.getDocumentElement(), null, tree.nodes);
            tree.ok = !tree.nodes.isEmpty();
        } catch (Exception e) {
            tree.ok = false;
        }
        return tree;
    }

    private static void walk(Element el, N parent, List<N> out) {
        N self = parent;
        if ("node".equals(el.getTagName())) {
            N n = new N();
            n.text = el.getAttribute("text");
            n.desc = el.getAttribute("content-desc");
            n.pkg = el.getAttribute("package");
            n.id = el.getAttribute("resource-id");
            n.enabled = !"false".equals(el.getAttribute("enabled"));
            n.clickable = "true".equals(el.getAttribute("clickable"));
            n.longClickable = "true".equals(el.getAttribute("long-clickable"));
            n.checkable = "true".equals(el.getAttribute("checkable"));
            n.cls = el.getAttribute("class");
            String[] p = el.getAttribute("bounds").split("[^0-9-]+");
            if (p.length >= 5) {
                try {
                    n.l = Integer.parseInt(p[1]);
                    n.t = Integer.parseInt(p[2]);
                    n.r = Integer.parseInt(p[3]);
                    n.b = Integer.parseInt(p[4]);
                } catch (NumberFormatException ignored) {
                    // يبقى بدون حدود
                }
            }
            n.parent = parent;
            out.add(n);
            self = n;
        }
        for (Node c = el.getFirstChild(); c != null; c = c.getNextSibling()) {
            if (c instanceof Element) walk((Element) c, self, out);
        }
    }

    boolean hasPkg(String pkg) {
        for (N n : nodes) if (pkg.equals(n.pkg)) return true;
        return false;
    }

    String firstPkg() {
        for (N n : nodes) if (n.pkg.length() > 0) return n.pkg;
        return "";
    }

    /** يشيل علامات الاتجاه المخفية ويوحد المسافات. */
    static String clean(String s) {
        if (s == null) return "";
        return s.replaceAll("[\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF]", "")
                .replaceAll("[\\s\\u00A0]+", " ")
                .trim();
    }

    /** للمقارنة فقط: يوحد الهمزات والتاء المربوطة والياء والأرقام ويشيل التشكيل. */
    static String norm(String s) {
        String x = clean(s).toLowerCase(Locale.ROOT)
                .replaceAll("[\\u064B-\\u0652\\u0640]", "");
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
