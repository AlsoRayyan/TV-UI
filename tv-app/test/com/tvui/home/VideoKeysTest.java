package com.tvui.home;

import static com.tvui.home.Check.check;

public class VideoKeysTest {
    public static void main(String[] a) {
        check("toggle".equals(VideoKeys.action(23, true)), "OK toggles in full screen");
        check("toggle".equals(VideoKeys.action(66, true)), "Enter toggles in full screen");
        check(VideoKeys.action(23, false) == null, "OK outside full screen is a tap");
        check("toggle".equals(VideoKeys.action(85, false)), "play/pause anywhere");
        check("toggle".equals(VideoKeys.action(126, false)) && "toggle".equals(VideoKeys.action(127, true)), "play and pause keys");
        check("back10".equals(VideoKeys.action(21, true)), "left skips back");
        check("fwd10".equals(VideoKeys.action(22, true)), "right skips forward");
        check(VideoKeys.action(22, false) == null, "arrows only in full screen");
        check("fwd10".equals(VideoKeys.action(90, false)), "fast-forward anywhere");
        check("back10".equals(VideoKeys.action(89, false)), "rewind anywhere");
        check("volup".equals(VideoKeys.action(19, true)) && "voldown".equals(VideoKeys.action(20, true)), "up/down volume");
        check(VideoKeys.action(4, true) == null, "Back handled elsewhere");
        Check.done();
    }
}
