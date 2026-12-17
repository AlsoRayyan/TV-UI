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
        check(!g.allowNewWindowLink("https://ev01.net/", null, 0), "window.open dropped");
        check(g.allowNewWindowLink("https://ev01.net/", "https://ev01.net/x", 0), "tapped same-site target=_blank link opens");
        PopupGuard t = new PopupGuard();
        t.typed("https://pinned.net/", 0);
        check(t.allowMain("https://pinned.net/", "https://mirror.org/", true, 1000), "typed address may server-redirect");
        PopupGuard w = new PopupGuard();
        check(w.allowNewWindowLink("https://ev01.net/a", "https://ev01.net/b", 0), "same-site new window opens");
        check(!w.allowNewWindowLink("https://ev01.net/a", "https://ad.com/x", 100), "cross-site new window needs a second OK");
        check(w.allowNewWindowLink("https://ev01.net/a", "https://ad.com/x", 3000), "second OK within 5 s opens it");
        check(!w.allowNewWindowLink("https://ev01.net/a", "https://ad2.com/", 3100), "a different link starts over");
        check(!w.allowNewWindowLink("https://ev01.net/a", "https://ad2.com/", 9000), "second OK after 5 s starts over");
        check(!w.allowNewWindowLink("https://ev01.net/a", null, 9100), "no link never opens");
        PopupGuard m = new PopupGuard();
        check(!m.confirmMain("https://watch.ev01.net/m/1", 0), "first OK on a script jump to another site is held");
        check(m.confirmMain("https://watch.ev01.net/m/2", 2000), "second OK to the same site within 5 s goes");
        check(!m.confirmMain("https://ads.one.com/", 2100), "a different site starts over");
        check(!m.confirmMain("https://ads.two.com/", 2200), "ad sites that change every time never go");
        check(!m.confirmMain("https://ads.two.com/", 8000), "too late starts over");
        PopupGuard n = new PopupGuard();
        check(n.noteDue(0) && !n.noteDue(3000) && n.noteDue(5001), "note throttle");
        Check.done();
    }
}
