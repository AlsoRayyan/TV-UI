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
        check("ev1.to".equals(Sites.site("https://www.ev1.to/x")), "www on a short .to name");
        check(Sites.same("https://www.ev1.to/", "https://ev1.to/movie"), "www and bare short .to are one site");
        check("bbc.co.uk".equals(Sites.site("https://www.bbc.co.uk/")), "co.uk keeps three labels");
        check("abc.net.au".equals(Sites.site("https://www.abc.net.au/")), "net.au keeps three labels");
        check("ab.tv".equals(Sites.site("https://play.ab.tv/")), "short name on .tv");
        Check.done();
    }
}
