package com.tvui.home;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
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
    private boolean ready;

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
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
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
    }

    @Override
    protected void onPause() {
        web.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        web.destroy();
        super.onDestroy();
    }

    WebView web() { return web; }

    void js(String code) {
        if (!ready) return;
        web.post(() -> web.evaluateJavascript(code, null));
    }
}
