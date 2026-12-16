package com.tvui.home;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Keeps TV Home up to date from the GitHub releases of AlsoRayyan/TV-UI.
 * Checks on start and once a day; Install downloads the apk and hands it to
 * Android's installer, which asks "Install?" once. A failure changes nothing.
 */
final class Updater {
    static final String LATEST = "https://api.github.com/repos/AlsoRayyan/TV-UI/releases/latest";
    static final long DAY_MS = 24L * 60 * 60 * 1000, STALE_MS = 5L * 60 * 1000;

    private Updater() {}

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("update", Context.MODE_PRIVATE); }

    static String current(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception e) { return "0"; }
    }

    /** Looks for a newer release in the background (at most daily unless forced); `changed` runs when it finds one. */
    static void check(Context ctx, boolean force, Runnable changed) {
        final Context c = ctx.getApplicationContext();
        if (!force && System.currentTimeMillis() - prefs(c).getLong("checkedAt", 0) < DAY_MS) return;
        new Thread(() -> {
            try {
                Release r = Release.parse(get(LATEST));
                SharedPreferences.Editor e = prefs(c).edit().putLong("checkedAt", System.currentTimeMillis());
                if (r != null) e.putString("version", r.version).putString("url", r.apkUrl);
                e.apply();
                if (r != null && Version.isNewer(r.version, current(c)) && changed != null) changed.run();
            } catch (Exception ignored) { /* offline: try again next start */ }
        }).start();
    }

    /** {current, available, state: none|ready|downloading|failed|needs-permission, error} for the launcher. */
    static String state(Context c) {
        SharedPreferences p = prefs(c);
        String cur = current(c), v = p.getString("version", "");
        boolean newer = Version.isNewer(v, cur);
        String st = "none";
        if (newer) {
            String s = p.getString("state", "");
            if (s.equals("downloading") && System.currentTimeMillis() - p.getLong("stateAt", 0) < STALE_MS) st = "downloading";
            else if (s.equals("failed")) st = "failed";
            else st = canInstall(c) ? "ready" : "needs-permission";
        }
        try {
            return new JSONObject().put("current", cur).put("available", newer ? v : "").put("state", st)
                    .put("error", p.getString("error", "")).toString();
        } catch (Exception e) { return "{}"; }
    }

    static boolean canInstall(Context c) {
        return Build.VERSION.SDK_INT < 26 || c.getPackageManager().canRequestPackageInstalls();
    }

    /** Opens Android's "Install unknown apps" switch for TV Home. */
    static void allow(Activity a) {
        if (Build.VERSION.SDK_INT < 26) return;
        Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName()));
        try { a.startActivity(i); } catch (Exception e) { a.startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS)); }
    }

    static void mark(Context c, String state, String error) {
        prefs(c).edit().putString("state", state).putLong("stateAt", System.currentTimeMillis()).putString("error", error == null ? "" : error).apply();
    }

    /** Downloads the new apk and starts Android's installer; `changed` runs when the state moves on. */
    static void install(Activity a, Runnable changed) {
        final Context c = a.getApplicationContext();
        if (!canInstall(c)) { allow(a); return; }
        final String url = prefs(c).getString("url", "");
        if (url.isEmpty()) return;
        mark(c, "downloading", null);
        if (changed != null) changed.run();
        new Thread(() -> {
            PackageInstaller pi = c.getPackageManager().getPackageInstaller();
            int id = -1;
            try {
                PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                id = pi.createSession(sp);
                PackageInstaller.Session s = pi.openSession(id);
                HttpURLConnection h = open(url);
                try (InputStream in = h.getInputStream(); OutputStream out = s.openWrite(Release.APK, 0, h.getContentLength())) {
                    byte[] buf = new byte[64 * 1024];
                    for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                    s.fsync(out);
                }
                Intent done = new Intent(c, UpdateReceiver.class);
                s.commit(PendingIntent.getBroadcast(c, id, done, PendingIntent.FLAG_UPDATE_CURRENT).getIntentSender());
                s.close();
            } catch (Exception e) {
                if (id >= 0) try { pi.abandonSession(id); } catch (Exception ignored) { }
                mark(c, "failed", "Couldn't download the update. Check the internet and try again");
            }
            if (changed != null) changed.run();
        }).start();
    }

    private static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(15000);
        h.setReadTimeout(30000);
        h.setInstanceFollowRedirects(true);
        h.setRequestProperty("Accept", "application/vnd.github+json, application/octet-stream");
        h.setRequestProperty("User-Agent", "TV-Home");
        if (h.getResponseCode() / 100 != 2) throw new Exception("HTTP " + h.getResponseCode());
        return h;
    }

    private static String get(String url) throws Exception {
        HttpURLConnection h = open(url);
        try (InputStream in = h.getInputStream()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
            return b.toString("UTF-8");
        }
    }
}
