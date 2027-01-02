# KURO — Anime, Unfiltered

KURO is a fast, dark, native Android player for streaming anime. Built with Kotlin, Jetpack and Media3 / ExoPlayer.

- **Website:** https://kozypy.github.io/kuro-android/
- **Download latest APK:** https://github.com/KozyPy/kuro-android/releases/latest/download/app-release.apk
- **Source:** https://github.com/KozyPy/kuro-android
- **License:** MIT

## Features

- **Native HLS & MP4 playback** — adaptive HLS streaming and progressive MP4 via Media3 / ExoPlayer.
- **SUB, multi-language DUB & multiple servers** — switch audio language and source from the player; KURO automatically falls back to another working source if one fails.
- **Offline downloads with audio and subtitles**
  - MP4 sources download as one file and are exported to your Gallery under `Movies/Kuro` (also playable offline inside Kuro).
  - HLS sources are saved inside Kuro with the video playlist, separate audio rendition (master playlists with `EXT-X-MEDIA:TYPE=AUDIO`), AES-128 keys / fMP4 init maps, and a local master playlist so offline playback keeps the audio.
  - All playable subtitle tracks attached to the source are downloaded with the episode. WebVTT and SRT are kept as-is; ASS/SSA scripts are converted to SRT; bitmap formats such as `.sup` are skipped. Offline subtitles stay available through the CC toggle.
- **Player controls** — double-tap to seek ±10s, ExoPlayer-style center play/pause button, picture-in-picture (pop-up play), playback speed 0.5×–2×, skip intro/outro, auto-play next episode countdown, resume progress, caption toggle.
- **Episode details** — the detail page shows two-column episode cards with thumbnail, meta and description text; the selected/current episode also has a description card in the detail page and the player episode sheet.
- **Focused search** — Search opens full-screen without the bottom navigation bar, has a back button, debounced suggestions, a tap-to-search-all row and clean handling while the query changes.
- **Quality caps** — Auto, 1080p, 720p, 480p, 360p.
- **Library** — watchlist, continue watching, download queue (live progress, pause, retry, delete), recent searches.
- **Movies & series** — a dedicated Movies tab (and side-menu entry) backed by MovieBox, with an AniList movie/series fallback when MovieBox is unreachable.
- **Side menu** — quick navigation (Home, Movies, Browse, Search, Library) plus Connect & Credits links with real brand logos for Telegram channel/bot, GitHub, Instagram, website and source code.
- **Mandatory in-app updates** — checks the update feed (served by the Kuro API, with GitHub Releases as fallback), downloads the official release-signed APK, verifies the package and signing key, and opens Android's in-place installer. Updates are required before continuing to use the app; watchlist, downloads, progress and settings are preserved. You can also check manually from **Library → Update**.
- **Movies (MovieBox)** — movies and series from MovieBox appear in search and browse, and stream and download like everything else. MP4 sources download as one file; HLS sources download the video, the separate audio track and every subtitle track.
- **Hentai (18+)** — a dedicated Hentai row and browse filter, with adult-only sources (ZokoAnime + Hentaimama direct HLS/MP4 mirrors) and the same SUB/DUB, subtitle and download options.
- **Telegram install/update messages** — on start the app pings the backend, which forwards the install/update message to the official bot; the channel posts the updates.

## Download & install

1. Download the latest release APK from the [Releases page](https://github.com/KozyPy/kuro-android/releases) or the [direct link](https://github.com/KozyPy/kuro-android/releases/latest/download/app-release.apk).
2. Open the file on your Android device and allow installs from this source if Android asks.
3. Requires Android 7.0 (API 24) or newer.

Release builds are signed with the project release key (`keystore/kuro-release.jks`), so every future update installs in place over an official build. Debug builds are signed with the debug key and cannot be updated over a release build — install the official APK once, then in-app updates work normally.

## Build from source

Requirements: JDK 17 and the Android SDK (compileSdk 34). Gradle is provided via the wrapper.

```bash
git clone https://github.com/KozyPy/kuro-android.git
cd kuro-android
./gradlew testDebugUnitTest
./gradlew assembleRelease
```

The release APK is written to `app/build/outputs/apk/release/app-release.apk`.

Optional version overrides for CI/tag builds:

```bash
KURO_VERSION_NAME=1.1.7 KURO_VERSION_CODE=10107 ./gradlew assembleRelease
```

When a tag like `v1.1.7` is pushed, GitHub Actions sets the version from the tag, runs unit tests, builds the debug/release APKs, publishes a GitHub Release with `app-release.apk` and `kuro-release-<tag>.apk`, and runs the instrumented UI test on an Android API 34 emulator.

## Project structure

```
app/src/main/java/com/kozy/kuro/
  data/        API client, repository, prefs, download manager, subtitle converter, updater
  ui/          home, browse, search, detail, player, library, update prompts
  util/        formatting and UI helpers
app/src/main/res/      layouts, drawables, themes
app/src/test/          JVM unit tests (version compare, HLS playlist rewriting, ASS→SRT, release parsing, episode info)
app/src/androidTest/   instrumented player playback test
docs/                  static promo site (GitHub Pages)
.github/workflows/     CI: tests, APK builds, release publishing, emulator test
```

## How offline downloads work

- The player's download sheet has an **Audio & Language** row: pick **SUB** or any available **DUB** language (English, Hindi, Tamil, Telugu, Kannada, ...) without changing what you're currently watching. It lists every source for that audio language; MP4 sources come first, and HLS sources show how many subtitle tracks they include.
- If stream metadata is not ready yet, the sheet fetches the download options on demand instead of closing with a toast.
- The sheet is forced to expanded state so options are not hidden on short/landscape screens.
- Downloads are keyed by anime + episode + audio language. Failed downloads can be retried from the Library tab.
- MP4 files are exported to `Movies/Kuro` in the system gallery. HLS folders stay in app-private storage (`files/downloads/<task>/`) and play through a local `index.m3u8`.

## Credits & contact

- **Developer:** [KozyPy on GitHub](https://github.com/KozyPy)
- **Official Telegram channel:** [@KuroOfflical](https://t.me/KuroOfflical)
- **Telegram bot:** [@kuroManagerBot](https://t.me/kuroManagerBot)
- **Instagram:** [@prathmesh.sys](https://www.instagram.com/prathmesh.sys/)
- **Website:** [kozypy.github.io/kuro-android](https://kozypy.github.io/kuro-android/)
- Bug reports and feature requests: [GitHub Issues](https://github.com/KozyPy/kuro-android/issues)

The same credits and links are available inside the app from the **side menu** (menu icon on Home, Browse, Movies or Library) with official Telegram, bot, GitHub, Instagram and website logos.

## Disclaimer

KURO is a player and does not host, store or distribute any anime. Streams and subtitles are provided by publicly available third-party sources.
