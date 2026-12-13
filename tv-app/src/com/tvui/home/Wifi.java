package com.tvui.home;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.wifi.ScanResult;
import android.net.wifi.SupplicantState;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The TV's Wi-Fi as the launcher shows it: what it's connected to, the
 * networks around, and joining one.
 *
 * Joining uses WifiManager.addNetwork/enableNetwork. Android only allows that
 * for apps that target Android 9 (API 28) or lower, which is why TV Home
 * targets API 28. Network names need the Location permission (Android hides
 * them from apps otherwise).
 */
final class Wifi {

    private Wifi() { }

    static WifiManager wm(Context c) { return (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE); }

    /** Strips the quotes Android puts around SSIDs; null for a hidden or unknown name. */
    static String clean(String ssid) {
        if (ssid == null) return null;
        if (ssid.length() >= 2 && ssid.startsWith("\"") && ssid.endsWith("\"")) ssid = ssid.substring(1, ssid.length() - 1);
        if (ssid.isEmpty() || ssid.equals("<unknown ssid>") || ssid.equals("0x")) return null;
        return ssid;
    }

    /** 0 to 3 bars, like the launcher's icon. */
    static int bars(int rssi) {
        if (rssi >= -60) return 3;
        if (rssi >= -70) return 2;
        if (rssi >= -85) return 1;
        return 0;
    }

    static String band(int freq) {
        if (freq >= 5900) return "6 GHz";
        if (freq >= 4900) return "5 GHz";
        if (freq > 0) return "2.4 GHz";
        return "";
    }

    static boolean secured(ScanResult r) {
        String c = r.capabilities == null ? "" : r.capabilities;
        return c.contains("WEP") || c.contains("PSK") || c.contains("EAP") || c.contains("SAE");
    }

    static boolean ethernet(Context c) {
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        Network n = cm.getActiveNetwork();
        NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
        return nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
    }

    static boolean online(Context c) {
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        Network n = cm.getActiveNetwork();
        NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
        return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    /**
     * {on, connected, ssid, bars, band, ethernet, online, names (false when
     * Android hides network names), nets: [{ssid, bars, band, lock, saved}]}
     */
    static String state(Context c, boolean canSeeNames) {
        JSONObject o = new JSONObject();
        try {
            WifiManager wm = wm(c);
            boolean on = wm != null && wm.isWifiEnabled();
            o.put("on", on);
            o.put("ethernet", ethernet(c));
            o.put("online", online(c));
            o.put("names", canSeeNames);
            String cur = null;
            if (wm != null && on) {
                WifiInfo wi = wm.getConnectionInfo();
                boolean conn = wi != null && wi.getNetworkId() != -1 && wi.getSupplicantState() == SupplicantState.COMPLETED;
                o.put("connected", conn);
                if (conn) {
                    cur = clean(wi.getSSID());
                    o.put("ssid", cur == null ? "" : cur);
                    o.put("bars", bars(wi.getRssi()));
                    o.put("band", band(wi.getFrequency()));
                }
            } else o.put("connected", false);

            JSONArray nets = new JSONArray();
            if (wm != null && on) {
                Map<String, ScanResult> best = new HashMap<>();
                List<ScanResult> rs = null;
                try { rs = wm.getScanResults(); } catch (SecurityException e) { rs = null; }
                if (rs != null) for (ScanResult r : rs) {
                    String s = clean(r.SSID);
                    if (s == null) continue;
                    ScanResult b = best.get(s);
                    if (b == null || r.level > b.level) best.put(s, r);
                }
                java.util.Set<String> saved = savedNames(wm);
                java.util.List<ScanResult> sorted = new java.util.ArrayList<>(best.values());
                java.util.Collections.sort(sorted, (a, b) -> b.level - a.level);
                for (ScanResult r : sorted) {
                    String s = clean(r.SSID);
                    if (s.equals(cur)) continue;
                    JSONObject n = new JSONObject();
                    n.put("ssid", s);
                    n.put("bars", bars(r.level));
                    n.put("band", band(r.frequency));
                    n.put("lock", secured(r));
                    n.put("saved", saved.contains(s));
                    nets.put(n);
                    if (nets.length() >= 8) break;
                }
            }
            o.put("nets", nets);
        } catch (Exception e) {
            // a JSON or Wi-Fi service hiccup: report what we have
        }
        return o.toString();
    }

    @SuppressWarnings("deprecation")
    private static java.util.Set<String> savedNames(WifiManager wm) {
        java.util.Set<String> out = new java.util.HashSet<>();
        try {
            List<WifiConfiguration> cs = wm.getConfiguredNetworks();
            if (cs != null) for (WifiConfiguration cfg : cs) { String s = clean(cfg.SSID); if (s != null) out.add(s); }
        } catch (SecurityException e) { /* no location permission */ }
        return out;
    }

    static void scan(Context c) {
        WifiManager wm = wm(c);
        if (wm == null) return;
        try {
            if (!wm.isWifiEnabled()) return;
            wm.startScan();
        } catch (SecurityException e) { /* fine: we show the last results */ }
    }

    /**
     * Joins ssid. With an empty password: a saved network, or an open one.
     * Blocks for up to 25 seconds; returns "ok", "settings" (Android didn't
     * let the app do it, so open the TV's Wi-Fi settings), "password" (it
     * wouldn't connect: most likely a wrong password) or "failed".
     */
    @SuppressWarnings("deprecation")
    static String join(Context c, String ssid, String password, boolean lock) {
        WifiManager wm = wm(c);
        if (wm == null || ssid == null || ssid.isEmpty()) return "failed";
        try {
            if (!wm.isWifiEnabled()) {
                wm.setWifiEnabled(true);
                for (int k = 0; k < 10 && !wm.isWifiEnabled(); k++) sleep(500);
            }
            int id = -1;
            boolean added = false;
            String quoted = "\"" + ssid + "\"";
            if (password == null || password.isEmpty()) {
                List<WifiConfiguration> cs = null;
                try { cs = wm.getConfiguredNetworks(); } catch (SecurityException e) { cs = null; }
                if (cs != null) for (WifiConfiguration cfg : cs) if (quoted.equals(cfg.SSID)) { id = cfg.networkId; break; }
            }
            if (id == -1) {
                if (lock && (password == null || password.isEmpty())) return "settings";
                WifiConfiguration cfg = new WifiConfiguration();
                cfg.SSID = quoted;
                if (lock) cfg.preSharedKey = "\"" + password + "\"";
                else cfg.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
                id = wm.addNetwork(cfg);
                added = true;
            }
            if (id == -1) return "settings";
            if (!wm.enableNetwork(id, true)) { if (added) wm.removeNetwork(id); return "settings"; }
            wm.reconnect();
            for (int k = 0; k < 50; k++) {
                sleep(500);
                WifiInfo wi = wm.getConnectionInfo();
                if (wi != null && wi.getNetworkId() == id && wi.getSupplicantState() == SupplicantState.COMPLETED) {
                    if (added) wm.saveConfiguration();
                    return "ok";
                }
            }
            if (added) wm.removeNetwork(id);
            return lock ? "password" : "failed";
        } catch (SecurityException e) {
            return "settings";
        }
    }

    private static void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }

    @SuppressWarnings("deprecation")
    static boolean anyConnected(Context c) {
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkInfo ni = cm == null ? null : cm.getActiveNetworkInfo();
        return ni != null && ni.isConnected();
    }
}
