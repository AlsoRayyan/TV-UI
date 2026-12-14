package com.tvui.home;

import static com.tvui.home.Check.check;

public class SitesTest {
    public static void main(String[] a) {
        check("ev01.net".equals(Sites.site("https://www.ev01.net/movie/1")), "strip www");
        check("b.co.uk".equals(Sites.site("http://a.b.co.uk/x")), "two-level suffix");
        check("ev01.net".equals(Sites.site("https://EV01.net:443/x?y=1")), "case and port");
        check(Sites.same("https://ev01.net", "https://play.ev01.net/x"), "subdomain same site");
        check(!Sites.same("https://ev01.net", "https://ads.example.com"), "other site");
        check(!Sites.same(null, "https://ev01.net"), "null is not same");
        check(Sites.site("about:blank") == null, "non-http");
        Check.done();
    }
}
