# TV Home: movie-ready browser and automatic updates

Date: 2026-12-14 · Asked for by Rayyan · App: `tv-app/` (TV Home, `com.tvui.home`), now 0.5.1 (versionCode 10)

## Why

1. **Browser.** Rayyan sometimes watches films on a streaming website ("EV.01"). The TV has no browser of its own, so it has to work well inside TV Home: open in one press, play full screen, take the remote, and not throw pop-ups and ad redirects at him.
2. **Updates.** Every new TV Home build means downloading the apk by hand in the Downloader app from a Google Drive link. He finds this tedious. New versions should reach the TV with as little effort as Android allows.

## What exists today

- `BrowserActivity` is a full-screen WebView with a bar (Home, back, forward, reload, address, zoom, Pointer). Pointer mode moves a cursor with the arrows; OK taps. `onShowCustomView` already puts a video full screen.
- Gaps: in full screen the remote keys don't control the video; nothing blocks pop-ups or cross-site redirects (window.open replaces the page); a site can't be put on Home.
- Builds come from `.github/workflows/tv-app.yml` (no Gradle, `tv-app/build.sh`). The signing key lives only in the Actions cache `tv-home-test-keystore`, which GitHub evicts after 7 days unused. Losing it means the next build can't install over the old one.
- Repo `AlsoRayyan/TV-UI` is private, so the TV can't read its releases without a token. A scan found no secrets in the repo (the Spotify Client ID is public by design, PKCE).

## Goals

- **Pin to Home:** a "Pin" button in the browser bar saves the current site (address + page title). Pinned sites appear as tiles in the Apps row after the built-in apps; OK opens the browser straight at that address. The tile menu has "Remove from Home".
- **Remote in full screen:** OK and Play/Pause toggle play; Left/Right skip 10 s back/forward; Fast-forward/Rewind keys do the same; Up/Down change the TV volume with the system volume bar; Back leaves full screen. Media keys (Play/Pause, FF, RW) also work outside full screen when the page has a video.
- **Pop-up and redirect blocking, on by default:**
  - New windows (window.open, target=_blank) never replace the page. A target=_blank link the user tapped opens in the same tab; any other new window is dropped.
  - A navigation of the main page to a *different site* is allowed only when: the user typed it in the address bar, or the user tapped a real link whose address is that site, or it is a server redirect within 3 s of an allowed navigation. Anything else is blocked.
  - "Same site" means the same registrable domain (`www.ev01.net` = `ev01.net`; `a.b.co.uk` → `b.co.uk`).
  - A blocked attempt shows a small note "Blocked a pop-up" (at most once every 5 s). A shield button in the bar turns blocking off and on for the current site; the choice is remembered per site.
- **Auto-update:**
  - Every build on the TV app's branch whose version is new is published as a GitHub Release tagged `v<versionName>` with `tv-home.apk` attached. The repo becomes public so the TV can read releases without a token.
  - TV Home checks `https://api.github.com/repos/AlsoRayyan/TV-UI/releases/latest` on start and every 24 h. If the release version is newer than the installed one, Home shows "Update <version> ready" once per version as a notice, and Settings shows a row "TV Home <current> · Update <version> ready · Install".
  - Install downloads the apk and hands it to Android's installer (PackageInstaller session). Android shows its own "Install?" screen; Rayyan presses Install. The first time, Android asks to allow TV Home to install apps; the row explains this and opens that setting.
  - Failures (offline, download cut, install refused) show a plain message and leave the current version running.
- **Signing key kept for good:** the current key moves out of the cache into a repo secret `TV_HOME_KEYSTORE` (base64), so updates keep installing over each other and Rayyan doesn't lose his Spotify sign-in to a reinstall.

## Non-goals

- Silent updates (Android doesn't allow them for a normal app).
- A general ad blocker with filter lists, tabs, bookmarks beyond Home pins, or history.
- Controlling video players inside cross-site iframes through JavaScript (WebView can't reach them without AndroidX). Those get the keys as keyboard keys instead (see below).

## Anti-goals

- Blocking must never stop a normal click on a link from working (search result → site, menu → page on the same site).
- An update must never leave the TV without a working TV Home: a failed download or a refused install changes nothing.
- No code, key or token that would let someone else publish an update to his TV: only releases in his own repo are read, and the signing key stays a secret.

## Approaches considered (update source)

| Approach | Trade-off | |
|---|---|---|
| **Make TV-UI public, publish Releases** | No token in the app, nothing to set up beyond one secret; the code becomes visible (no secrets in it). | **Picked by Rayyan** |
| Separate public repo holding only apks | Code stays private; needs a personal access token as a secret and a second repo. | |
| Keep Google Drive | No auto-update possible without Google credentials; stays manual. | |

Remote video control: the browser first tries JavaScript on the page's `<video>` (main frame); when none is found, it sends the player the keyboard keys web players expect (Space, ArrowLeft/Right) so players in iframes still respond. The only approach that also reaches cross-site iframes directly needs AndroidX, which this Gradle-free build doesn't have.

## Constraints

- Build stays Gradle-free (`tv-app/build.sh`), Java 8 source, minSdk 24, targetSdk 28, no AndroidX.
- New permission: `android.permission.REQUEST_INSTALL_PACKAGES`.
- Version for this work: **0.6.0, versionCode 11**.
- Releases are published only from pushes to the TV app branch `claude/project-thread-dtafpq` (this thread's branch is merged into it when done).

## Left to the builder

- Exact look of the Pin and shield buttons, the notice and the Settings row (follow the existing bar chip and settings-row styles).
- How the encrypted copy of the old key gets out of the cache (any method that never puts the plain key in a public place).
- Unit tests run as plain Java mains (no JUnit) via `tv-app/test.sh`.
