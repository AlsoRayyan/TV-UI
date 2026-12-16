package com.tvui.home;

import org.json.JSONArray;
import org.json.JSONObject;

/** A TV Home release on GitHub: its version and where its apk downloads from. */
final class Release {
    static final String APK = "tv-home.apk";
    final String version, apkUrl;

    private Release(String version, String apkUrl) { this.version = version; this.apkUrl = apkUrl; }

    /** Reads GitHub's releases/latest answer; null unless it has a version tag and a tv-home.apk. */
    static Release parse(String json) {
        if (json == null) return null;
        try {
            JSONObject o = new JSONObject(json);
            String tag = o.optString("tag_name", "");
            String v = tag.startsWith("v") || tag.startsWith("V") ? tag.substring(1) : tag;
            if (!v.matches("\\d+(\\.\\d+)*")) return null;
            JSONArray assets = o.optJSONArray("assets");
            for (int i = 0; assets != null && i < assets.length(); i++) {
                JSONObject f = assets.optJSONObject(i);
                if (f != null && APK.equals(f.optString("name")) && !f.optString("browser_download_url").isEmpty())
                    return new Release(v, f.getString("browser_download_url"));
            }
        } catch (Exception e) { /* not a release */ }
        return null;
    }
}
