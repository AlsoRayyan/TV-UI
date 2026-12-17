package com.tvui.home;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Message;
import android.content.SharedPreferences;
import android.widget.Toast;
import android.os.SystemClock;
import android.util.Patterns;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;

/**
 * The launcher's web browser: a full-screen web page with a remote-friendly bar
 * on top (Home, back, forward, reload, address, zoom, Pointer). Pointer mode
 * shows a cursor that the arrow keys move; OK clicks where it points. Back goes
 * back a page, and from the first page returns to TV Home.
 */
public class BrowserActivity extends Activity {

    static final String EXTRA_Q = "q";
    /** Set when the page is Spotify's sign-in: its redirect back is caught here and finishes the sign-in. */
    static final String EXTRA_SPOTIFY_LOGIN = "spotify_login";
    private boolean loginDone;
    private static final int BG = 0xFF0E0E11, CHIP = 0x1FFFFFFF, INK = 0xFFF2F2F5, BLUE = 0xFF2B6CF0;

    private WebView web;
    private EditText addr;
    private Button pointerBtn, shieldBtn, pinBtn;
    private final PopupGuard guard = new PopupGuard();
    private long lastTap = -1;
    /** Ad servers, read once in the background from assets/adhosts.txt. */
    private static volatile AdHosts ads;
    /** The page's site and whether blocking is on for it (read from the network thread). */
    private volatile String pageSite;
    private volatile boolean adsOn = true;
    private final android.os.Handler linkHandler = new android.os.Handler();
    private Cursor cursor;
    private ProgressBar progress;
    private FrameLayout page;
    private View fullView;
    private WebChromeClient.CustomViewCallback fullCallback;
    private boolean pointer = true;
    private float cx = -1, cy = -1;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        float d = getResources().getDisplayMetrics().density;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        int pad = (int) (12 * d);
        bar.setPadding(pad * 2, pad, pad * 2, pad);
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (68 * d)));

        bar.addView(button("⌂  Home", v -> finish()));
        bar.addView(button("‹", v -> { if (web.canGoBack()) web.goBack(); else finish(); }));
        bar.addView(button("›", v -> { if (web.canGoForward()) web.goForward(); }));
        bar.addView(button("⟳", v -> web.reload()));

        addr = new EditText(this);
        addr.setSingleLine(true);
        addr.setTextColor(INK);
        addr.setHintTextColor(0x88F2F2F5);
        addr.setHint("Search or type a website");
        addr.setTextSize(18);
        addr.setSelectAllOnFocus(true);
        addr.setImeOptions(EditorInfo.IME_ACTION_GO);
        addr.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        addr.setPadding(pad * 2, 0, pad * 2, 0);
        addr.setBackground(chip(true));
        addr.setOnEditorActionListener((v, actionId, e) -> { go(addr.getText().toString()); return true; });
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        alp.setMargins(pad / 2, 0, pad / 2, 0);
        bar.addView(addr, alp);

        bar.addView(button("−", v -> web.zoomOut()));
        bar.addView(button("+", v -> web.zoomIn()));
        pinBtn = button("Pin", v -> togglePin());
        bar.addView(pinBtn);
        shieldBtn = button("Blocking on", v -> toggleBlocking());
        bar.addView(shieldBtn);
        pointerBtn = button("Pointer", v -> setPointer(!pointer));
        bar.addView(pointerBtn);

        page = new FrameLayout(this);
        root.addView(page, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        // New windows come to onCreateWindow, which opens only links the user chose.
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        // Ask sites for their big-screen layout rather than the phone one.
        s.setUserAgentString(s.getUserAgentString().replace("; wv", "").replace(" Mobile", ""));
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                // Ads and pop-up scripts never load: an empty answer instead.
                AdHosts list = ads;
                String host = r.getUrl().getHost();
                if (list == null || !adsOn || host == null) return null;
                if (pageSite != null && pageSite.equals(Sites.site(r.getUrl().toString()))) return null;
                if (!list.blocked(host)) return null;
                return new WebResourceResponse("text/plain", "utf-8", new java.io.ByteArrayInputStream(new byte[0]));
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String url = r.getUrl().toString();
                if (catchLogin(url)) return true;
                if (!r.isForMainFrame()) return false;
                return !allowPage(v.getUrl(), url, r.isRedirect(), r.hasGesture());
            }
            @Override public void onPageStarted(WebView v, String url, Bitmap icon) { if (catchLogin(url)) { v.stopLoading(); return; } showUrl(url); }
            @Override public void onPageFinished(WebView v, String url) { showUrl(url); }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView v, int p) {
                progress.setProgress(p);
                progress.setVisibility(p >= 100 ? View.GONE : View.VISIBLE);
            }
            @Override public void onShowCustomView(View view, CustomViewCallback cb) {
                // A video asked for full screen.
                fullView = view;
                fullCallback = cb;
                ((ViewGroup) getWindow().getDecorView()).addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
            @Override public void onHideCustomView() { leaveFullScreen(); }
            @Override public boolean onCreateWindow(WebView v, boolean dialog, boolean gesture, Message msg) {
                // Never a second window: a link the user tapped opens here, anything else is dropped.
                String link = gesture && recentTap() ? tappedLink() : null;
                long now = SystemClock.uptimeMillis();
                if (link != null && (blockingOff(v.getUrl()) || guard.allowNewWindowLink(v.getUrl(), link, now))) {
                    guard.tapped(link, now);
                    web.loadUrl(link);
                } else if (link != null) {
                    Toast.makeText(BrowserActivity.this, "Press OK again to open " + Sites.site(link), Toast.LENGTH_SHORT).show();
                } else blocked();
                return false;
            }
        });
        page.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setProgressTintList(ColorStateList.valueOf(BLUE));
        page.addView(progress, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (4 * d), Gravity.TOP));

        cursor = new Cursor(this, d);
        page.addView(cursor, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
        loadAds();
        setPointer(true);
        go(getIntent().getStringExtra(EXTRA_Q));
        web.requestFocus();
    }

    // ------------------------------------------------------------------ Spotify sign-in

    /** True if url is Spotify's redirect after sign-in: finishes the sign-in and goes back to TV Home. */
    private boolean catchLogin(String url) {
        if (url == null || !url.startsWith(Spotify.REDIRECT) || !getIntent().getBooleanExtra(EXTRA_SPOTIFY_LOGIN, false)) return false;
        if (loginDone) return true;
        loginDone = true;
        new Thread(() -> {
            String err = Spotify.finishLogin(getApplicationContext(), url);
            runOnUiThread(() -> {
                android.widget.Toast.makeText(this, err == null ? "Spotify connected" : err, android.widget.Toast.LENGTH_LONG).show();
                finish();
            });
        }).start();
        return true;
    }

    // ------------------------------------------------------------------ navigation

    private void go(String q) {
        String t = q == null ? "" : q.trim();
        String url;
        if (t.isEmpty()) url = "https://www.google.com";
        else if (t.matches("(?i)^https?://.*")) url = t;
        else if (!t.contains(" ") && (Patterns.WEB_URL.matcher(t).matches() || t.matches("^[^\\s]+\\.[a-zA-Z]{2,}(/\\S*)?$"))) url = "https://" + t;
        else url = "https://www.google.com/search?q=" + Uri.encode(t);
        guard.typed(url, SystemClock.uptimeMillis());
        web.loadUrl(url);
        hideKeyboard();
        web.requestFocus();
    }

    // ------------------------------------------------------------------ pop-up blocking

    /** True if the page may go from `from` to `to` (the rules are in PopupGuard). */
    private boolean allowPage(String from, String to, boolean redirect, boolean gesture) {
        String scheme = Uri.parse(to).getScheme();
        boolean isWeb = "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
        long now = SystemClock.uptimeMillis();
        if (isWeb && gesture && recentTap()) guard.tapped(tappedLink(), now);
        if (isWeb && (blockingOff(from) || guard.allowMain(from, to, redirect, now))) return true;
        if (isWeb && gesture && recentTap()) {
            // A button that moves to another site by script (many movie sites do this): OK again lets it go.
            if (guard.confirmMain(to, now)) return true;
            Toast.makeText(this, "Press OK again to go to " + Sites.site(to), Toast.LENGTH_SHORT).show();
            return false;
        }
        blocked(); // other schemes (intent:, market:) are app hand-offs ads use
        return false;
    }

    private boolean recentTap() { return lastTap >= 0 && SystemClock.uptimeMillis() - lastTap < 1500; }

    /** The address of the link the user just pressed OK on, or null. */
    private String tappedLink() {
        WebView.HitTestResult h = web.getHitTestResult();
        if (h == null) return null;
        int t = h.getType();
        if (t == WebView.HitTestResult.SRC_ANCHOR_TYPE) return h.getExtra();
        if (t == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
            // The extra is the image; the link's own address comes from requestFocusNodeHref.
            Message m = linkHandler.obtainMessage();
            web.requestFocusNodeHref(m);
            String href = m.getData().getString("url");
            return href != null && !href.isEmpty() ? href : h.getExtra();
        }
        return null;
    }

    private void blocked() {
        if (guard.noteDue(SystemClock.uptimeMillis())) Toast.makeText(this, "Blocked a pop-up", Toast.LENGTH_SHORT).show();
    }

    private SharedPreferences prefs() { return getSharedPreferences("browser", MODE_PRIVATE); }

    private boolean blockingOff(String url) {
        String site = Sites.site(url);
        return site != null && prefs().getBoolean("allow:" + site, false);
    }

    private void toggleBlocking() {
        String site = Sites.site(web.getUrl());
        if (site == null) return;
        boolean off = !blockingOff(web.getUrl());
        prefs().edit().putBoolean("allow:" + site, off).apply();
        showShield();
        Toast.makeText(this, off ? "Pop-ups allowed on " + site : "Pop-ups blocked on " + site, Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------------------ pins

    /** The pin for the current page's site, or null. */
    private String pinnedUrl() {
        try {
            org.json.JSONArray a = new org.json.JSONArray(Pins.json(this));
            for (int i = 0; i < a.length(); i++) {
                String u = a.getJSONObject(i).optString("url");
                if (Sites.same(u, web.getUrl())) return u;
            }
        } catch (Exception e) { /* none */ }
        return null;
    }

    private void togglePin() {
        String url = web.getUrl();
        if (Sites.site(url) == null) return;
        String pinned = pinnedUrl();
        if (pinned != null) { Pins.remove(this, pinned); Toast.makeText(this, "Removed from Home", Toast.LENGTH_SHORT).show(); }
        else { Pins.add(this, url, web.getTitle()); Toast.makeText(this, "Pinned to Home", Toast.LENGTH_SHORT).show(); }
        showPin();
    }

    private void showPin() { pinBtn.setText(pinnedUrl() != null ? "Unpin" : "Pin"); }

    private void loadAds() {
        if (ads != null) return;
        final android.content.res.AssetManager am = getAssets();
        new Thread(() -> {
            try (java.io.Reader in = new java.io.InputStreamReader(am.open("adhosts.txt"), "UTF-8")) { ads = AdHosts.parse(in); }
            catch (Exception e) { ads = AdHosts.empty(); }
        }).start();
    }

    private void showShield() {
        pageSite = Sites.site(web.getUrl());
        adsOn = !blockingOff(web.getUrl()); shieldBtn.setText(blockingOff(web.getUrl()) ? "Blocking off" : "Blocking on"); }

    private void showUrl(String url) {
        showShield();
        showPin();
        if (!addr.hasFocus()) addr.setText(url == null ? "" : url.replaceFirst("^https?://(www\\.)?", ""));
    }

    private void hideKeyboard() {
        InputMethodManager im = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(addr.getWindowToken(), 0);
    }

    private void leaveFullScreen() {
        if (fullView == null) return;
        ((ViewGroup) getWindow().getDecorView()).removeView(fullView);
        fullView = null;
        if (fullCallback != null) fullCallback.onCustomViewHidden();
        fullCallback = null;
        web.requestFocus();
    }

    // ------------------------------------------------------------------ remote keys

    private void setPointer(boolean on) {
        pointer = on;
        pointerBtn.setText(on ? "Pointer on" : "Pointer off");
        cursor.setVisibility(on && web.hasFocus() ? View.VISIBLE : View.GONE);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
            if (!down) return true;
            if (fullView != null) { leaveFullScreen(); return true; }
            if (addr.hasFocus()) { hideKeyboard(); web.requestFocus(); cursor.setVisibility(pointer ? View.VISIBLE : View.GONE); return true; }
            if (web.canGoBack()) web.goBack(); else finish();
            return true;
        }
        String video = addr.hasFocus() ? null : VideoKeys.action(k, fullView != null);
        if (video != null) {
            if (down && (e.getRepeatCount() == 0 || !video.equals("toggle"))) videoAction(video);
            return true;
        }
        boolean inPage = web.hasFocus() && fullView == null;
        if (inPage) cursor.setVisibility(pointer ? View.VISIBLE : View.GONE);
        if (pointer && inPage) {
            if (cx < 0) { cx = page.getWidth() / 2f; cy = page.getHeight() / 2f; }
            float step = Math.min(48, 10 + e.getRepeatCount() * 4) * getResources().getDisplayMetrics().density / 2f;
            switch (k) {
                case KeyEvent.KEYCODE_DPAD_LEFT: if (down) moveCursor(-step, 0); return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT: if (down) moveCursor(step, 0); return true;
                case KeyEvent.KEYCODE_DPAD_DOWN: if (down) moveCursor(0, step); return true;
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (down) {
                        if (cy <= 2 && !web.canScrollVertically(-1)) { cursor.setVisibility(View.GONE); pointerBtn.requestFocus(); }
                        else moveCursor(0, -step);
                    }
                    return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:
                    if (down && e.getRepeatCount() == 0) { lastTap = SystemClock.uptimeMillis(); tap(); } return true;
                default: break;
            }
        }
        if (inPage && down && (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER)) lastTap = SystemClock.uptimeMillis();
        if (!inPage && down && k == KeyEvent.KEYCODE_DPAD_DOWN && !addr.hasFocus()) {
            web.requestFocus();
            cursor.setVisibility(pointer ? View.VISIBLE : View.GONE);
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    // ------------------------------------------------------------------ video

    /** Plays/pauses, skips or changes the volume for the page's video. */
    private void videoAction(String act) {
        if (act.startsWith("vol")) {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null) am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,
                    act.equals("volup") ? android.media.AudioManager.ADJUST_RAISE : android.media.AudioManager.ADJUST_LOWER,
                    android.media.AudioManager.FLAG_SHOW_UI);
            return;
        }
        // The playing video (or the biggest one) in the page itself...
        String js = "(function(a){var vs=[].slice.call(document.querySelectorAll('video'));if(!vs.length)return false;"
                + "var v=vs.filter(function(x){return !x.paused;})[0]||vs.sort(function(p,q){return q.clientWidth*q.clientHeight-p.clientWidth*p.clientHeight;})[0];"
                + "if(a==='toggle'){if(v.paused)v.play();else v.pause();}else{v.currentTime=Math.max(0,v.currentTime+(a==='fwd10'?10:-10));}"
                + "return true;})('" + act + "')";
        web.evaluateJavascript(js, found -> {
            // ...else a player in a frame from another site: send it the keys web players know.
            if (!"true".equals(found)) pressKey(act.equals("toggle") ? KeyEvent.KEYCODE_SPACE
                    : act.equals("fwd10") ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT);
        });
    }

    private void pressKey(int code) {
        View target = fullView != null ? fullView : web;
        long t = SystemClock.uptimeMillis();
        target.dispatchKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0));
        target.dispatchKeyEvent(new KeyEvent(t, t + 50, KeyEvent.ACTION_UP, code, 0));
    }

    /** Moves the cursor; at the top or bottom edge the page scrolls instead. */
    private void moveCursor(float dx, float dy) {
        float w = page.getWidth(), h = page.getHeight();
        float nx = Math.max(0, Math.min(w - 2, cx + dx)), ny = cy + dy;
        if (ny < 0) { web.scrollBy(0, (int) ny * 3); ny = 0; }
        if (ny > h - 2) { web.scrollBy(0, (int) (ny - h + 2) * 3); ny = h - 2; }
        cx = nx; cy = ny;
        cursor.moveTo(cx, cy);
    }

    /** A touch at the cursor, as if the page were tapped there. */
    private void tap() {
        long t = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, cx, cy, 0);
        MotionEvent up = MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, cx, cy, 0);
        down.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        up.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        web.dispatchTouchEvent(down);
        web.dispatchTouchEvent(up);
        down.recycle();
        up.recycle();
        cursor.pulse();
    }

    // ------------------------------------------------------------------ look

    private Button button(String label, View.OnClickListener click) {
        float d = getResources().getDisplayMetrics().density;
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(17);
        b.setTextColor(new ColorStateList(new int[][] {{android.R.attr.state_focused}, {}}, new int[] {0xFF111114, INK}));
        b.setBackground(chip(false));
        b.setMinWidth((int) (56 * d));
        b.setMinimumWidth((int) (56 * d));
        b.setPadding((int) (16 * d), 0, (int) (16 * d), 0);
        b.setOnClickListener(click);
        b.setFocusable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
        lp.setMargins((int) (4 * d), 0, (int) (4 * d), 0);
        b.setLayoutParams(lp);
        return b;
    }

    private StateListDrawable chip(boolean field) {
        float r = 28 * getResources().getDisplayMetrics().density;
        GradientDrawable on = new GradientDrawable();
        on.setCornerRadius(r);
        on.setColor(field ? 0xFF2A2A31 : INK);
        on.setStroke((int) (3 * getResources().getDisplayMetrics().density), field ? BLUE : INK);
        GradientDrawable off = new GradientDrawable();
        off.setCornerRadius(r);
        off.setColor(CHIP);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[] {android.R.attr.state_focused}, on);
        s.addState(new int[] {}, off);
        return s;
    }

    @Override
    protected void onPause() { web.onPause(); super.onPause(); }

    @Override
    protected void onResume() { super.onResume(); web.onResume(); }

    @Override
    protected void onDestroy() { web.destroy(); super.onDestroy(); }

    /** The arrow cursor drawn over the page in Pointer mode. */
    static class Cursor extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path arrow = new Path();
        private float x = -1, y = -1, scale = 1f;

        Cursor(Context c, float d) {
            super(c);
            fill.setColor(Color.WHITE);
            edge.setColor(0xFF111114);
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(1.6f * d);
            edge.setStrokeJoin(Paint.Join.ROUND);
            float u = 1.6f * d;
            arrow.moveTo(0, 0);
            arrow.lineTo(14 * u, 8 * u);
            arrow.lineTo(8 * u, 9.5f * u);
            arrow.lineTo(5 * u, 16 * u);
            arrow.close();
            setFocusable(false);
            setClickable(false);
        }

        void moveTo(float nx, float ny) { x = nx; y = ny; invalidate(); }

        void pulse() {
            scale = 0.8f;
            invalidate();
            postDelayed(() -> { scale = 1f; invalidate(); }, 120);
        }

        @Override
        protected void onDraw(Canvas c) {
            if (x < 0) { x = getWidth() / 2f; y = getHeight() / 2f; }
            c.save();
            c.translate(x, y);
            c.scale(scale, scale);
            c.drawPath(arrow, fill);
            c.drawPath(arrow, edge);
            c.restore();
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) { return false; }
    }
}
