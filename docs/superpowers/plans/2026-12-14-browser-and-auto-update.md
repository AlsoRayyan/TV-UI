# Movie-ready browser and auto-update Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make TV Home's browser fit for watching films (Home pins, remote control in full screen, pop-up/redirect blocking) and let TV Home update itself from GitHub Releases.

**Architecture:** Decisions live in small Android-free classes (`Version`, `Sites`, `PopupGuard`, `VideoKeys`, `Release`) that run under plain-Java tests; Android classes (`BrowserActivity`, `Pins`, `Updater`, `Host`) wire them in. The launcher page (`design/stage-demo.dc.html`) reads pins and update state through `window.AiwaHost`. The workflow publishes `v<versionName>` releases from the TV app branch.

**Tech Stack:** Java 8, Android SDK 33 stubs (no Gradle, no AndroidX), WebView, PackageInstaller, GitHub Actions, `gh release`.

**Spec:** `docs/superpowers/specs/2026-12-14-browser-and-auto-update-design.md`

## Global Constraints

- Build stays `tv-app/build.sh`: Java 8, minSdk 24, targetSdk 28, no AndroidX, no Gradle.
- Version: `versionName="0.6.0"`, `versionCode="11"`.
- Release tag `v<versionName>`, asset name `tv-home.apk`, published only from pushes to `claude/project-thread-dtafpq`.
- Update check URL: `https://api.github.com/repos/AlsoRayyan/TV-UI/releases/latest`; on start and every 24 h.
- Skip step: 10 s. Pop-up note at most once every 5 s. Server-redirect grace: 3 s.
- Copy: "Pin", "Remove from Home", "Blocked a pop-up", "Update <version> ready", "TV Home <current> · Update <version> ready · Install".
- Signing key secret: `TV_HOME_KEYSTORE` (base64 of the keystore; store/key password stay `tvhome`, alias `tvhome`).

## Review Focus

1. A normal link tap to another site (Google result → site) must open; pins Rayyan made on `www.` vs bare domain must count as one site.
2. A page that calls `window.open` on every tap (typical streaming site) must not leave the page or open anything.
3. An update check while offline, or a release without `tv-home.apk`, must stay silent and keep the current version.
4. Version strings with different lengths (`0.6` vs `0.6.0`, `0.10.0` vs `0.9.1`) must compare numerically.
5. Pressing OK on a full-screen video in a cross-site iframe (no `<video>` in the main frame) must still pause it (Space key fallback).

---

### Task 1: Test runner and the version/site helpers

**Files:**
- Create: `tv-app/test.sh`, `tv-app/test/com/tvui/home/VersionTest.java`, `tv-app/test/com/tvui/home/SitesTest.java`
- Create: `tv-app/src/com/tvui/home/Version.java`, `tv-app/src/com/tvui/home/Sites.java`

**Interfaces:**
- Produces: `static boolean Version.isNewer(String remote, String local)` (leading `v` ignored, missing parts = 0, non-numeric → false); `static String Sites.site(String url)` (registrable domain, lower case, null for non-http); `static boolean Sites.same(String a, String b)`.
- Produces: `tv-app/test.sh` compiles `src` classes that don't import `android.*` plus `test/**` and runs every `*Test` main; exits non-zero on any failure. Each test class has a `main` and uses a tiny `check(boolean, String)`.

- [ ] **Step 1: Write the failing tests**

```java
// VersionTest
check(Version.isNewer("v0.6.0", "0.5.1"), "newer minor");
check(!Version.isNewer("v0.6", "0.6.0"), "equal with missing part");
check(Version.isNewer("0.10.0", "0.9.1"), "numeric not text");
check(!Version.isNewer("v0.5.0", "0.5.1"), "older");
check(!Version.isNewer("latest", "0.5.1"), "junk is not newer");
// SitesTest
check("ev01.net".equals(Sites.site("https://www.ev01.net/movie/1")), "strip www");
check("b.co.uk".equals(Sites.site("http://a.b.co.uk/x")), "two-level suffix");
check(Sites.same("https://ev01.net", "https://play.ev01.net/x"), "subdomain same site");
check(!Sites.same("https://ev01.net", "https://ads.example.com"), "other site");
check(Sites.site("about:blank") == null, "non-http");
```

- [ ] **Step 2: Run `tv-app/test.sh`** — Expected: compile failure, `Version`/`Sites` not found.
- [ ] **Step 3: Implement `Version` and `Sites`** — two-level suffix rule: if the last label is 2 letters and the second-last is ≤3 letters (`co`, `com`, `org`, `net`, `gov`, `ac`), keep three labels.
- [ ] **Step 4: Run `tv-app/test.sh`** — Expected: `all tests passed`.
- [ ] **Step 5: Add a "Unit tests" step running `tv-app/test.sh` before "Build" in `.github/workflows/tv-app.yml`; commit.**

### Task 2: Keep the signing key for good

**Files:**
- Modify: `tv-app/build.sh`, `.github/workflows/tv-app.yml`

**Interfaces:**
- Produces: `build.sh` uses `build/test.keystore` as today; the workflow writes it from `secrets.TV_HOME_KEYSTORE` (base64 -d) when the secret is set, else falls back to the cache.

- [ ] **Step 1: Add a one-time `workflow_dispatch` input `export_key` (string: an RSA public key in PEM).** When set, the job takes the cached keystore, encrypts it (random AES-256 key with `openssl enc`, that key wrapped with `openssl pkeyutl -encrypt` against the given public key) and commits `tv-app/key-export/keystore.enc` + `key.enc` to the branch with `[skip ci]`. The plain key is never printed or committed.
- [ ] **Step 2: Dispatch with a key pair made in the container; pull; decrypt; check `keytool -list` shows alias `tvhome` and the same SHA-256 as `apksigner verify --print-certs` on `tv-app/dist/tv-home.apk`.** Expected: fingerprints match.
- [ ] **Step 3: Put the base64 keystore in the project files for Rayyan to paste as secret `TV_HOME_KEYSTORE`** (Repo → Settings → Secrets and variables → Actions → New repository secret). Delete the project-files copy and `tv-app/key-export/` once he confirms.
- [ ] **Step 4: Workflow step "Signing key": if the secret is set, decode it to `tv-app/build/test.keystore`.** Remove the `export_key` input.
- [ ] **Step 5: Push; check the run's apk certificate SHA-256 equals the one from Step 2. Commit.**

### Task 3: Pop-up and redirect blocking

**Files:**
- Create: `tv-app/src/com/tvui/home/PopupGuard.java`, `tv-app/test/com/tvui/home/PopupGuardTest.java`
- Modify: `tv-app/src/com/tvui/home/BrowserActivity.java`

**Interfaces:**
- Consumes: `Sites.same`.
- Produces: `PopupGuard` (Android-free) with `void typed(String url, long now)`, `void tapped(String linkUrl, long now)` (linkUrl null when the tap wasn't on a link), `boolean allowMain(String from, String to, boolean serverRedirect, long now)`, `boolean allowNewWindow(boolean userTappedLink)`, `boolean noteDue(long now)` (true at most once per 5000 ms).

- [ ] **Step 1: Write the failing tests**

```java
PopupGuard g = new PopupGuard();
check(g.allowMain("https://ev01.net/a", "https://ev01.net/b", false, 0), "same site always");
check(!g.allowMain("https://ev01.net/a", "https://ads.x.com/", false, 100), "script redirect blocked");
g.tapped("https://other.org/page", 200);
check(g.allowMain("https://google.com/s", "https://other.org/page", false, 250), "tapped real link");
check(g.allowMain("https://other.org/page", "https://cdn.other2.org/", true, 2000), "server redirect in grace");
check(!g.allowMain("https://other.org/page", "https://z.com/", true, 9000), "redirect after grace");
g.typed("ev01.net", 10000);
check(g.allowMain("https://google.com", "https://ev01.net/", false, 10100), "typed");
check(!g.allowNewWindow(false), "window.open dropped");
check(g.noteDue(0) && !g.noteDue(3000) && g.noteDue(5001), "note throttle");
```

- [ ] **Step 2: Run `tv-app/test.sh`** — Expected: FAIL, `PopupGuard` not found.
- [ ] **Step 3: Implement `PopupGuard`.** A tapped link grants that one site until a navigation to it happens or 3000 ms pass; an allowed navigation opens the 3000 ms redirect grace.
- [ ] **Step 4: Run `tv-app/test.sh`** — Expected: pass.
- [ ] **Step 5: Wire into `BrowserActivity`:** `setSupportMultipleWindows(true)` + `setJavaScriptCanOpenWindowsAutomatically(false)`; `onCreateWindow` loads a user-tapped `target=_blank` link in the same view, otherwise returns false; `shouldOverrideUrlLoading(WebView, WebResourceRequest)` asks `allowMain` (main frame only, `isRedirect()` as serverRedirect); `tap()` reads `web.getHitTestResult()` (SRC_ANCHOR_TYPE / SRC_IMAGE_ANCHOR_TYPE extra) for `tapped`; `go()` calls `typed`. Blocked → Toast "Blocked a pop-up" when `noteDue`. Shield chip in the bar ("Blocking on/off"), stored per `Sites.site` in prefs `browser`, key `allow:<site>`.
- [ ] **Step 6: Add `tv-app/web/test/popup.html`** (copied into assets by `make_web.py`): a same-site link, a cross-site link, a full-page overlay whose click does `window.open` + `location = 'https://example.com'`. Compile-check with the android-all jar; commit.

### Task 4: Remote control of the video

**Files:**
- Create: `tv-app/src/com/tvui/home/VideoKeys.java`, `tv-app/test/com/tvui/home/VideoKeysTest.java`
- Modify: `tv-app/src/com/tvui/home/BrowserActivity.java`

**Interfaces:**
- Produces: `static String VideoKeys.action(int keyCode, boolean fullScreen)` returning one of `"toggle"`, `"back10"`, `"fwd10"`, `"volup"`, `"voldown"`, or null (key not handled). Key codes are copied as int constants so the class stays Android-free (DPAD_CENTER 23, ENTER 66, MEDIA_PLAY_PAUSE 85, MEDIA_PLAY 126, MEDIA_PAUSE 127, DPAD_LEFT 21, DPAD_RIGHT 22, DPAD_UP 19, DPAD_DOWN 20, MEDIA_FAST_FORWARD 90, MEDIA_REWIND 89).

- [ ] **Step 1: Failing tests:** `action(23,true)=="toggle"`, `action(85,false)=="toggle"`, `action(21,true)=="back10"`, `action(22,false)==null` (arrows only in full screen), `action(90,false)=="fwd10"`, `action(19,true)=="volup"`, `action(4,true)==null` (Back is handled elsewhere).
- [ ] **Step 2: Run** — FAIL. **Step 3: Implement.** **Step 4: Run** — pass.
- [ ] **Step 5: Wire into `dispatchKeyEvent`** before the pointer code: `toggle/back10/fwd10` run `evaluateJavascript` on the main frame (`video` playing or largest; `paused ? play() : pause()`, `currentTime ± 10`) and the callback reports whether a video was found; if not, dispatch a Space / ArrowLeft / ArrowRight `KeyEvent` to the focused full-screen view (or the WebView). `volup/voldown` → `AudioManager.adjustStreamVolume(STREAM_MUSIC, ±1, FLAG_SHOW_UI)`. Compile-check; commit.

### Task 5: Pin sites to Home

**Files:**
- Create: `tv-app/src/com/tvui/home/Pins.java`
- Modify: `BrowserActivity.java`, `Host.java`, `design/stage-demo.dc.html`

**Interfaces:**
- Produces: `Pins.add(Context, String url, String title)`, `Pins.remove(Context, String url)`, `Pins.json(Context)` → `[{"url","title"}]` in pin order (prefs `pins`, one JSON string; same `Sites.site` replaces the older pin).
- Produces (JS): `AiwaHost.pins()` → that JSON; `AiwaHost.unpin(url)`; MainActivity calls `window.pinsChanged && window.pinsChanged()` in `onResume`.
- Design: tile ids `site:<n>`; `sectionAll('apps')` appends them after `dazn`; `item('site:n')` returns `{ name: title, kind: 'app', kicker: 'WEBSITE', label: site, title, sub: 'Website', bg: browser's gradient }`; `openFull('site:n')` → `openWeb(url)`; the tile's menu adds "Remove from Home". No pins in the design preview (no host).

- [ ] **Step 1: "Pin" chip in the browser bar** → `Pins.add(url, web.getTitle())`, Toast "Pinned to Home".
- [ ] **Step 2: Host methods + design changes above.**
- [ ] **Step 3: Open the design preview in Playwright with a stub `window.AiwaHost` returning one pin; screenshot the Apps row and the menu.** Expected: tile "EV01"-style title visible, menu shows "Remove from Home". Commit.

### Task 6: Update check and install

**Files:**
- Create: `tv-app/src/com/tvui/home/Release.java`, `tv-app/test/com/tvui/home/ReleaseTest.java`, `tv-app/src/com/tvui/home/Updater.java`
- Modify: `AndroidManifest.xml` (permission, `UpdateReceiver` receiver), `MainActivity.java`, `Host.java`, `design/stage-demo.dc.html`

**Interfaces:**
- Produces: `Release.parse(String json)` → `Release{ String version; String apkUrl }` or null (no `tag_name`, or no asset named `tv-home.apk`). Parsed with `org.json` (tests run against Robolectric `android-all` 13 from Maven Central, which `test.sh` downloads to `tv-app/build/` once).
- Produces: `Updater.check(Context)` (background thread; stores `version`, `url`, `checkedAt` in prefs `update`; skips if checked < 24 h ago unless forced), `Updater.install(Activity)` (download to cache dir, write into a `PackageInstaller` session, commit with a `PendingIntent` to `UpdateReceiver`; on `STATUS_PENDING_USER_ACTION` start the confirm intent; on failure store `error`), `Updater.state(Context)` → JSON `{current, available, state: "none"|"ready"|"downloading"|"failed"|"needs-permission", error}`.
- Produces (JS): `AiwaHost.updateState()`, `AiwaHost.updateInstall()`, `AiwaHost.updateAllow()` (opens `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES` for this package); page callback `window.updateChanged()`.
- Design: Home notice "Update <version> ready" once per version (remember the shown version in `localStorage`); Settings row "TV Home <current> · Update <version> ready · Install" (or "TV Home <current> · Up to date").

- [ ] **Step 1: Failing tests** with a trimmed real `releases/latest` body: version `"0.6.0"` from `"v0.6.0"`, apkUrl ends with `/tv-home.apk`; a body with only `source.zip` → null; `"{}"` → null; `"not json"` → null.
- [ ] **Step 2: Run** — FAIL. **Step 3: Implement `Release`.** **Step 4: Run** — pass.
- [ ] **Step 5: Implement `Updater`, receiver, Host methods, manifest permission, MainActivity hook (`onResume` → `Updater.check(this,false)`), and the design notice/row.** Compile-check; commit.

### Task 7: Publish releases, version 0.6.0, go public

**Files:**
- Modify: `.github/workflows/tv-app.yml`, `tv-app/AndroidManifest.xml`

- [ ] **Step 1: Release step** after Build, only on `push` to `claude/project-thread-dtafpq`: read `versionName` from the manifest; if tag `v$V` doesn't exist, `gh release create "v$V" tv-app/build/tv-home.apk --title "TV Home $V" --latest` with `GH_TOKEN: ${{ github.token }}`.
- [ ] **Step 2: Bump to 0.6.0 / 11.** Commit.
- [ ] **Step 3: With Rayyan's go-ahead already given (decision card, 2026-12-14) and Task 2 done, make the repo public** (`gh api -X PATCH repos/AlsoRayyan/TV-UI -F private=false`; if refused, ask Rayyan to do it under Settings → Danger zone).
- [ ] **Step 4: Merge this branch into `claude/project-thread-dtafpq` (fast-forward), push, and check `curl -s .../releases/latest | jq .tag_name` = `"v0.6.0"` and the asset is present.**

### Task 8: Emulator run

**Files:**
- Modify: `tv-app/emulator_test.sh`, `tv-app/build.sh` (optional `VERSION_NAME_OVERRIDE` env, emulator job only)

- [ ] **Step 1: Browser:** open `file:///android_asset/test/popup.html` via `--es open web:...`; click the overlay; expect page unchanged and logcat/Toast "Blocked a pop-up"; click the cross-site link; expect it opens. Play a test `<video>` full screen; press OK, Right; expect `paused` then `currentTime` +10 (logged via `console.log` from the page).
- [ ] **Step 2: Update:** build with `VERSION_NAME_OVERRIDE=0.0.1`, start, expect Settings row "Update 0.6.0 ready"; trigger install; expect the system installer screen in the screenshot.
- [ ] **Step 3: Dispatch with `emulator=true` and `save_apk=true`; read `tv-app/emulator-run/notes.txt`.** Expected: every step above as described. Copy the apk to `/mnt/project-files/tv-app/tv-home.apk`.

**Needs the real TV (can't be checked on the emulator):** EV.01's own player and its ads, the Aiwa's installer screens, and whether its remote sends Play/Pause and FF/RW codes.
