package com.tvui.home;

import static com.tvui.home.Check.check;

public class PopupGuardTest {
    public static void main(String[] a) {
        PopupGuard g = new PopupGuard();
        check(g.allowMain("https://ev01.net/a", "https://ev01.net/b", false, 0), "same site always");
        check(g.allowMain("https://www.ev01.net/a", "https://play.ev01.net/b", false, 10), "subdomain same site");
        check(!g.allowMain("https://ev01.net/a", "https://ads.x.com/", false, 100), "script redirect blocked");
        g.tapped("https://other.org/page", 200);
        check(g.allowMain("https://google.com/s", "https://other.org/page", false, 250), "tapped real link");
        check(g.allowMain("https://other.org/page", "https://cdn.other2.org/", true, 2000), "server redirect in grace");
        check(!g.allowMain("https://other.org/page", "https://z.com/", true, 9000), "redirect after grace");
        check(!g.allowMain("https://other.org/page", "https://z.com/", false, 9100), "script redirect after grace");
        g.tapped("https://late.org/", 10000);
        check(!g.allowMain("https://other.org/page", "https://late.org/", false, 14000), "tap grant expires");
        g.tapped(null, 15000);
        check(!g.allowMain("https://other.org/page", "https://ads.y.com/", false, 15050), "tap on overlay grants nothing");
        g.typed("ev01.net", 20000);
        check(g.allowMain("https://google.com", "https://ev01.net/", false, 20100), "typed bare domain");
        check(g.allowMain(null, "https://anything.com/", false, 0), "first page always loads");
        check(!g.allowNewWindow(false), "window.open dropped");
        check(g.allowNewWindow(true), "tapped target=_blank link opens");
        PopupGuard n = new PopupGuard();
        check(n.noteDue(0) && !n.noteDue(3000) && n.noteDue(5001), "note throttle");
        Check.done();
    }
}
