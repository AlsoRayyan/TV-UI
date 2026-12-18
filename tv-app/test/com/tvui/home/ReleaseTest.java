package com.tvui.home;

import static com.tvui.home.Check.check;

public class ReleaseTest {
    static final String BODY = "{\"tag_name\":\"v0.6.0\",\"name\":\"TV Home 0.6.0\",\"draft\":false,\"assets\":["
            + "{\"name\":\"notes.txt\",\"browser_download_url\":\"https://github.com/AlsoRayyan/TV-UI/releases/download/v0.6.0/notes.txt\"},"
            + "{\"name\":\"tv-home.apk\",\"size\":119000,\"browser_download_url\":\"https://github.com/AlsoRayyan/TV-UI/releases/download/v0.6.0/tv-home.apk\"}]}";

    public static void main(String[] a) {
        Release r = Release.parse(BODY);
        check(r != null && "0.6.0".equals(r.version), "version without the v");
        check(r != null && r.apkUrl.endsWith("/v0.6.0/tv-home.apk"), "picks the apk asset");
        check(Release.parse("{\"tag_name\":\"v0.6.0\",\"assets\":[{\"name\":\"source.zip\",\"browser_download_url\":\"https://x/s.zip\"}]}") == null, "no apk → null");
        check(Release.parse("{}") == null, "empty → null");
        check(Release.parse("not json") == null, "junk → null");
        check(Release.parse(null) == null, "null → null");
        check(Release.parse("{\"tag_name\":\"latest\",\"assets\":[{\"name\":\"tv-home.apk\",\"browser_download_url\":\"https://x/a.apk\"}]}") == null, "tag that isn't a version → null");
        Check.done();
    }
}
