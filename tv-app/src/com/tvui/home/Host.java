package com.tvui.home;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.tv.TvContract;
import android.view.inputmethod.InputMethodManager;
import android.media.AudioManager;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.json.JSONObject;

/**
 * What the launcher page can ask the TV to do, as window.AiwaHost. Methods run
 * on a WebView thread; anything that touches the screen is posted to the UI.
 */
public class Host {

    /** The design's app ids and the TV apps they open; the first one installed wins. */
    private static final Map<String, String[]> APPS = new HashMap<>();
    static {
        APPS.put("netflix", new String[] {"com.netflix.ninja", "com.netflix.mediaclient"});
        APPS.put("youtube", new String[] {"com.google.android.youtube.tv", "com.google.android.youtube.googletv", "com.google.android.youtube"});
        APPS.put("spotify", new String[] {"com.spotify.tv.android", "com.spotify.music"});
        APPS.put("disney", new String[] {"com.disney.disneyplus"});
        APPS.put("prime", new String[] {"com.amazon.amazonvideo.livingroom", "com.amazon.avod.thirdpartyclient"});
        APPS.put("plex", new String[] {"com.plexapp.android"});
        APPS.put("mubi", new String[] {"com.mubi"});
        APPS.put("dazn", new String[] {"com.dazn"});
    }

    /** App names to look for when none of the packages above is installed (TVs ship their own builds). */
    private static final Map<String, String[]> NAMES = new HashMap<>();
    static {
        NAMES.put("netflix", new String[] {"netflix"});
        NAMES.put("youtube", new String[] {"youtube"});
        NAMES.put("spotify", new String[] {"spotify"});
        NAMES.put("disney", new String[] {"disney"});
        NAMES.put("prime", new String[] {"prime video", "amazon prime"});
        NAMES.put("plex", new String[] {"plex"});
        NAMES.put("mubi", new String[] {"mubi"});
        NAMES.put("dazn", new String[] {"dazn"});
    }

    private final MainActivity act;
    private final AudioManager audio;
    private final ExecutorService net = Executors.newFixedThreadPool(3);
    /** Spotify plays: their own thread, so a long wait for the TV's Spotify never blocks the calls above. */
    private final ExecutorService play = Executors.newSingleThreadExecutor();
    private final java.util.concurrent.atomic.AtomicInteger playGen = new java.util.concurrent.atomic.AtomicInteger();

    Host(MainActivity act) {
        this.act = act;
        this.audio = (AudioManager) act.getSystemService(Context.AUDIO_SERVICE);
    }

    // ------------------------------------------------------------------ apps

    @JavascriptInterface
    public boolean launch(String id) {
        Intent i = appIntent(id);
        if (i == null) return false;
        start(i);
        return true;
    }

    /** How to open one of the design's apps on this TV, or null if it isn't installed. */
    private Intent appIntent(String id) {
        PackageManager pm = act.getPackageManager();
        String[] pkgs = APPS.get(id);
        if (pkgs != null) for (String pkg : pkgs) {
            Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
            if (i == null) i = pm.getLaunchIntentForPackage(pkg);
            if (i != null) return i;
        }
        // Not under a known package: find it by the name the TV shows for it.
        // An exact name ("YouTube") wins over a longer one ("YouTube Kids").
        String[] names = NAMES.get(id);
        if (names == null) return null;
        ResolveInfo best = null;
        int bestScore = 0;
        for (ResolveInfo r : launchables(pm)) {
            String label = String.valueOf(r.loadLabel(pm)).toLowerCase().trim();
            for (String n : names) {
                int score = label.equals(n) ? 3 : label.startsWith(n) ? 2 : label.contains(n) ? 1 : 0;
                if (label.contains("kids") || label.contains("music") && !id.equals("spotify")) score = Math.min(score, 1);
                if (score > bestScore) { best = r; bestScore = score; }
            }
        }
        if (best == null) return null;
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(isLeanback(pm, best) ? Intent.CATEGORY_LEANBACK_LAUNCHER : Intent.CATEGORY_LAUNCHER);
        i.setComponent(new ComponentName(best.activityInfo.packageName, best.activityInfo.name));
        return i;
    }

    private static List<ResolveInfo> launchables(PackageManager pm) {
        List<ResolveInfo> out = new ArrayList<>();
        for (String cat : new String[] {Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(cat);
            List<ResolveInfo> found = pm.queryIntentActivities(q, 0);
            if (found != null) out.addAll(found);
        }
        return out;
    }

    private static boolean isLeanback(PackageManager pm, ResolveInfo r) {
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER).setPackage(r.activityInfo.packageName);
        List<ResolveInfo> found = pm.queryIntentActivities(q, 0);
        return found != null && !found.isEmpty();
    }

    /** The installed package for one of the design's apps, or null. */
    private String appPackage(String id) {
        Intent i = appIntent(id);
        if (i == null) return null;
        if (i.getComponent() != null) return i.getComponent().getPackageName();
        return i.getPackage();
    }

    @JavascriptInterface
    public void youtubeSearch(String q) {
        String pkg = appPackage("youtube");
        if (pkg == null) { openBrowser("youtube.com/results?search_query=" + Uri.encode(q)); return; }
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(q)));
        i.setPackage(pkg);
        if (i.resolveActivity(act.getPackageManager()) == null) { launch("youtube"); return; }
        start(i);
    }

    /** Opens Spotify's own search for q, or just Spotify if it can't take a search. */
    @JavascriptInterface
    public void spotifySearch(String q) {
        String pkg = appPackage("spotify");
        if (pkg == null) { toast("Spotify isn't installed on this TV"); return; }
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:" + Uri.encode(q == null ? "" : q)));
        i.setPackage(pkg);
        if (i.resolveActivity(act.getPackageManager()) == null) { launch("spotify"); return; }
        start(i);
    }

    // ------------------------------------------------------------------ Spotify account

    /** "off" (this build has no Spotify Client ID), "signed_out" or "signed_in". */
    @JavascriptInterface
    public String spotifyState() { return Spotify.state(act); }

    /** Opens Spotify's sign-in page; the launcher hears window.spotifyChanged() when it's done. */
    @JavascriptInterface
    public void spotifyLogin() {
        if (Spotify.clientId(act).isEmpty()) { toast("This build has no Spotify Client ID"); return; }
        Intent i = new Intent(act, BrowserActivity.class);
        i.putExtra(BrowserActivity.EXTRA_Q, Spotify.loginUrl(act));
        i.putExtra(BrowserActivity.EXTRA_SPOTIFY_LOGIN, true);
        start(i);
    }

    /** Opens the test of Spotify's in-app player (PlayerTestActivity). */
    @JavascriptInterface
    public void playerTest() { start(new Intent(act, PlayerTestActivity.class)); }

    /** TV Home's own updates: {current, available, state, error}. */
    @JavascriptInterface
    public String updateState() { return Updater.state(act); }

    /** Looks for a new version now instead of waiting for the daily check. */
    @JavascriptInterface
    public void updateCheck() { Updater.check(act, true, act::updateChanged); }

    /** Downloads the new version and opens Android's "Install?" screen. */
    @JavascriptInterface
    public void updateInstall() { act.runOnUiThread(() -> Updater.install(act, act::updateChanged)); }

    /** Opens the "Install unknown apps" switch for TV Home. */
    @JavascriptInterface
    public void updateAllow() { act.runOnUiThread(() -> Updater.allow(act)); }

    /** Websites pinned to Home from the browser: [{"url","title"}]. */
    @JavascriptInterface
    public String pins() { return Pins.json(act); }

    @JavascriptInterface
    public void spotifyLogout() { Spotify.signOut(act); act.js("window.spotifyChanged && window.spotifyChanged()"); }

    /**
     * A Spotify Web API call, answered later with window.spotifyResult(id, status, body).
     * Status 0 means offline or not signed in.
     */
    @JavascriptInterface
    public void spotifyApi(final int id, final String method, final String path, final String body) {
        net.execute(() -> {
            Object[] r = Spotify.call(act, method == null ? "GET" : method, path, body);
            answer(id, (int) r[0], (String) r[1]);
        });
    }

    /**
     * Plays on this TV: body is the JSON for Spotify's "start playback" call.
     * If the TV's Spotify app isn't showing up as a device, opens it so it
     * does, starts playback there, then comes back to TV Home.
     *
     * Plays run on their own thread, one at a time, so waiting for Spotify
     * never holds up the music screen's other calls. A newer press takes over
     * from an older one, which is answered with status -1. Waiting gives up
     * after about 12 seconds (status 404: Spotify on the TV isn't ready, most
     * likely signed out).
     */
    @JavascriptInterface
    public void spotifyPlay(final int id, final String body) {
        final int mine = playGen.incrementAndGet();
        play.execute(() -> {
            if (mine != playGen.get()) { answer(id, -1, ""); return; }
            boolean opened = false;
            String dev = Spotify.pickDevice(act);
            if (dev == null) {
                opened = wakeSpotify();
                dev = waitForDevice(mine);
                if (opened) comeBack();
            }
            if (mine != playGen.get()) { answer(id, -1, ""); return; }
            if (dev == null) { answer(id, 404, "{\"error\":\"no device\"}"); return; }
            Object[] r = Spotify.call(act, "PUT", "/me/player/play?device_id=" + dev, body);
            if ((int) r[0] == 404 && !opened) {
                // The device was listed but has gone to sleep: wake the app and try again.
                opened = wakeSpotify();
                dev = waitForDevice(mine);
                if (opened) comeBack();
                if (mine != playGen.get()) { answer(id, -1, ""); return; }
                if (dev != null) r = Spotify.call(act, "PUT", "/me/player/play?device_id=" + dev, body);
            }
            answer(id, (int) r[0], (String) r[1]);
        });
    }

    /**
     * Lyrics for a song from LRCLIB (lrclib.net, free, no key), answered later
     * with window.lyricsResult(id, status, body). Body is LRCLIB's JSON
     * (syncedLyrics has "[mm:ss.xx] line" rows). Status 0 means offline.
     */
    @JavascriptInterface
    public void lyrics(final int id, final String track, final String artist, final String album, final int seconds) {
        net.execute(() -> {
            int status = 0;
            String body = "";
            try {
                String url = "https://lrclib.net/api/get?track_name=" + android.net.Uri.encode(track == null ? "" : track)
                        + "&artist_name=" + android.net.Uri.encode(artist == null ? "" : artist)
                        + (album == null || album.isEmpty() ? "" : "&album_name=" + android.net.Uri.encode(album))
                        + (seconds > 0 ? "&duration=" + seconds : "");
                java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                h.setConnectTimeout(10000);
                h.setReadTimeout(15000);
                h.setRequestProperty("User-Agent", "TV Home (Android TV launcher)");
                status = h.getResponseCode();
                java.io.InputStream in = status >= 400 ? h.getErrorStream() : h.getInputStream();
                if (in != null) {
                    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    in.close();
                    body = new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
                }
            } catch (Exception e) {
                status = 0;
            }
            act.js("window.lyricsResult && window.lyricsResult(" + id + "," + status + "," + JSONObject.quote(body) + ")");
        });
    }

    private boolean wakeSpotify() {
        Intent i = appIntent("spotify");
        if (i == null) return false;
        start(i);
        return true;
    }

    /** Up to about 12 seconds for the TV's Spotify to show up; stops early if a newer press came in. */
    private String waitForDevice(int mine) {
        for (int k = 0; k < 16; k++) {
            sleep(k < 8 ? 600 : 900);
            if (mine != playGen.get()) return null;
            String d = Spotify.pickDevice(act);
            if (d != null) return d;
        }
        return null;
    }

    /** Back to TV Home, with Spotify left running behind it. */
    private void comeBack() {
        sleep(700);
        if (HomeService.bringBack()) return;
        Intent i = new Intent(act, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        act.runOnUiThread(() -> { try { act.startActivity(i); } catch (Exception e) { /* stay in Spotify */ } });
    }

    private void answer(int id, int status, String body) {
        act.js("window.spotifyResult && window.spotifyResult(" + id + "," + status + "," + JSONObject.quote(body == null ? "" : body) + ")");
    }

    private static void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }

    /** Opens the TV's keyboard for the text box that has focus. */
    @JavascriptInterface
    public void showKeyboard() {
        act.runOnUiThread(() -> {
            InputMethodManager imm = (InputMethodManager) act.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(act.web(), InputMethodManager.SHOW_IMPLICIT);
        });
    }

    // ------------------------------------------------------------------ browser

    @JavascriptInterface
    public void openBrowser(String q) {
        Intent i = new Intent(act, BrowserActivity.class);
        i.putExtra(BrowserActivity.EXTRA_Q, q == null ? "" : q);
        start(i);
    }

    // ------------------------------------------------------------------ inputs

    /** Shows hdmi1, hdmi2, hdmi3, av or livetv full screen. False if the TV has no such input. */
    @JavascriptInterface
    public boolean showInput(String id) {
        TvInputInfo in = findInput(id);
        if (in == null) return false;
        // Ask the TV's own player to switch, like its own input menu does. Its
        // player knows the vendor's tricks for HDMI that an app's TvView may not.
        if (in.getType() != TvInputInfo.TYPE_TUNER) {
            Intent sys = new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(in.getId()));
            if (sys.resolveActivity(act.getPackageManager()) != null) { start(sys); return true; }
        }
        Intent i = new Intent(act, InputActivity.class);
        i.putExtra(InputActivity.EXTRA_INPUT, in.getId());
        i.putExtra(InputActivity.EXTRA_LABEL, String.valueOf(in.loadLabel(act)));
        i.putExtra("tuner", in.getType() == TvInputInfo.TYPE_TUNER);
        start(i);
        return true;
    }

    private TvInputInfo findInput(String id) {
        TvInputManager tim = (TvInputManager) act.getSystemService(Context.TV_INPUT_SERVICE);
        if (tim == null) return null;
        List<TvInputInfo> all = tim.getTvInputList();
        if (all == null) return null;
        int type;
        int nth = 0;
        if (id.startsWith("hdmi")) { type = TvInputInfo.TYPE_HDMI; nth = Math.max(0, parseInt(id.substring(4)) - 1); }
        else if (id.equals("av")) type = TvInputInfo.TYPE_COMPOSITE;
        else if (id.equals("livetv")) type = TvInputInfo.TYPE_TUNER;
        else return null;
        List<TvInputInfo> match = new ArrayList<>();
        boolean passthrough = type != TvInputInfo.TYPE_TUNER; // HDMI and AV pass a picture through; the tuner doesn't
        for (TvInputInfo in : all) if (in.getType() == type && in.isPassthroughInput() == passthrough) match.add(in);
        if (match.isEmpty()) for (TvInputInfo in : all) if (in.getType() == type) match.add(in);
        // An input the TV names "HDMI 1" (or "HDMI1") is HDMI 1, whatever order the list is in.
        if (id.startsWith("hdmi")) {
            String want = "hdmi" + (nth + 1);
            for (TvInputInfo in : match) {
                String label = String.valueOf(in.loadLabel(act)).toLowerCase().replace(" ", "");
                if (label.contains(want) && !label.contains(want + "0")) return in;
            }
        }
        // Otherwise go by the TV's own order of ports (the end of each input's id, such as HW5).
        Collections.sort(match, (a, b) -> String.valueOf(a.getId()).compareTo(String.valueOf(b.getId())));
        return nth < match.size() ? match.get(nth) : null;
    }

    private static int parseInt(String s) {
        try { return Integer.parseInt(s); } catch (NumberFormatException e) { return 1; }
    }

    // ------------------------------------------------------------------ volume

    /** The TV volume as 0 to 100, or -1 if it can't be read. */
    @JavascriptInterface
    public int getVolume() {
        if (audio == null) return -1;
        int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        return max <= 0 ? -1 : Math.round(audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / max);
    }

    @JavascriptInterface
    public boolean isMuted() {
        return audio != null && android.os.Build.VERSION.SDK_INT >= 23 && audio.isStreamMute(AudioManager.STREAM_MUSIC);
    }

    @JavascriptInterface
    public void setVolume(int pct, boolean muted) {
        if (audio == null) return;
        try {
            int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int idx = Math.round(Math.max(0, Math.min(100, pct)) * max / 100f);
            if (audio.getStreamVolume(AudioManager.STREAM_MUSIC) != idx) audio.setStreamVolume(AudioManager.STREAM_MUSIC, idx, 0);
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, muted ? AudioManager.ADJUST_MUTE : AudioManager.ADJUST_UNMUTE, 0);
        } catch (SecurityException e) {
            // Some TVs block apps from changing volume (for example in Do Not Disturb).
        }
    }

    // ------------------------------------------------------------------ Wi-Fi

    /** The connection and the networks around, as JSON (see Wifi.state). */
    @JavascriptInterface
    public String wifiState() { return Wifi.state(act, act.canSeeWifiNames()); }

    /** Looks for networks; the launcher hears window.wifiChanged() when results come in. */
    @JavascriptInterface
    public void wifiScan() {
        if (!act.canSeeWifiNames()) { act.askLocation(); return; }
        Wifi.scan(act);
    }

    /** Asks for the Location permission again (the "Show network names" row). */
    @JavascriptInterface
    public void wifiAllow() { act.askLocation(true); }

    /**
     * Joins a network; answers window.wifiResult(code, ssid) with "ok",
     * "password" (wouldn't connect, likely a wrong password), "failed", or
     * "settings" (Android wouldn't let an app do it: the TV's Wi-Fi settings open).
     */
    @JavascriptInterface
    public void wifiJoin(final String ssid, final String password, final boolean lock) {
        net.execute(() -> {
            String r = Wifi.join(act, ssid, password, lock);
            if (r.equals("settings")) openSettings("Wi-Fi");
            act.js("window.wifiResult && window.wifiResult(" + JSONObject.quote(r) + "," + JSONObject.quote(ssid == null ? "" : ssid) + ")");
            act.js("window.wifiChanged && window.wifiChanged()");
        });
    }

    // ------------------------------------------------------------------ voice

    /** Listens with the remote's microphone; the words come back as window.voiceResult(text, error). */
    @JavascriptInterface
    public void voiceSearch() { act.runOnUiThread(act::listen); }

    // ------------------------------------------------------------------ sleep timer

    /** Starts the sleep timer (0 cancels). False if the Home helper is off, so it can only darken the screen. */
    @JavascriptInterface
    public boolean sleepSet(int minutes) {
        SleepTimer.set(act, minutes);
        return HomeService.on();
    }

    /** Minutes left on the sleep timer, 0 if it isn't running. */
    @JavascriptInterface
    public int sleepLeft() { return SleepTimer.left(act); }

    @JavascriptInterface
    public boolean helperOn() { return HomeService.on(); }

    // ------------------------------------------------------------------ weather

    /** The last weather reading as JSON, "" if none yet. Fetches a new one when it's old (window.weatherChanged()). */
    @JavascriptInterface
    public String weather() {
        if (Weather.stale(act) && !weatherBusy) {
            weatherBusy = true;
            net.execute(() -> {
                boolean changed = Weather.refresh(act);
                weatherBusy = false;
                if (changed) act.js("window.weatherChanged && window.weatherChanged()");
            });
        }
        return Weather.cached(act);
    }

    private volatile boolean weatherBusy;

    // ------------------------------------------------------------------ USB

    /** {drives: [names]}: the USB drives plugged in now. */
    @JavascriptInterface
    public String usbInfo() {
        org.json.JSONArray a = new org.json.JSONArray();
        for (java.io.File f : MediaActivity.drives(act)) a.put(MediaActivity.driveName(act, f));
        try { return new JSONObject().put("drives", a).toString(); } catch (org.json.JSONException e) { return "{\"drives\":[]}"; }
    }

    /** Opens the USB drive (usb) or every video, photo or song on the drives (videos, photos, music). */
    @JavascriptInterface
    public void openMedia(String kind) {
        Intent i = new Intent(act, MediaActivity.class);
        i.putExtra(MediaActivity.EXTRA_KIND, kind == null ? "usb" : kind);
        start(i);
    }

    // ------------------------------------------------------------------ settings

    /** Opens the TV's own screen for a setting named on the launcher's settings page. */
    @JavascriptInterface
    public void openSettings(String name) {
        String n = name == null ? "" : name.toLowerCase();
        if (n.contains("picture")) {
            // Android has no standard picture-mode screen: look for the TV maker's own.
            Intent v = vendorScreen("picture");
            if (v != null) { start(v); return; }
        }
        String action = settingsAction(n);
        Intent i = new Intent(action);
        if (i.resolveActivity(act.getPackageManager()) == null) i = new Intent(Settings.ACTION_SETTINGS);
        start(i);
    }

    /** An exported screen of the TV's own settings apps whose name contains word (such as PictureSettingsActivity). */
    private Intent vendorScreen(String word) {
        PackageManager pm = act.getPackageManager();
        ComponentName best = null;
        int bestScore = 0;
        for (android.content.pm.PackageInfo p : pm.getInstalledPackages(PackageManager.GET_ACTIVITIES)) {
            String pkg = p.packageName.toLowerCase();
            if (p.activities == null || pkg.equals(act.getPackageName())) continue;
            if (!(pkg.contains("setting") || pkg.contains("tv") || pkg.contains("mediatek") || pkg.contains("whale") || pkg.contains("menu"))) continue;
            for (android.content.pm.ActivityInfo a : p.activities) {
                if (!a.exported || !a.enabled) continue;
                String cls = a.name.substring(a.name.lastIndexOf('.') + 1).toLowerCase();
                if (!cls.contains(word) || cls.contains("inpicture") || cls.contains("pip")) continue;
                int score = 1 + (cls.contains("setting") ? 2 : 0) + (cls.contains("mode") ? 1 : 0) + (pkg.contains("setting") ? 1 : 0);
                if (score > bestScore) { bestScore = score; best = new ComponentName(p.packageName, a.name); }
            }
        }
        if (best == null) return null;
        return new Intent().setComponent(best);
    }

    private static String settingsAction(String n) {
        if (n.contains("wi-fi") || n.contains("wifi")) return Settings.ACTION_WIFI_SETTINGS;
        if (n.contains("ethernet") || n.contains("network")) return Settings.ACTION_WIRELESS_SETTINGS;
        if (n.contains("bluetooth") || n.contains("remote") || n.contains("speaker")) return Settings.ACTION_BLUETOOTH_SETTINGS;
        if (n.contains("cast") || n.contains("mirroring")) return Settings.ACTION_CAST_SETTINGS;
        if (n.contains("date") || n.contains("time")) return Settings.ACTION_DATE_SETTINGS;
        if (n.contains("language") || n.contains("keyboard")) return Settings.ACTION_LOCALE_SETTINGS;
        if (n.contains("accessib") || n.contains("subtitle")) return Settings.ACTION_ACCESSIBILITY_SETTINGS;
        if (n.contains("caption")) return Settings.ACTION_CAPTIONING_SETTINGS;
        if (n.contains("home screen")) return Settings.ACTION_HOME_SETTINGS;
        if (n.contains("permission") || n.contains("manage apps") || n.contains("app store")) return Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS;
        if (n.contains("about") || n.contains("update") || n.contains("storage")) return Settings.ACTION_DEVICE_INFO_SETTINGS;
        if (n.contains("location")) return Settings.ACTION_LOCATION_SOURCE_SETTINGS;
        if (n.contains("privacy") || n.contains("ads") || n.contains("diagnostic") || n.contains("voice")) return Settings.ACTION_PRIVACY_SETTINGS;
        if (n.contains("sound") || n.contains("audio") || n.contains("dolby") || n.contains("equal") || n.contains("lip")) return Settings.ACTION_SOUND_SETTINGS;
        if (n.contains("picture") || n.contains("backlight") || n.contains("brightness") || n.contains("colour")
                || n.contains("hdr") || n.contains("motion") || n.contains("aspect") || n.contains("screen saver")) return Settings.ACTION_DISPLAY_SETTINGS;
        return Settings.ACTION_SETTINGS;
    }

    // ------------------------------------------------------------------ helpers

    @JavascriptInterface
    public void toast(String text) {
        act.runOnUiThread(() -> Toast.makeText(act, text, Toast.LENGTH_SHORT).show());
    }

    private void start(Intent i) {
        act.runOnUiThread(() -> {
            try {
                if (!(i.getComponent() != null && act.getPackageName().equals(i.getComponent().getPackageName()))) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                act.startActivity(i);
            } catch (ActivityNotFoundException | SecurityException e) {
                Toast.makeText(act, "The TV couldn't open that", Toast.LENGTH_SHORT).show();
            }
        });
    }
}
