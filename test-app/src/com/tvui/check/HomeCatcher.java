package com.tvui.check;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/**
 * Accessibility helper for the Home-button test. It keeps a short log of the remote
 * buttons pressed and of which app comes to the front, so TV Check can show what the
 * Home button really does. When "Catch the Home button" is on, it opens TV Check
 * itself on Home instead of letting the TV handle it.
 */
public class HomeCatcher extends AccessibilityService {

    static final String PREFS = "tvcheck";
    static final String KEY_CATCH = "catch_home";
    private static final ArrayDeque<String> LOG = new ArrayDeque<>();
    static volatile boolean running;

    static synchronized void log(String line) {
        String t = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        LOG.addFirst(t + "  " + line);
        while (LOG.size() > 10) LOG.removeLast();
    }

    static synchronized String recent() {
        if (LOG.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (String s : LOG) {
            if (sb.length() > 0) sb.append("\n");
            sb.append("   ").append(s);
        }
        return sb.toString();
    }

    static boolean catching(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_CATCH, false);
    }

    @Override
    protected void onServiceConnected() {
        running = true;
        log("helper switched on");
    }

    @Override
    public void onDestroy() {
        running = false;
        super.onDestroy();
    }

    @Override
    protected boolean onKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        boolean home = code == KeyEvent.KEYCODE_HOME;
        if (e.getAction() == KeyEvent.ACTION_UP) {
            log("button " + KeyEvent.keyCodeToString(code) + " (" + code + ")");
        }
        if (home && catching(this)) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                Intent i = new Intent(this, MainActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                i.putExtra("from_catcher", true);
                try {
                    startActivity(i);
                    log("Home caught: opened TV Check");
                } catch (RuntimeException ex) {
                    log("Home caught, but opening TV Check failed: " + ex.getClass().getSimpleName());
                }
            }
            return true;
        }
        return false;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || event.getPackageName() == null) return;
        String pkg = event.getPackageName().toString();
        if (pkg.equals(lastPkg)) return;
        lastPkg = pkg;
        log("on screen: " + pkg);
    }

    private String lastPkg = "";

    @Override
    public void onInterrupt() {
    }
}
