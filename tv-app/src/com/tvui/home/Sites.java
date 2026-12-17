package com.tvui.home;

import java.net.URI;
import java.util.Locale;

/** Which website a web address belongs to: its registrable domain (www.ev01.net and play.ev01.net are both ev01.net). */
final class Sites {
    private Sites() {}

    /** Second-level names that countries use under their two-letter ending (bbc.co.uk, abc.net.au). */
    private static final String SECOND_LEVEL = ",co,com,net,org,ac,gov,edu,ne,or,go,gob,nic,mil,sch,ltd,plc,me,info,biz,";

    /** The site of an http(s) address, lower case, or null for anything else. */
    static String site(String url) {
        if (url == null) return null;
        String host;
        try {
            URI u = new URI(url.trim());
            String scheme = u.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) return null;
            host = u.getHost();
        } catch (Exception e) { return null; }
        if (host == null || host.isEmpty()) return null;
        host = host.toLowerCase(Locale.ROOT);
        if (host.matches("[0-9.]+") || host.indexOf(':') >= 0) return host; // an IP address
        if (host.startsWith("www.")) host = host.substring(4);
        String[] l = host.split("\\.");
        if (l.length <= 2) return host;
        String last = l[l.length - 1], second = l[l.length - 2];
        int keep = last.length() == 2 && SECOND_LEVEL.contains("," + second + ",") ? 3 : 2; // co.uk, com.au, ac.in...
        StringBuilder b = new StringBuilder();
        for (int i = Math.max(0, l.length - keep); i < l.length; i++) { if (b.length() > 0) b.append('.'); b.append(l[i]); }
        return b.toString();
    }

    /** True if both addresses are on the same site. */
    static boolean same(String a, String b) {
        String x = site(a);
        return x != null && x.equals(site(b));
    }
}
