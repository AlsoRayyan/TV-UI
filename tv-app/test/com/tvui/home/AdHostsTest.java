package com.tvui.home;

import static com.tvui.home.Check.check;

import java.io.StringReader;

public class AdHostsTest {
    public static void main(String[] a) throws Exception {
        AdHosts h = AdHosts.parse(new StringReader(
                "# comment\n127.0.0.1 localhost\n0.0.0.0 0.0.0.0\n0.0.0.0 popads.net\n0.0.0.0 ads.example.com # tracker\n\n0.0.0.0\tDoubleClick.net\nbad line\n"));
        check(h.size() == 3, "three ad hosts read, localhost and junk skipped: " + h.size());
        check(h.blocked("popads.net"), "listed host");
        check(h.blocked("c1.popads.net"), "subdomain of a listed host");
        check(h.blocked("doubleclick.net"), "case-insensitive");
        check(!h.blocked("example.com"), "parent of a listed host is not blocked");
        check(!h.blocked("notpopads.net"), "lookalike name not blocked");
        check(!h.blocked(null) && !h.blocked(""), "nothing is not blocked");
        check(!h.blocked("localhost"), "localhost never blocked");
        Check.done();
    }
}
