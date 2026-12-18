package com.tvui.home;

/**
 * What a remote key does to the web page's video. Key codes are Android's
 * KeyEvent values, copied so this class stays free of Android.
 */
final class VideoKeys {
    private VideoKeys() {}

    static final int UP = 19, DOWN = 20, LEFT = 21, RIGHT = 22, CENTER = 23, ENTER = 66,
            PLAY_PAUSE = 85, REWIND = 89, FAST_FORWARD = 90, PLAY = 126, PAUSE = 127;

    /** "toggle", "back10", "fwd10", "volup", "voldown", or null when the key isn't for the video. */
    static String action(int key, boolean fullScreen) {
        switch (key) {
            case PLAY_PAUSE: case PLAY: case PAUSE: return "toggle";
            case FAST_FORWARD: return "fwd10";
            case REWIND: return "back10";
            default: break;
        }
        if (!fullScreen) return null;
        switch (key) {
            case CENTER: case ENTER: return "toggle";
            case LEFT: return "back10";
            case RIGHT: return "fwd10";
            case UP: return "volup";
            case DOWN: return "voldown";
            default: return null;
        }
    }
}
