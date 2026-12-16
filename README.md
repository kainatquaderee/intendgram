# Intendgram

Instagram in a fast, ad-free Android shell.

Intendgram runs the real **instagram.com** inside Android's `WebView` and adds a
small native layer around it:

- **A host-level ad & tracker blocker** — third-party ad, analytics and tracking
  hosts are rejected before they load, plus Instagram's own telemetry paths.
- **Feed-post filtering** — "Sponsored" and paid-partnership posts, and
  "Suggested for you" filler, are removed inside the feed (where host blocking
  can't reach them).
- **One clean header** — a slim native bar (back / forward / refresh / home /
  menu) replaces Instagram's own, so there is a single header and it is ours.
- **No app nags** — "Open in app", "Get the app" and Play/App-Store deep links
  are hidden and defused. You will never be pushed out to another app.
- **Mostly vanilla Instagram** — no background playback, no downloads, no
  reimagined feed. The page is Instagram's own; we just get out of the way.

Not affiliated with Instagram or Meta Platforms, Inc.

---

## Features

| | |
|---|---|
| Ad & tracker blocking | Blacklist of third-party ad/tracker hosts, served from the app. |
| Sponsored-post removal | Exact-label match on the feed's sponsored/suggested posts. |
| Native header | Back, forward, refresh, home, menu — and a live progress bar. |
| Settings | Per-toggle blocking, chrome hiding, keep-screen-on, external links. |
| Deep links | Opens Instagram links from anywhere; receives shared text. |
| Clear data | One tap wipes cookies, cache and storage. |
| Dark only | Instagram-inspired palette, no light theme to maintain. |

## Install

Grab the APK from the [releases page](https://github.com/kainatquaderee/intendgram/releases/latest)
and install it, or:

```sh
adb install -r Intendgram-v0.1.1.apk
```

Android 8.0 (SDK 26) or newer. Then open the app and log in to Instagram on
Instagram's own page.

## Build

Requires JDK 17+, the Android SDK (platform 35, build-tools 35.0.0), and points
at it through `local.properties` (`sdk.dir=…`).

```sh
./gradlew :app:assembleDebug      # debug APK
./gradlew :app:testDebugUnitTest  # unit tests
./gradlew lintDebug               # lint
./gradlew :app:assembleRelease    # release APK (needs a signing key, below)
```

### Signing

A release keystore is already generated in this working copy: `release.jks`
(RSA 4096, alias `intendgram`), with its passwords in the git-ignored
`keystore.properties`. Keep both files — the same key must sign every future
update or Android will refuse to install it over the previous one. Neither file
is committed.

Release builds refuse to package without a key, so a debug-signed artifact can
never ship by accident. Provide one via `keystore.properties` (git-ignored):

```properties
storeFile=release.jks
storePassword=…
keyAlias=intendgram
keyPassword=…
```

…or via environment variables `INTENDGRAM_KEYSTORE_PATH`,
`INTENDGRAM_KEYSTORE_PASSWORD`, `INTENDGRAM_KEY_ALIAS`,
`INTENDGRAM_KEY_PASSWORD`. For a throwaway build only, pass
`-PallowDebugSigning=true`. Release artifacts are signed with APK Signature
Scheme v2 and v3.

## How it works

```
MainActivity ──▶ IntendgramRoot (Compose chrome)
                     │
                     ▼
                 WebEngine ── WebView ──▶ instagram.com
                     │  ├── shouldInterceptRequest ──▶ AdBlocker
                     │  ├── document-start script ──▶ assets/intendgram.js
                     │  └── JavascriptInterface ◀── Intendgram.post(...)
```

- **`core/Urls.kt`** — URL predicates and deep-link extraction. Pure, unit-tested.
- **`data/Settings.kt`** — `AppSettings` + a `StateFlow`-backed store.
- **`web/AdBlocker.kt`** — host/path blocking, empty-200 responses.
- **`web/WebEngine.kt`** — the one long-lived `WebView`, nav state, the bridge.
- **`web/WebBridge.kt`** — the page → host channel.
- **`assets/intendgram.js`** — sponsored/suggested/app-promo hiding in the page.
- **`ui/`** — the Compose chrome, Settings and About screens.

One `WebView` lives for the whole process; the activity attaches it and never
recreates it. See `pseudo-plan/02-performance.md` for the caching notes.

## Repo layout

```
app/src/main/java/dev/intendgram/   Kotlin sources
app/src/main/assets/                injected script + host blacklist
app/src/test/                       unit tests
docs/                               GitHub Pages site
pseudo-plan/                        plans, notes and drafts (not shipped)
.github/workflows/                  CI: lint, test, build, verify, publish
```

## Licence

MIT — see [LICENSE](LICENSE).

Built by [kainatquaderee](https://github.com/kainatquaderee).
