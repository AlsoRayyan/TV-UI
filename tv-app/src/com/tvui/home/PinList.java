package com.tvui.home;

import org.json.JSONArray;
import org.json.JSONObject;

/** The websites pinned to Home, kept as JSON [{"url","title"}] in pin order. One pin per site. */
final class PinList {
    private PinList() {}

    static String add(String json, String url, String title) {
        String site = Sites.site(url);
        JSONArray list = parse(json);
        if (site == null) return list.toString();
        try {
            JSONObject pin = new JSONObject().put("url", url).put("title", title == null || title.trim().isEmpty() ? site : title.trim());
            for (int i = 0; i < list.length(); i++) {
                if (site.equals(Sites.site(list.getJSONObject(i).optString("url")))) { list.put(i, pin); return list.toString(); }
            }
            list.put(pin);
        } catch (Exception e) { /* keep the list as it was */ }
        return list.toString();
    }

    static String remove(String json, String url) {
        JSONArray list = parse(json), out = new JSONArray();
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            if (o != null && !o.optString("url").equals(url)) out.put(o);
        }
        return out.toString();
    }

    private static JSONArray parse(String json) {
        try { return json == null ? new JSONArray() : new JSONArray(json); } catch (Exception e) { return new JSONArray(); }
    }
}
