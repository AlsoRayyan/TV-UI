package com.tvui.home;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

/**
 * Today's weather where the TV is, for the launcher's date line and idle
 * screen. The place comes from the TV's internet address (ipapi.co, falling
 * back to ipwho.is), the weather from Open-Meteo. Neither needs an account.
 * Results are kept so the launcher shows the last reading straight away.
 */
final class Weather {

    private static final long PLACE_MS = 12 * 3600_000L;
    private static final long WEATHER_MS = 30 * 60_000L;

    private Weather() { }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("weather", Context.MODE_PRIVATE); }

    /** The last reading as JSON {temp, hi, lo, text, place, at}, or "" if there's none yet. */
    static String cached(Context c) { return prefs(c).getString("json", ""); }

    static boolean stale(Context c) { return System.currentTimeMillis() - prefs(c).getLong("at", 0) > WEATHER_MS; }

    /** Fetches a fresh reading (network: call off the UI thread). True if it changed. */
    static boolean refresh(Context c) {
        SharedPreferences p = prefs(c);
        try {
            double lat, lon;
            String place;
            if (System.currentTimeMillis() - p.getLong("placeAt", 0) > PLACE_MS || !p.contains("lat")) {
                JSONObject loc = null;
                try {
                    loc = new JSONObject(get("https://ipapi.co/json/"));
                    if (!loc.has("latitude")) loc = null;
                } catch (Exception e) { loc = null; }
                if (loc == null) {
                    loc = new JSONObject(get("https://ipwho.is/"));
                    if (!loc.optBoolean("success", true)) return false;
                }
                lat = loc.getDouble("latitude");
                lon = loc.getDouble("longitude");
                place = loc.optString("city", "");
                p.edit().putFloat("lat", (float) lat).putFloat("lon", (float) lon).putString("place", place)
                        .putLong("placeAt", System.currentTimeMillis()).apply();
            } else {
                lat = p.getFloat("lat", 0);
                lon = p.getFloat("lon", 0);
                place = p.getString("place", "");
            }
            String url = String.format(Locale.US,
                    "https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f&current=temperature_2m,weather_code,is_day"
                    + "&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1", lat, lon);
            JSONObject w = new JSONObject(get(url));
            JSONObject cur = w.getJSONObject("current");
            JSONObject daily = w.getJSONObject("daily");
            JSONObject out = new JSONObject();
            out.put("temp", (int) Math.round(cur.getDouble("temperature_2m")));
            out.put("hi", (int) Math.round(daily.getJSONArray("temperature_2m_max").getDouble(0)));
            out.put("lo", (int) Math.round(daily.getJSONArray("temperature_2m_min").getDouble(0)));
            out.put("text", describe(cur.optInt("weather_code", -1)));
            out.put("place", place);
            out.put("at", System.currentTimeMillis());
            String json = out.toString();
            boolean changed = !json.equals(p.getString("json", ""));
            p.edit().putString("json", json).putLong("at", System.currentTimeMillis()).apply();
            return changed;
        } catch (Exception e) {
            return false;
        }
    }

    /** WMO weather codes, as Open-Meteo gives them. */
    static String describe(int code) {
        if (code == 0) return "Clear";
        if (code == 1) return "Mostly clear";
        if (code == 2) return "Partly cloudy";
        if (code == 3) return "Cloudy";
        if (code == 45 || code == 48) return "Fog";
        if (code >= 51 && code <= 57) return "Drizzle";
        if (code >= 61 && code <= 67) return "Rain";
        if (code >= 71 && code <= 77) return "Snow";
        if (code >= 80 && code <= 82) return "Showers";
        if (code == 85 || code == 86) return "Snow showers";
        if (code >= 95) return "Thunderstorm";
        return "";
    }

    static String get(String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(8000);
        h.setReadTimeout(8000);
        h.setRequestProperty("User-Agent", "TVHome/1.0");
        try {
            if (h.getResponseCode() != 200) throw new Exception("HTTP " + h.getResponseCode());
            InputStream in = h.getInputStream();
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toString("UTF-8");
        } finally {
            h.disconnect();
        }
    }
}
