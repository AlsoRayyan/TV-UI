package com.tvui.home;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Optional helper that keeps TV Home as the home screen on TVs that don't let
 * you choose one. The person switches it on in the TV's Accessibility settings.
 *
 * - The Home key opens TV Home.
 * - When the TV's own home screen comes up anyway (at power on, or if the TV
 *   handles Home before any app sees it), TV Home opens on top of it.
 *
 * It only looks at which app's screen opened, never at what is on it.
 */
public class HomeService extends AccessibilityService {

    /** The TV's own home screens: every HOME activity that isn't ours. */
    private final Set<String> otherHomes = new HashSet<>();
    private final Set<String> otherHomePkgs = new HashSet<>();
    private long lastOpen;
    private static HomeService running;

    /** True if the helper is switched on (the sleep timer needs it to turn the screen off). */
    static boolean on() { return running != null; }

    /** Turns the screen off, like the remote's power button. False if the helper is off. */
    static boolean sleepScreen() {
        HomeService s = running;
        if (s == null || android.os.Build.VERSION.SDK_INT < 28) return false;
        return s.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
    }

    /**
     * Brings TV Home to the front from behind another app. Android stops apps
     * from doing that themselves after a few seconds in the background; an
     * accessibility service may. False if the helper is off.
     */
    static boolean bringBack() {
        HomeService s = running;
        if (s == null) return false;
        Intent i = new Intent(s, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        try { s.startActivity(i); return true; } catch (Exception e) { return false; }
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        running = this;
        findOtherHomes();
        openHome(); // the service starts when the TV boots, so this covers power on
    }

    private void findOtherHomes() {
        otherHomes.clear();
        otherHomePkgs.clear();
        PackageManager pm = getPackageManager();
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        List<ResolveInfo> found = pm.queryIntentActivities(q, PackageManager.MATCH_ALL);
        if (found == null) return;
        for (ResolveInfo r : found) {
            String pkg = r.activityInfo.packageName;
            if (pkg.equals(getPackageName())) continue;
            // The "choose a home app" screen and the fallback home aren't home screens.
            if (pkg.equals("android") || pkg.equals("com.android.settings") || pkg.contains("fallbackhome")
                    || r.activityInfo.name.contains("FallbackHome") || r.activityInfo.name.contains("ResolverActivity")) continue;
            otherHomes.add(r.activityInfo.name);
            otherHomePkgs.add(pkg);
        }
    }

    @Override
    protected boolean onKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_HOME) {
            if (e.getAction() == KeyEvent.ACTION_UP) openHome();
            return true;
        }
        return false;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence pkg = e.getPackageName();
        CharSequence cls = e.getClassName();
        if (pkg == null || cls == null) return;
        // Only the home screen activity itself: the TV's settings, input menus
        // and apps that live in the same package keep working as before.
        if (otherHomePkgs.contains(pkg.toString()) && otherHomes.contains(cls.toString())) openHome();
    }

    private void openHome() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastOpen < 800) return;
        lastOpen = now;
        Intent i = new Intent(this, MainActivity.class);
        i.setAction(Intent.ACTION_MAIN);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try { startActivity(i); } catch (RuntimeException ignored) { }
    }

    @Override
    public void onInterrupt() { }

    @Override
    public boolean onUnbind(Intent intent) {
        running = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        running = null;
        super.onDestroy();
    }
}
