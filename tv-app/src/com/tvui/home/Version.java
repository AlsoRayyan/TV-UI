package com.tvui.home;

/** Compares version names such as "v0.6.0" and "0.5.1", part by part as numbers. */
final class Version {
    private Version() {}

    /** True if remote is a later version than local. Anything that isn't a version is never newer. */
    static boolean isNewer(String remote, String local) {
        int[] r = parts(remote), l = parts(local);
        if (r == null || l == null) return false;
        for (int i = 0; i < Math.max(r.length, l.length); i++) {
            int a = i < r.length ? r[i] : 0, b = i < l.length ? l[i] : 0;
            if (a != b) return a > b;
        }
        return false;
    }

    private static int[] parts(String v) {
        if (v == null) return null;
        String s = v.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        if (!s.matches("\\d+(\\.\\d+)*")) return null;
        String[] p = s.split("\\.");
        int[] n = new int[p.length];
        try {
            for (int i = 0; i < p.length; i++) n[i] = Integer.parseInt(p[i]);
        } catch (NumberFormatException e) { return null; }
        return n;
    }
}
