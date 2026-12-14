package com.tvui.home;

import android.content.Context;
import android.content.SharedPreferences;

/** Stores the websites pinned to Home (the list logic is in PinList). */
final class Pins {
    private Pins() {}

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("pins", Context.MODE_PRIVATE); }

    static String json(Context c) { return prefs(c).getString("list", "[]"); }

    static void add(Context c, String url, String title) { prefs(c).edit().putString("list", PinList.add(json(c), url, title)).apply(); }

    static void remove(Context c, String url) { prefs(c).edit().putString("list", PinList.remove(json(c), url)).apply(); }
}
