package com.tvui.home;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** A list of ad and pop-up servers (hosts-file format); a host or any of its subdomains counts. */
final class AdHosts {
    private final Set<String> hosts;

    private AdHosts(Set<String> hosts) { this.hosts = hosts; }

    static AdHosts empty() { return new AdHosts(new HashSet<String>()); }

    /** Reads lines like "0.0.0.0 popads.net" (or a bare host per line); comments and localhost are skipped. */
    static AdHosts parse(Reader in) throws IOException {
        Set<String> s = new HashSet<>();
        BufferedReader r = new BufferedReader(in);
        for (String line; (line = r.readLine()) != null; ) {
            int hash = line.indexOf('#');
            if (hash >= 0) line = line.substring(0, hash);
            String[] p = line.trim().split("\\s+");
            String host = p.length >= 2 ? p[1] : p[0];
            if (p.length == 1 && !host.contains(".")) continue;
            host = host.toLowerCase(Locale.ROOT);
            if (host.isEmpty() || host.equals("localhost") || host.matches("[0-9.:]+") || !host.contains(".")) continue;
            s.add(host);
        }
        return new AdHosts(s);
    }

    int size() { return hosts.size(); }

    boolean blocked(String host) {
        if (host == null || host.isEmpty()) return false;
        String h = host.toLowerCase(Locale.ROOT);
        while (true) {
            if (hosts.contains(h)) return true;
            int dot = h.indexOf('.');
            if (dot < 0 || h.indexOf('.', dot + 1) < 0) return false; // stop at the bare site name
            h = h.substring(dot + 1);
        }
    }
}
