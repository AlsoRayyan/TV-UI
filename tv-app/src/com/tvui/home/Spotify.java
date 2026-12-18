package com.tvui.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.provider.Settings;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * The owner's Spotify account: sign-in (authorization code with PKCE, no
 * secret in the app), the saved tokens, and calls to the Spotify Web API.
 * The Client ID comes from res/values/spotify.xml.
 *
 * Network calls block, so call them off the UI thread.
 */
final class Spotify {

    static final String REDIRECT = "http://127.0.0.1:8888/callback";
    private static final String SCOPES = "user-read-playback-state user-modify-playback-state user-read-currently-playing "
            + "user-read-recently-played user-library-read playlist-read-private playlist-read-collaborative "
            + "user-library-modify playlist-modify-public playlist-modify-private "
            // Playing inside TV Home with Spotify's Web Playback SDK.
            + "streaming user-read-email user-read-private";
    /** Asked for later than the first release: an older sign-in lacks it and has to sign in again. */
    private static final String NEWEST_SCOPE = "playlist-modify-private";
    private static final String API = "https://api.spotify.com/v1";
    private static final String TOKEN_URL = "https://accounts.spotify.com/api/token";

    private Spotify() {}

    static String clientId(Context c) {
        int id = c.getResources().getIdentifier("spotify_client_id", "string", c.getPackageName());
        return id == 0 ? "" : c.getString(id).trim();
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("spotify", Context.MODE_PRIVATE); }

    /** "off" (no Client ID in this build), "signed_out" or "signed_in". */
    static String state(Context c) {
        if (clientId(c).isEmpty()) return "off";
        SharedPreferences p = prefs(c);
        if (p.getString("refresh", null) == null) return "signed_out";
        String granted = p.getString("scope", null);
        if (granted == null || !(" " + granted + " ").contains(" " + NEWEST_SCOPE + " ")) return "signed_out";
        return "signed_in";
    }

    /** True if the saved sign-in allows Spotify's in-app player (the "streaming" scope). */
    static boolean canStream(Context c) {
        String granted = prefs(c).getString("scope", null);
        return granted != null && (" " + granted + " ").contains(" streaming ");
    }

    static void signOut(Context c) { prefs(c).edit().clear().apply(); }

    // ------------------------------------------------------------------ sign-in

    /** The Spotify sign-in page to open; remembers the PKCE verifier for {@link #finishLogin}. */
    static String loginUrl(Context c) {
        byte[] raw = new byte[48];
        new SecureRandom().nextBytes(raw);
        String verifier = b64(raw);
        byte[] st = new byte[12];
        new SecureRandom().nextBytes(st);
        String state = b64(st);
        prefs(c).edit().putString("verifier", verifier).putString("state", state).apply();
        String challenge;
        try {
            challenge = b64(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (Exception e) { throw new RuntimeException(e); }
        return "https://accounts.spotify.com/authorize?response_type=code"
                + "&client_id=" + Uri.encode(clientId(c))
                + "&redirect_uri=" + Uri.encode(REDIRECT)
                + "&scope=" + Uri.encode(SCOPES)
                + "&code_challenge_method=S256&code_challenge=" + challenge
                + "&state=" + state + "&show_dialog=false";
    }

    /** Takes the redirect Spotify sent after sign-in. Returns null when signed in, or what went wrong. */
    static String finishLogin(Context c, String redirectUrl) {
        Uri u = Uri.parse(redirectUrl);
        String err = u.getQueryParameter("error");
        if (err != null) return "access_denied".equals(err) ? "Sign-in was cancelled" : "Spotify said: " + err;
        String code = u.getQueryParameter("code");
        if (code == null) return "Spotify didn't send a sign-in code";
        SharedPreferences p = prefs(c);
        if (!String.valueOf(p.getString("state", "")).equals(u.getQueryParameter("state"))) return "That sign-in link is old; try again";
        try {
            JSONObject t = tokenCall("grant_type=authorization_code&code=" + Uri.encode(code)
                    + "&redirect_uri=" + Uri.encode(REDIRECT)
                    + "&client_id=" + Uri.encode(clientId(c))
                    + "&code_verifier=" + Uri.encode(p.getString("verifier", "")));
            save(c, t);
            return null;
        } catch (Exception e) {
            return "Couldn't finish signing in: " + e.getMessage();
        }
    }

    private static void save(Context c, JSONObject t) throws Exception {
        SharedPreferences.Editor e = prefs(c).edit();
        e.putString("access", t.getString("access_token"));
        e.putLong("expires", System.currentTimeMillis() + t.optLong("expires_in", 3600) * 1000L - 60000L);
        if (t.has("refresh_token")) e.putString("refresh", t.getString("refresh_token"));
        if (t.has("scope")) e.putString("scope", t.getString("scope"));
        e.remove("verifier").remove("state");
        e.apply();
    }

    private static JSONObject tokenCall(String form) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(TOKEN_URL).openConnection();
        h.setConnectTimeout(10000);
        h.setReadTimeout(15000);
        h.setRequestMethod("POST");
        h.setDoOutput(true);
        h.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        try (OutputStream o = h.getOutputStream()) { o.write(form.getBytes(StandardCharsets.UTF_8)); }
        int code = h.getResponseCode();
        String body = read(code >= 400 ? h.getErrorStream() : h.getInputStream());
        if (code >= 400) throw new Exception(code + " " + body);
        return new JSONObject(body);
    }

    /** A valid access token, refreshed if needed, or null when not signed in or offline. */
    static synchronized String token(Context c, boolean force) {
        SharedPreferences p = prefs(c);
        String refresh = p.getString("refresh", null);
        if (refresh == null) return null;
        if (!force && p.getString("access", null) != null && System.currentTimeMillis() < p.getLong("expires", 0)) return p.getString("access", null);
        try {
            save(c, tokenCall("grant_type=refresh_token&refresh_token=" + Uri.encode(refresh) + "&client_id=" + Uri.encode(clientId(c))));
            return p.getString("access", null);
        } catch (Exception e) {
            // A refused refresh token means the owner removed access: sign out so the launcher asks again.
            if (e.getMessage() != null && e.getMessage().startsWith("400") && e.getMessage().contains("invalid_grant")) signOut(c);
            return null;
        }
    }

    // ------------------------------------------------------------------ Web API

    /** One Web API call. Returns {status, body}; status 0 means no network or not signed in. */
    static Object[] call(Context c, String method, String path, String body) {
        String tok = token(c, false);
        if (tok == null) return new Object[] {0, "{\"error\":\"not signed in\"}"};
        Object[] r = raw(tok, method, path, body);
        if ((int) r[0] == 401) {
            tok = token(c, true);
            if (tok == null) return new Object[] {401, r[1]};
            r = raw(tok, method, path, body);
        }
        return r;
    }

    private static Object[] raw(String tok, String method, String path, String body) {
        try {
            HttpURLConnection h = (HttpURLConnection) new URL(path.startsWith("https://") ? path : API + path).openConnection();
            h.setConnectTimeout(10000);
            h.setReadTimeout(15000);
            h.setRequestMethod(method);
            h.setRequestProperty("Authorization", "Bearer " + tok);
            if (!"GET".equals(method)) {
                byte[] b = (body == null ? "" : body).getBytes(StandardCharsets.UTF_8);
                h.setDoOutput(true);
                h.setRequestProperty("Content-Type", "application/json");
                h.setFixedLengthStreamingMode(b.length);
                try (OutputStream o = h.getOutputStream()) { o.write(b); }
            }
            int code = h.getResponseCode();
            InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
            return new Object[] {code, in == null ? "" : read(in)};
        } catch (Exception e) {
            return new Object[] {0, "{\"error\":" + JSONObject.quote(String.valueOf(e.getMessage())) + "}"};
        }
    }

    // ------------------------------------------------------------------ devices

    /**
     * The Spotify Connect device to play on: this TV's Spotify app when it is
     * listed, otherwise whatever is playing now. Null when no device is listed.
     */
    static String pickDevice(Context c) {
        Object[] r = call(c, "GET", "/me/player/devices", null);
        if ((int) r[0] != 200) return null;
        try {
            JSONArray ds = new JSONObject((String) r[1]).optJSONArray("devices");
            if (ds == null || ds.length() == 0) return null;
            String me = tvName(c).toLowerCase();
            String tv = null, active = null, any = null;
            for (int i = 0; i < ds.length(); i++) {
                JSONObject d = ds.getJSONObject(i);
                if (d.optBoolean("is_restricted") || d.isNull("id")) continue;
                String id = d.getString("id"), name = d.optString("name").toLowerCase(), type = d.optString("type");
                if (!me.isEmpty() && name.equals(me)) return id;
                if (tv == null && ("TV".equalsIgnoreCase(type) || "CastVideo".equalsIgnoreCase(type))) tv = id;
                if (d.optBoolean("is_active")) active = id;
                if (any == null) any = id;
            }
            return tv != null ? tv : active != null ? active : any;
        } catch (Exception e) { return null; }
    }

    private static String tvName(Context c) {
        try {
            String n = Settings.Global.getString(c.getContentResolver(), "device_name");
            return n == null ? "" : n;
        } catch (Exception e) { return ""; }
    }

    // ------------------------------------------------------------------ helpers

    private static String b64(byte[] b) { return Base64.encodeToString(b, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP); }

    private static String read(InputStream in) throws Exception {
        if (in == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
