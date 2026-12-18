package com.tvui.home;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import java.util.ArrayList;
import org.json.JSONObject;
import android.graphics.Color;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/**
 * The home screen. Shows the launcher design (assets/index.html, built from
 * design/stage-demo.dc.html) full screen, and gives it {@link Host} as
 * window.AiwaHost so it can open apps, inputs, the browser and TV settings.
 */
public class MainActivity extends Activity {

    private WebView web;
    /** Set once the page has loaded; read from worker threads, so volatile. */
    private volatile boolean ready;
    /** Calls into the page made before it finished loading, run once it has (only touched on the UI thread). */
    private final java.util.ArrayList<String> early = new java.util.ArrayList<>();
    private static final int REQ_VOICE = 9, REQ_MIC = 8, REQ_LOCATION = 7;
    private SpeechRecognizer recognizer;
    private boolean listening;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);

        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(true);
        // One CSS pixel per screen dip, no page zoom: the page scales the
        // 1920x1080 design to the screen itself. (A wide viewport made the
        // page zoom in on screens with a pixel ratio above 1.)
        s.setLoadWithOverviewMode(false);
        s.setUseWideViewPort(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        web.setInitialScale(0);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                ready = true;
                // Answers that came back while the page was still loading (Spotify,
                // weather...) used to be dropped, which left the music screen on
                // "Loading..." for good. Run them now.
                for (String code : early) view.evaluateJavascript(code, null);
                early.clear();
                view.requestFocus(View.FOCUS_DOWN);
            }
        });
        web.addJavascriptInterface(new Host(this), "AiwaHost");
        web.setFocusable(true);
        web.setFocusableInTouchMode(true);
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Pressing Home while the home screen is open: go back to its first view.
        if (Intent.ACTION_MAIN.equals(intent.getAction())) js("window.launcherHome && window.launcherHome()");
        // For tests: "am start ... --es open music" opens the music screen.
        if ("music".equals(intent.getStringExtra("open"))) js("window.launcher && window.launcher.openMusic()");
        if ("music-demo".equals(intent.getStringExtra("open"))) js("window.launcher && window.launcher.openMusicDemo()");
        String open = intent.getStringExtra("open");
        if ("wifi".equals(open)) js("window.launcher && window.launcher.openMenu('wifi')");
        if ("voice".equals(open)) listen();
        if ("picture".equals(open)) js("window.AiwaHost.openSettings('Picture')");
        if ("sleepnow".equals(open)) SleepTimer.sleepNow(this);
        if ("playertest".equals(open)) startActivity(new Intent(this, PlayerTestActivity.class));
        if ("web".equals(open)) new Host(this).openBrowser(intent.getStringExtra("url"));
        if ("update".equals(open)) Updater.check(this, true, this::updateChanged);
        if ("update-install".equals(open)) Updater.install(this, this::updateChanged);
        if ("media".equals(open)) {
            Intent m = new Intent(this, MediaActivity.class);
            m.putExtra(MediaActivity.EXTRA_KIND, intent.getStringExtra("kind") == null ? "usb" : intent.getStringExtra("kind"));
            if (intent.getStringExtra("root") != null) m.putExtra(MediaActivity.EXTRA_ROOT, intent.getStringExtra("root"));
            startActivity(m);
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_SEARCH || k == KeyEvent.KEYCODE_VOICE_ASSIST) {
            // The remote's microphone or search button.
            if (e.getAction() == KeyEvent.ACTION_UP) listen();
            return true;
        }
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
            // Back belongs to the launcher (close a panel, leave a page). The home
            // screen itself never closes on Back.
            if (e.getAction() == KeyEvent.ACTION_UP) js("window.launcherBack && window.launcherBack()");
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        web.requestFocus();
        // Back from Spotify's sign-in, or from the Spotify app: refresh what's playing.
        js("window.spotifyChanged && window.spotifyChanged()");
        // Wi-Fi, sleep timer, weather and USB may have changed while away.
        js("window.hostResume && window.hostResume()");
        // Sites pinned or unpinned in the browser.
        js("window.pinsChanged && window.pinsChanged()");
        // A new TV Home on GitHub? (at most once a day)
        updateChanged();
        Updater.check(this, false, this::updateChanged);
        watch(true);
    }

    @Override
    protected void onPause() {
        watch(false);
        web.onPause();
        super.onPause();
    }

    // ------------------------------------------------------------------ Wi-Fi and USB changes

    private boolean watching;
    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            String a = i.getAction() == null ? "" : i.getAction();
            if (a.startsWith("android.intent.action.MEDIA_")) js("window.usbChanged && window.usbChanged()");
            else js("window.wifiChanged && window.wifiChanged()");
        }
    };
    private final ConnectivityManager.NetworkCallback netCb = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network n) { js("window.wifiChanged && window.wifiChanged()"); }
        @Override public void onLost(Network n) { js("window.wifiChanged && window.wifiChanged()"); }
    };

    private void watch(boolean on) {
        if (on == watching) return;
        watching = on;
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        try {
            if (on) {
                IntentFilter f = new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION);
                f.addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION);
                f.addAction(WifiManager.WIFI_STATE_CHANGED_ACTION);
                registerReceiver(changes, f);
                IntentFilter u = new IntentFilter(Intent.ACTION_MEDIA_MOUNTED);
                u.addAction(Intent.ACTION_MEDIA_UNMOUNTED);
                u.addAction(Intent.ACTION_MEDIA_REMOVED);
                u.addAction(Intent.ACTION_MEDIA_EJECT);
                u.addDataScheme("file");
                registerReceiver(changes, u);
                if (cm != null) cm.registerDefaultNetworkCallback(netCb);
            } else {
                unregisterReceiver(changes);
                if (cm != null) cm.unregisterNetworkCallback(netCb);
            }
        } catch (RuntimeException e) {
            // a receiver that was already (un)registered
        }
    }

    boolean canSeeWifiNames() {
        return Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean askedLocation;

    /** Android shows Wi-Fi names only to apps with the Location permission. Asks once per launch. */
    void askLocation() { askLocation(false); }

    void askLocation(boolean again) {
        if (canSeeWifiNames() || (askedLocation && !again)) return;
        askedLocation = true;
        runOnUiThread(() -> requestPermissions(new String[] {Manifest.permission.ACCESS_FINE_LOCATION}, REQ_LOCATION));
    }

    // ------------------------------------------------------------------ voice search

    /** Listens for words with the TV's voice service and hands them to the launcher's search box. */
    void listen() {
        if (listening) return;
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH);
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "Say an app, a website, a song or a search");
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        // The TV's own voice screen if it has one (it handles the microphone itself).
        try {
            if (i.resolveActivity(getPackageManager()) != null) { startActivityForResult(i, REQ_VOICE); return; }
        } catch (ActivityNotFoundException | SecurityException e) { /* try the recognizer below */ }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { voiceDone(null, "none"); return; }
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle b) { js("window.voiceState && window.voiceState('listening')"); }
                @Override public void onBeginningOfSpeech() { }
                @Override public void onRmsChanged(float v) { }
                @Override public void onBufferReceived(byte[] b) { }
                @Override public void onEndOfSpeech() { js("window.voiceState && window.voiceState('thinking')"); }
                @Override public void onError(int err) { listening = false; voiceDone(null, err == SpeechRecognizer.ERROR_NO_MATCH || err == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ? "nomatch" : "error"); }
                @Override public void onResults(Bundle b) { listening = false; ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION); voiceDone(r == null || r.isEmpty() ? null : r.get(0), "nomatch"); }
                @Override public void onPartialResults(Bundle b) { }
                @Override public void onEvent(int t, Bundle b) { }
            });
        }
        listening = true;
        recognizer.startListening(i);
    }

    private void voiceDone(String text, String err) {
        js("window.voiceResult && window.voiceResult(" + JSONObject.quote(text == null ? "" : text) + "," + JSONObject.quote(text == null ? err : "") + ")");
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != REQ_VOICE) return;
        ArrayList<String> r = data == null ? null : data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        voiceDone(result == RESULT_OK && r != null && !r.isEmpty() ? r.get(0) : null, "cancel");
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        boolean ok = res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED;
        if (code == REQ_MIC) { if (ok) listen(); else voiceDone(null, "mic"); }
        if (code == REQ_LOCATION) {
            if (ok) Wifi.scan(this);
            js("window.wifiChanged && window.wifiChanged()");
        }
    }

    @Override
    protected void onDestroy() {
        if (recognizer != null) recognizer.destroy();
        web.destroy();
        super.onDestroy();
    }

    WebView web() { return web; }

    /** Tells the launcher page that the update state changed (safe from any thread). */
    void updateChanged() { js("window.updateChanged && window.updateChanged()"); }

    /** Runs code in the page (safe from any thread). Before the page has loaded it waits, rather than being lost. */
    void js(String code) {
        web.post(() -> {
            if (ready) web.evaluateJavascript(code, null);
            else early.add(code);
        });
    }
}
