package com.tvui.home;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.KeyEvent;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.InputStream;

/**
 * A test: can Spotify play music inside TV Home, with no Spotify app?
 *
 * Spotify's Web Playback SDK turns a web page into a Spotify Connect speaker.
 * It needs copy protection (Widevine) in the web view, which this activity
 * allows, and a secure page address, so the test page is served from
 * https://appassets.androidplatform.net (Android's reserved name for an app's
 * own files; nothing goes to the network for it).
 *
 * Every step is shown on screen and logged under the tag "PlayerTest".
 */
public class PlayerTestActivity extends Activity {

    private static final String TAG = "PlayerTest";
    private static final String ORIGIN = "https://appassets.androidplatform.net/";
    private WebView web;
    private boolean signingIn;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        web.setBackgroundColor(Color.rgb(242, 240, 235));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        web.addJavascriptInterface(new Bridge(), "TestHost");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                String u = r.getUrl().toString();
                if (!u.startsWith(ORIGIN)) return null;
                try {
                    InputStream in = getAssets().open("player-test.html");
                    return new WebResourceResponse("text/html", "utf-8", in);
                } catch (Exception e) {
                    return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", null, null);
                }
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(PermissionRequest r) {
                // Widevine for Spotify's player; nothing else (no camera, no microphone).
                for (String res : r.getResources()) {
                    if (PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID.equals(res)) {
                        Log.i(TAG, "granting protected media (DRM) to " + r.getOrigin());
                        r.grant(new String[] {PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID});
                        return;
                    }
                }
                r.deny();
            }

            @Override
            public boolean onConsoleMessage(ConsoleMessage m) {
                Log.i(TAG, "page: " + m.message());
                return true;
            }
        });
        setContentView(web);
        web.requestFocus();
        web.loadUrl(ORIGIN + "player-test.html");
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Back from signing in again: start the test over with the new sign-in.
        if (signingIn) { signingIn = false; web.reload(); }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) finish();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override
    protected void onDestroy() {
        // Stops the player: closing the test must not leave music playing with nothing on screen.
        if (web != null) {
            web.loadUrl("about:blank");
            web.destroy();
        }
        super.onDestroy();
    }

    /** window.TestHost in the test page. */
    final class Bridge {
        /** A fresh Spotify access token, or "" when not signed in. Blocks for the network. */
        @JavascriptInterface
        public String token() {
            String t = Spotify.token(getApplicationContext(), false);
            return t == null ? "" : t;
        }

        /** "off", "signed_out", "signed_in" (no in-app player permission yet) or "ready". */
        @JavascriptInterface
        public String state() {
            String st = Spotify.state(getApplicationContext());
            if ("signed_in".equals(st) && Spotify.canStream(getApplicationContext())) return "ready";
            return st;
        }

        /** Spotify's sign-in again, asking for the in-app player permission too. */
        @JavascriptInterface
        public void signIn() {
            runOnUiThread(() -> {
                signingIn = true;
                Intent i = new Intent(PlayerTestActivity.this, BrowserActivity.class);
                i.putExtra(BrowserActivity.EXTRA_Q, Spotify.loginUrl(getApplicationContext()));
                i.putExtra(BrowserActivity.EXTRA_SPOTIFY_LOGIN, true);
                startActivity(i);
            });
        }

        @JavascriptInterface
        public String device() {
            return Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")";
        }

        @JavascriptInterface
        public void log(String s) { Log.i(TAG, s); }
    }
}
