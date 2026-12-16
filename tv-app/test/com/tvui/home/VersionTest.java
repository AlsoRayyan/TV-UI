package com.tvui.home;

import static com.tvui.home.Check.check;

public class VersionTest {
    public static void main(String[] a) {
        check(Version.isNewer("v0.6.0", "0.5.1"), "newer minor");
        check(!Version.isNewer("v0.6", "0.6.0"), "equal with missing part");
        check(Version.isNewer("0.10.0", "0.9.1"), "numeric not text");
        check(!Version.isNewer("v0.5.0", "0.5.1"), "older");
        check(!Version.isNewer("latest", "0.5.1"), "junk is not newer");
        check(!Version.isNewer(null, "0.5.1"), "null is not newer");
        Check.done();
    }
}
