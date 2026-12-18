package com.tvui.home;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;

/**
 * The launcher's sleep timer. When it runs out it pauses whatever is playing
 * (by taking the TV's audio focus) and turns the screen off through the Home
 * helper (HomeService). Without the helper it shows a black screen instead.
 * A minute before, a note warns that the TV is about to turn off.
 */
public class SleepTimer extends BroadcastReceiver {

    private static final String FIRE = "com.tvui.home.SLEEP";
    private static final String WARN = "com.tvui.home.SLEEP_WARN";

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("sleep", Context.MODE_PRIVATE); }

    /** Starts the timer for minutes, or cancels it with 0. */
    static void set(Context c, int minutes) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent fire = pi(c, FIRE), warn = pi(c, WARN);
        am.cancel(fire);
        am.cancel(warn);
        if (minutes <= 0) { prefs(c).edit().putLong("end", 0).apply(); return; }
        long ms = minutes * 60_000L;
        long end = System.currentTimeMillis() + ms;
        prefs(c).edit().putLong("end", end).apply();
        long now = SystemClock.elapsedRealtime();
        exact(am, now + ms, fire);
        if (ms > 120_000L) exact(am, now + ms - 60_000L, warn);
    }

    /** Whole minutes left (rounded up), or 0 when no timer is running. */
    static int left(Context c) {
        long end = prefs(c).getLong("end", 0);
        long d = end - System.currentTimeMillis();
        return d <= 0 ? 0 : (int) ((d + 59_999L) / 60_000L);
    }

    private static void exact(AlarmManager am, long at, PendingIntent p) {
        if (Build.VERSION.SDK_INT >= 23) am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, p);
        else am.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, p);
    }

    private static PendingIntent pi(Context c, String action) {
        Intent i = new Intent(c, SleepTimer.class).setAction(action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        return PendingIntent.getBroadcast(c, action.equals(FIRE) ? 1 : 2, i, flags);
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        if (WARN.equals(intent.getAction())) {
            Toast.makeText(c, "TV Home sleep timer: the TV turns off in 1 minute", Toast.LENGTH_LONG).show();
            return;
        }
        if (!FIRE.equals(intent.getAction())) return;
        prefs(c).edit().putLong("end", 0).apply();
        sleepNow(c.getApplicationContext());
    }

    /** Pauses what's playing and turns the screen off. */
    static void sleepNow(final Context c) {
        final AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        final AudioManager.OnAudioFocusChangeListener l = f -> { };
        if (am != null) am.requestAudioFocus(l, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
        if (!HomeService.sleepScreen()) {
            Intent i = new Intent(c, SleepActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { c.startActivity(i); } catch (RuntimeException ignored) { }
        }
        // Let apps take the sound back when the TV is turned on again.
        if (am != null) new Handler(Looper.getMainLooper()).postDelayed(() -> am.abandonAudioFocus(l), 8000);
    }
}
