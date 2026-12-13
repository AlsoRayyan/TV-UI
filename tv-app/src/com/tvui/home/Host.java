package com.tvui.home;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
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

    private final MainActivity act;
    private final AudioManager audio;

    Host(MainActivity act) {
        this.act = act;
        this.audio = (AudioManager) act.getSystemService(Context.AUDIO_SERVICE);
    }

    // ------------------------------------------------------------------ apps

    @JavascriptInterface
    public boolean launch(String id) {
        String[] pkgs = APPS.get(id);
        if (pkgs == null) return false;
        PackageManager pm = act.getPackageManager();
        for (String pkg : pkgs) {
            Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
            if (i == null) i = pm.getLaunchIntentForPackage(pkg);
            if (i != null) { start(i); return true; }
        }
        return false;
    }

    @JavascriptInterface
    public void youtubeSearch(String q) {
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(q)));
        PackageManager pm = act.getPackageManager();
        for (String pkg : APPS.get("youtube")) {
            if (pm.getLaunchIntentForPackage(pkg) != null || pm.getLeanbackLaunchIntentForPackage(pkg) != null) { i.setPackage(pkg); break; }
        }
        if (i.getPackage() == null) { openBrowser("youtube.com/results?search_query=" + Uri.encode(q)); return; }
        start(i);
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
        Collections.sort(match, (a, b) -> String.valueOf(a.loadLabel(act)).compareTo(String.valueOf(b.loadLabel(act))));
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

    // ------------------------------------------------------------------ settings

    /** Opens the TV's own screen for a setting named on the launcher's settings page. */
    @JavascriptInterface
    public void openSettings(String name) {
        String action = settingsAction(name == null ? "" : name.toLowerCase());
        Intent i = new Intent(action);
        if (i.resolveActivity(act.getPackageManager()) == null) i = new Intent(Settings.ACTION_SETTINGS);
        start(i);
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
