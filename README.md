# Obert for Android: a browser that opens paywalls

A native Android browser for phones and tablets, built with Kotlin and Jetpack Compose (Material 3) on Android System WebView, the Chromium engine. It includes the same local paywall reader as the Chrome extension and the iPhone app, so it needs no archive.is, no outside service and no CAPTCHA.

## Install
Download **Obert.apk** from the [latest release](../../releases/tag/latest) on your phone or tablet and open it.
Android asks you once to allow installs from your browser or Files app.
You can make Obert your default browser in Settings › Default browser, so links from other apps open in it.

## Features
- **Phone layout:** address bar with progress line, tab counter and Chrome-style menu (back, forward, bookmark and reload at the top).
- **Tablet layout** (screens 600 dp or wider): tab strip across the top, plus back, forward, reload, home and bookmark-star buttons.
- **Tabs:** tab grid with thumbnails, private tabs (separate cookies on current WebView versions, never saved), tabs reopen at launch, popups open as new tabs.
- **Paywall reader:**
  - unlocks automatically after a countdown you can cancel, or on tap;
  - removes overlays, reads text built into the page, fetches a fresh copy without cookies, or reloads with paywall scripts blocked;
  - shows a reader view you can save to Downloads, and lets you list sites to leave alone.
- **Ad and tracker blocking** with a count of blocked items in the address bar, and dark mode for websites.
- **Search:** Google, DuckDuckGo, Bing, Ecosia or Startpage, with suggestions from search, bookmarks and history.
- **Bookmarks:** folders, favorites on the start page. **Import from and export to Chrome** in Chrome's bookmarks file format.
- **History:** grouped by day, searchable, clear by time range.
- **Downloads:** through the system download manager, with a notification and the Downloads folder.
- **Page tools:** find in page, translate, desktop site, text size, share, and add a site to the Home screen.
- **Long-press a link or image** for: new tab, private tab, copy, share, bookmark or download.
- **Website features:** file uploads, camera, microphone and location permission prompts, full-screen video, and links that open other apps (intent://, tel:, mailto:).

## Chrome compatibility
- **Google sign-in** works: Obert removes the WebView markers from its user agent and the X-Requested-With header.
- **Passwords** come from Google Password Manager through Android Autofill.
- **Bookmarks** import and export with Chrome's bookmarks `.html` file.
- **Chrome Sync** (live syncing of bookmarks, history and tabs) only works in Google's own browsers.

## Signing
Without signing secrets, CI signs the APK with a temporary debug key that can change between builds. When it changes, Android won't install a new build over the old one, so you have to uninstall first.
For seamless updates, add two repository secrets (Settings › Secrets and variables › Actions):
- `OBERT_KEYSTORE_B64`: a PKCS12 keystore with alias `obert`, base64-encoded;
- `OBERT_KEYSTORE_PASSWORD`: the keystore's password.

## Build
GitHub Actions (`.github/workflows/build.yml`) runs on every push to `main`. It:
- runs the unit tests;
- builds the release APK and publishes it as the **latest** release;
- takes phone and tablet emulator screenshots, including the paywall demo pages, and pushes them with the logs to the `ci-output` branch.

To build locally, open the folder in Android Studio, or run `gradle assembleDebug` with Gradle 8.10+ and JDK 17.

Readability.js © Mozilla, Apache-2.0 (`app/src/main/assets/js/Readability-LICENSE.md`).
