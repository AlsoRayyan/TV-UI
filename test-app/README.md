# TV Check

A small Android TV test app. It checks whether the Aiwa TV (Whale OS on Android 13) allows what the custom home screen needs:

1. **Display over other apps:** for the now-playing pill that floats over other apps.
2. **Notification access:** for reading what YouTube, Spotify and other apps are playing.
3. **Replace the home screen:** whether the TV lets you pick another home screen.
4. **Keyboard and mouse:** lists any that are connected.

## Build

Needs Java 17+, Android build-tools 34 and an API 33 `android.jar` (no Gradle):

```sh
ANDROID_BUILD_TOOLS=/path/to/build-tools/34.0.0 \
ANDROID_JAR=/path/to/platforms/android-33/android.jar \
./build.sh
```

The output is `build/tv-check.apk`, signed with a throwaway test key that is created in `build/`.
