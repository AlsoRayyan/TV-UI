package com.tvui.check;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.hardware.input.InputManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;

/**
 * TV Check: a one-screen test of what the custom launcher needs from this TV.
 * Each row shows a coloured dot (green = works, amber = needs a setting, red = blocked),
 * a short explanation and buttons that work with the remote.
 */
public class MainActivity extends Activity {

    private static final int GREEN = 0xFF2FD08A, AMBER = 0xFFF2B33D, RED = 0xFFFF5A4E;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private LinearLayout list;
    private View pill;
    private long pillEnd;
    private String overlayNote = "";
    private String overlayBlocked = "";
    private String notifBlocked = "";
    private String homeNote = "";
    private String mediaResult = "";
    private String sourceNote = "";
    private static String lastHomeOpen = "";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF0D0D11);
        scroll.setFillViewport(true);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(56), dp(32), dp(56), dp(40));
        scroll.addView(list, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);
        noteHome(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        noteHome(intent);
    }

    /** Remembers when the TV's own Home handling opened TV Check. */
    private void noteHome(Intent i) {
        if (i == null) return;
        String t = new java.text.SimpleDateFormat("HH:mm:ss", Locale.US).format(new java.util.Date());
        if (i.getBooleanExtra("from_catcher", false)) lastHomeOpen = t + " (by the Home-button helper)";
        else if (i.hasCategory(Intent.CATEGORY_HOME)) lastHomeOpen = t + " (by the TV's Home button)";
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    @Override
    protected void onDestroy() {
        removePill();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- screen

    private void render() {
        View focused = getCurrentFocus();
        Object focusTag = focused != null ? focused.getTag() : null;
        list.removeAllViews();

        TextView title = text("TV Check", 34, Color.WHITE, true);
        list.addView(title);
        TextView sub = text("Tests what the new home screen needs from this TV. "
                + "When you're done, take a photo of this screen and send it to Claude.", 17, 0xFFB5B5C0, false);
        sub.setPadding(0, dp(6), 0, dp(18));
        list.addView(sub);

        addTvInfo();
        addOverlayCheck();
        addMediaCheck();
        addHomeCheck();
        addInputCheck();
        addSourceCheck();
        addButtonCheck();

        Button first = null;
        if (focusTag != null) {
            View again = list.findViewWithTag(focusTag);
            if (again != null) { again.requestFocus(); return; }
        }
        first = (Button) list.findViewWithTag("overlay-open");
        if (first != null) first.requestFocus();
    }

    private void addTvInfo() {
        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        String info = Build.MANUFACTURER + " " + Build.MODEL
                + "  ·  Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
                + "\nMemory " + String.format(Locale.US, "%.1f GB", mi.totalMem / 1073741824.0)
                + (am.isLowRamDevice() ? " (marked low-memory)" : "")
                + "  ·  Screen " + dm.widthPixels + "×" + dm.heightPixels;
        row(GREEN, "1. This TV", info);
    }

    private void addOverlayCheck() {
        boolean ok = Settings.canDrawOverlays(this);
        String body;
        int color;
        if (ok) {
            color = GREEN;
            body = "Allowed. Press \"Show test pill\", then press Home and play something in Spotify. "
                    + "For 3 minutes the pill shows what is playing, live, over other apps.";
        } else if (!overlayBlocked.isEmpty()) {
            color = RED;
            body = overlayBlocked;
        } else {
            color = AMBER;
            body = "Not allowed yet. Press \"Open setting\", turn it on for TV Check, then press Back.";
        }
        if (!overlayNote.isEmpty()) body += "\n" + overlayNote;
        LinearLayout r = row(color, "2. Display over other apps (for the now-playing pill)", body);
        LinearLayout buttons = buttonRow(r);
        buttons.addView(button("Open setting", "overlay-open", v -> openOverlaySetting()));
        if (ok) buttons.addView(button(pill == null ? "Show test pill" : "Hide test pill", "overlay-test", v -> togglePill()));
    }

    private void addMediaCheck() {
        boolean ok = listenerEnabled();
        String body;
        int color;
        if (ok) {
            color = GREEN;
            body = "Allowed. Play something in YouTube or another app, come back here and press \"Check now\".";
        } else if (!notifBlocked.isEmpty()) {
            color = RED;
            body = notifBlocked;
        } else {
            color = AMBER;
            body = "Not allowed yet. Press \"Open setting\", turn on TV Check, then press Back.";
        }
        if (!mediaResult.isEmpty()) body += "\n" + mediaResult;
        LinearLayout r = row(color, "3. See what's playing (notification access)", body);
        LinearLayout buttons = buttonRow(r);
        buttons.addView(button("Open setting", "notif-open", v -> openListenerSetting()));
        if (ok) buttons.addView(button("Check now", "media-check", v -> { mediaResult = readMedia(); render(); }));
    }

    private void addHomeCheck() {
        PackageManager pm = getPackageManager();
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        List<ResolveInfo> homes = pm.queryIntentActivities(home, 0);
        ResolveInfo def = pm.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
        StringBuilder sb = new StringBuilder();
        sb.append("Home screens installed: ");
        for (int i = 0; i < homes.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(homes.get(i).loadLabel(pm)).append(" (").append(homes.get(i).activityInfo.packageName).append(")");
        }
        String defPkg = def != null && def.activityInfo != null ? def.activityInfo.packageName : "";
        sb.append("\nCurrent default: ").append(defPkg.isEmpty() || "android".equals(defPkg) ? "none set (the TV asks)" : defPkg);
        boolean offering = aliasEnabled();
        boolean isDefault = getPackageName().equals(defPkg);
        int color;
        if (isDefault) {
            color = GREEN;
            sb.append("\nTV Check is now the home screen: the TV lets you change it. Press \"Stop offering\" to go back.");
        } else if (offering) {
            color = AMBER;
            sb.append("\nNow press Home on the remote. If the TV asks which home screen to use, choose TV Check and \"Just once\". "
                    + "If Whale opens without asking, try \"Open home setting\".");
        } else {
            color = AMBER;
            sb.append("\nPress \"Offer as home screen\" to see whether the TV lets you pick a different one.");
        }
        sb.append("\nLast opened by Home: ").append(lastHomeOpen.isEmpty() ? "never (since TV Check started)" : lastHomeOpen);
        if (!homeNote.isEmpty()) sb.append("\n").append(homeNote);
        LinearLayout r = row(color, "4. Replace the home screen", sb.toString());
        LinearLayout buttons = buttonRow(r);
        buttons.addView(button(offering ? "Stop offering" : "Offer as home screen", "home-offer", v -> { setAlias(!aliasEnabled()); render(); }));
        buttons.addView(button("Open home setting", "home-setting", v -> openHomeSetting()));
    }

    private void addInputCheck() {
        int keyboards = 0, mice = 0;
        StringBuilder names = new StringBuilder();
        InputManager im = (InputManager) getSystemService(Context.INPUT_SERVICE);
        for (int id : im.getInputDeviceIds()) {
            InputDevice d = im.getInputDevice(id);
            if (d == null || d.isVirtual()) continue;
            boolean kb = d.getKeyboardType() == InputDevice.KEYBOARD_TYPE_ALPHABETIC;
            boolean mouse = (d.getSources() & InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE;
            if (kb) keyboards++;
            if (mouse) mice++;
            if (names.length() > 0) names.append(", ");
            names.append(d.getName());
        }
        String body = "Keyboards: " + keyboards + "  ·  Mice: " + mice
                + "\nConnected: " + (names.length() == 0 ? "none" : names)
                + "\nPlug a USB keyboard or mouse in (or pair one over Bluetooth) and press \"Refresh\".";
        LinearLayout r = row(keyboards + mice > 0 ? GREEN : AMBER, "5. Keyboard and mouse", body);
        buttonRow(r).addView(button("Refresh", "input-refresh", v -> render()));
    }

    private void addSourceCheck() {
        TvInputManager tim = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
        if (tim == null) {
            row(RED, "6. Switch inputs (HDMI, AV, Live TV)", "Blocked: this TV doesn't share its inputs with other apps.");
            return;
        }
        List<TvInputInfo> inputs = tim.getTvInputList();
        StringBuilder sb = new StringBuilder();
        int passthrough = 0;
        for (TvInputInfo in : inputs) {
            if (sb.length() > 0) sb.append("\n");
            sb.append("\u2022 ").append(inputLabel(in)).append("  \u00B7  ").append(typeName(in.getType()));
            int st = tim.getInputState(in.getId());
            if (in.isPassthroughInput()) {
                passthrough++;
                sb.append(st == TvInputManager.INPUT_STATE_DISCONNECTED ? "  \u00B7  nothing plugged in" : "  \u00B7  connected");
            }
        }
        if (inputs.isEmpty()) sb.append("No inputs found.");
        String body = "Inputs this TV reports:\n" + sb
                + "\nPress a \"Switch\" button. If the TV changes to that input, the launcher can switch inputs. Press Home to come back.";
        if (!sourceNote.isEmpty()) body += "\n" + sourceNote;
        LinearLayout r = row(passthrough > 0 ? GREEN : AMBER, "6. Switch inputs (HDMI, AV, Live TV)", body);
        LinearLayout buttons = buttonRow(r);
        int shown = 0;
        for (TvInputInfo in : inputs) {
            if (shown >= 5) break;
            final TvInputInfo target = in;
            buttons.addView(button("Switch: " + inputLabel(in), "src-" + in.getId(), v -> switchTo(target)));
            shown++;
        }
    }

    private void addButtonCheck() {
        String flat = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        boolean on = flat != null && flat.contains(new ComponentName(this, HomeCatcher.class).flattenToString());
        boolean catching = HomeCatcher.catching(this);
        StringBuilder sb = new StringBuilder();
        int color;
        if (!on) {
            color = AMBER;
            sb.append("Helper is off. Press \"Open setting\", choose \"TV Check Home button\" and turn it on, then press Back.");
        } else {
            color = GREEN;
            sb.append("Helper is on. Press a few remote buttons, including Home, then come back and press \"Refresh\".");
            sb.append("\nCatch the Home button: ").append(catching ? "ON (Home should open TV Check)" : "off");
        }
        String log = HomeCatcher.recent();
        sb.append("\nRecent buttons and screens (newest first):").append(log.isEmpty() ? "\n   nothing yet" : "\n" + log);
        LinearLayout r = row(color, "7. Remote buttons and the Home button", sb.toString());
        LinearLayout buttons = buttonRow(r);
        buttons.addView(button("Open setting", "a11y-open", v -> {
            if (!tryStart(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))) { homeNote = "No accessibility settings screen on this TV."; render(); }
        }));
        if (on) {
            buttons.addView(button(catching ? "Stop catching Home" : "Catch the Home button", "a11y-catch", v -> {
                getSharedPreferences(HomeCatcher.PREFS, MODE_PRIVATE).edit().putBoolean(HomeCatcher.KEY_CATCH, !HomeCatcher.catching(this)).apply();
                render();
            }));
        }
        buttons.addView(button("Refresh", "a11y-refresh", v -> render()));
    }

    private String inputLabel(TvInputInfo in) {
        CharSequence l = in.loadLabel(this);
        return l == null ? in.getId() : l.toString();
    }

    private String typeName(int t) {
        switch (t) {
            case TvInputInfo.TYPE_HDMI: return "HDMI";
            case TvInputInfo.TYPE_COMPOSITE: return "AV";
            case TvInputInfo.TYPE_TUNER: return "TV tuner";
            case TvInputInfo.TYPE_COMPONENT: return "Component";
            case TvInputInfo.TYPE_VGA: return "VGA";
            case TvInputInfo.TYPE_SVIDEO: return "S-Video";
            case TvInputInfo.TYPE_DISPLAY_PORT: return "DisplayPort";
            default: return "other";
        }
    }

    private void switchTo(TvInputInfo in) {
        Uri uri = in.isPassthroughInput()
                ? TvContract.buildChannelUriForPassthroughInput(in.getId())
                : TvContract.buildChannelsUriForInput(in.getId());
        Intent i = new Intent(Intent.ACTION_VIEW, uri);
        ResolveInfo who = getPackageManager().resolveActivity(i, 0);
        String handler = who != null && who.activityInfo != null ? who.activityInfo.packageName : "nobody";
        boolean ok = tryStart(i);
        sourceNote = "Last try: " + inputLabel(in) + (ok ? " \u2192 sent to " + handler + "." : " \u2192 no app on this TV accepts the request.");
        if (!ok) render();
    }

    // ---------------------------------------------------------------- actions

    private void openOverlaySetting() {
        Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
        if (!tryStart(i) && !tryStart(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))) {
            overlayBlocked = "Blocked: this TV has no screen for this setting (Whale OS hides it).";
            render();
        }
    }

    private void openListenerSetting() {
        boolean opened = false;
        if (Build.VERSION.SDK_INT >= 30) {
            Intent i = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS);
            i.putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, new ComponentName(this, MediaListener.class).flattenToString());
            opened = tryStart(i);
        }
        if (!opened) opened = tryStart(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        if (!opened) {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            notifBlocked = "Blocked: this TV has no screen for this setting (Whale OS hides it)"
                    + (am.isLowRamDevice() ? ", and Android turns it off on low-memory TVs." : ".");
            render();
        }
    }

    private void openHomeSetting() {
        if (!tryStart(new Intent(Settings.ACTION_HOME_SETTINGS))) {
            homeNote = "No home-screen setting on this TV.";
            render();
        }
    }

    private boolean tryStart(Intent i) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }

    private boolean listenerEnabled() {
        String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return flat != null && flat.contains(new ComponentName(this, MediaListener.class).flattenToString());
    }

    private String readMedia() {
        try {
            MediaSessionManager msm = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);
            List<MediaController> sessions = msm.getActiveSessions(new ComponentName(this, MediaListener.class));
            if (sessions.isEmpty()) return "Result: no app is reporting anything. Start a video or song first, then check again.";
            StringBuilder sb = new StringBuilder("Result: it works. Found:");
            for (MediaController c : sessions) {
                sb.append("\n  • ").append(appName(c.getPackageName()));
                MediaMetadata md = c.getMetadata();
                if (md != null) {
                    String t = md.getString(MediaMetadata.METADATA_KEY_TITLE);
                    String a = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
                    if (t != null) sb.append(": \"").append(t).append("\"");
                    if (a != null) sb.append(" by ").append(a);
                }
                PlaybackState ps = c.getPlaybackState();
                if (ps != null) sb.append(ps.getState() == PlaybackState.STATE_PLAYING ? " (playing)" : " (paused)");
            }
            return sb.toString();
        } catch (SecurityException e) {
            return "Result: the TV refused (" + e.getMessage() + ").";
        }
    }

    private String appName(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    private boolean aliasEnabled() {
        return getPackageManager().getComponentEnabledSetting(new ComponentName(this, getPackageName() + ".HomeAlias"))
                == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
    }

    private void setAlias(boolean on) {
        getPackageManager().setComponentEnabledSetting(new ComponentName(this, getPackageName() + ".HomeAlias"),
                on ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP);
    }

    private void togglePill() {
        if (pill != null) { removePill(); render(); return; }
        try {
            WindowManager wm = (WindowManager) getApplicationContext().getSystemService(Context.WINDOW_SERVICE);
            TextView t = text("●  TV Check pill  ·  showing over other apps", 18, Color.WHITE, true);
            t.setPadding(dp(26), dp(12), dp(26), dp(12));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xF00B0B0E);
            bg.setCornerRadius(dp(30));
            bg.setStroke(dp(1), 0x33FFFFFF);
            t.setBackground(bg);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            lp.y = dp(18);
            wm.addView(t, lp);
            pill = t;
            overlayNote = "Test pill is showing for 3 minutes. Press Home, start Spotify, and watch the pill.";
            pillEnd = android.os.SystemClock.elapsedRealtime() + 180000;
            handler.post(() -> tickPill());
        } catch (RuntimeException e) {
            overlayNote = "The TV refused to show the pill (" + e.getClass().getSimpleName() + ").";
        }
        render();
    }

    /** Refreshes the test pill every second until it times out. */
    private void tickPill() {
        if (pill == null) return;
        if (android.os.SystemClock.elapsedRealtime() >= pillEnd) {
            removePill(); overlayNote = "Test pill finished."; if (hasWindowFocus()) render(); return;
        }
        ((TextView) pill).setText(liveLine());
        handler.postDelayed(() -> tickPill(), 1000);
    }

    /** One line for the test pill: what is playing right now, read live from Android's media sessions. */
    private String liveLine() {
        if (!listenerEnabled()) return "\u25CF  TV Check pill  \u00B7  turn on notification access (check 3) to see what's playing";
        try {
            MediaSessionManager msm = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);
            List<MediaController> sessions = msm.getActiveSessions(new ComponentName(this, MediaListener.class));
            MediaController pick = null;
            for (MediaController c : sessions) {
                PlaybackState ps = c.getPlaybackState();
                if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) { pick = c; break; }
                if (pick == null) pick = c;
            }
            if (pick == null) return "\u25CF  TV Check pill  \u00B7  nothing is playing";
            StringBuilder sb = new StringBuilder("\u266A  ").append(appName(pick.getPackageName()));
            MediaMetadata md = pick.getMetadata();
            if (md != null) {
                String t = md.getString(MediaMetadata.METADATA_KEY_TITLE);
                String a = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
                if (t != null) sb.append("  \u00B7  ").append(t);
                if (a != null) sb.append(" \u2014 ").append(a);
            }
            PlaybackState ps = pick.getPlaybackState();
            if (ps != null) {
                long pos = ps.getPosition();
                if (ps.getState() == PlaybackState.STATE_PLAYING && ps.getLastPositionUpdateTime() > 0) {
                    pos += (long) ((android.os.SystemClock.elapsedRealtime() - ps.getLastPositionUpdateTime()) * ps.getPlaybackSpeed());
                }
                if (pos >= 0) {
                    long sec = pos / 1000;
                    sb.append("  \u00B7  ").append(String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60));
                }
                sb.append(ps.getState() == PlaybackState.STATE_PLAYING ? "  \u00B7  playing" : "  \u00B7  paused");
            }
            return sb.toString();
        } catch (SecurityException e) {
            return "\u25CF  TV Check pill  \u00B7  the TV refused to share what's playing";
        }
    }

    private void removePill() {
        handler.removeCallbacksAndMessages(null);
        if (pill == null) return;
        try {
            ((WindowManager) getApplicationContext().getSystemService(Context.WINDOW_SERVICE)).removeView(pill);
        } catch (RuntimeException ignored) {
        }
        pill = null;
    }

    // ---------------------------------------------------------------- views

    private LinearLayout row(int dotColor, String heading, String body) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(24), dp(18), dp(24), dp(18));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF18181F);
        bg.setCornerRadius(dp(20));
        card.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(14);
        list.addView(card, lp);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(this);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(dotColor);
        dot.setBackground(d);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(14), dp(14));
        dl.rightMargin = dp(12);
        head.addView(dot, dl);
        head.addView(text(heading, 21, Color.WHITE, true));
        card.addView(head);

        TextView b = text(body, 16, 0xFFC9C9D2, false);
        b.setPadding(dp(26), dp(6), 0, 0);
        b.setLineSpacing(dp(3), 1f);
        card.addView(b);
        return card;
    }

    private LinearLayout buttonRow(LinearLayout card) {
        LinearLayout r = new LinearLayout(this);
        r.setPadding(dp(26), dp(12), 0, 0);
        card.addView(r);
        return r;
    }

    private Button button(String label, String tag, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setTag(tag);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setPadding(dp(22), 0, dp(22), 0);
        b.setMinHeight(dp(44));
        b.setMinimumHeight(dp(44));
        b.setStateListAnimator(null);
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_focused}, pill(Color.WHITE));
        sl.addState(new int[]{android.R.attr.state_pressed}, pill(Color.WHITE));
        sl.addState(new int[]{}, pill(0xFF2C2C36));
        b.setBackground(sl);
        b.setTextColor(new ColorStateList(
                new int[][]{{android.R.attr.state_focused}, {android.R.attr.state_pressed}, {}},
                new int[]{0xFF0B0B0E, 0xFF0B0B0E, Color.WHITE}));
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        lp.rightMargin = dp(12);
        b.setLayoutParams(lp);
        return b;
    }

    private Drawable pill(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(22));
        return g;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
