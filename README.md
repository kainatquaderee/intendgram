# Intendgram

Instagram in a fast, ad-free Android shell.

Intendgram runs the real **instagram.com** inside Mozilla's **GeckoView** engine and adds a
small native layer around it:

- **A host-level ad & tracker blocker** — third-party ad, analytics and tracking
  hosts are rejected before they load, plus Instagram's own telemetry paths.
- **Feed-post filtering** — "Sponsored" and paid-partnership posts, and
  "Suggested for you" filler, are stripped from the feed's own data as it
  arrives (where host blocking can't reach them).
- **One clean header** — a slim native bar (back / forward / refresh / home /
  menu) replaces Instagram's own, so there is a single header and it is ours.
- **No app nags** — "Open in app", "Get the app" and Play/App-Store deep links
  are hidden and defused. You will never be pushed out to another app.
- **Photo download** — long-press any photo in feed, profile grid, stories, or reels; choose "Download photo" to save the best-quality original to your gallery.
- **Mostly vanilla Instagram** — no background playback, no reimagined feed. The page is Instagram's own; we just get out of the way.

Not affiliated with Instagram or Meta Platforms, Inc.

---

## Features

| | |
|---|---|
| Ad & tracker blocking | Blacklist of third-party ad/tracker hosts, served from the app. |
| Sponsored-post removal | Sponsored/suggested posts stripped from the feed data before they render. |
| Native header | Back, forward, refresh, home, search, notifications/messages badges, menu — plus a live progress bar. |
| Bottom navigation | Home, Explore, Reels, Create and Profile tabs; Instagram's web bar hidden. |
| In-app browser | External links open in a built-in browser overlay with desktop mode and a system-browser escape hatch. |
| Create composer | Desktop Instagram composer in the overlay; upload from device, camera, or the Android share sheet. |
| Multi-account | Isolated engine sessions per account — switch, add or remove. |
| Settings hub | Searchable native Settings and activity screen opening real Instagram settings. |
| Context menu | Long-press links/images/videos to copy, open, share or save. |
| Web push notifications | Instagram notifications delivered through a native Android channel with actions and tap routing. |
| Settings | Per-toggle blocking, chrome hiding, keep-screen-on, external links. |
| Deep links | Opens Instagram links from anywhere; receives shared text and images/videos. |
| Clear data | One tap wipes cookies, cache and storage. |
| Dark only | Instagram-inspired palette, no light theme to maintain. |

## Install

Grab the APK from the [releases page](https://github.com/kainatquaderee/intendgram/releases/latest)
and install it, or:

```sh
adb install -r Intendgram-v0.2.8.apk
```

Android 8.0 (SDK 26) or newer. The APK is universal (~244 MB): the GeckoView
engine is bundled inside it, so every architecture is covered by one download.
Then open the app and log in to Instagram on Instagram's own page.

## Build

Requires JDK 17+, the Android SDK (**platform 36**, build-tools 36.0.0), and points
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
                 WebEngine ── GeckoView ──▶ instagram.com
                     │  ├── bundled WebExtension ──▶ webRequest host blocking
                     │  ├── content script (MAIN world) ──▶ feed-data filtering
                     │  └── native messaging ◀── page → host bridge
```

- **`core/Urls.kt`** — URL predicates and deep-link extraction. Pure, unit-tested.
- **`data/Settings.kt`** — `AppSettings` + a `StateFlow`-backed store.
- **`web/WebEngine.kt`** — the one long-lived `GeckoView` and `GeckoSession`, the
  navigation/bridge delegates, and the bundled extension.
- **`assets/intendgram_ext/`** — the WebExtension that does the blocking:
  - `background.js` — cancels requests to ad/tracker hosts and Instagram's own
    telemetry paths (`webRequest`).
  - `relay.js` — isolated-world content script; carries messages between the page
    and the host.
  - `bridge.js` + `intendgram.js` — MAIN-world content script; strips sponsored
    and suggested posts from the feed's own response data and defuses app nags.
- **`ui/`** — the Compose chrome, Settings and About screens.

One `GeckoView` lives for the whole process, owned by the `Application`; the
activity attaches it and never recreates it. Only the main process builds it —
GeckoView's own content processes share `Application.onCreate`, so the app
guards on the process name rather than forking a nested engine.

## Repo layout

```
app/src/main/java/dev/intendgram/   Kotlin sources
app/src/main/assets/intendgram_ext/ bundled WebExtension (blocker + page script)
app/src/test/                       unit tests
docs/                               GitHub Pages site
pseudo-plan/                        plans, notes and drafts (not shipped)
.github/workflows/                  CI: lint, test, build, verify, publish
```

## Licence

MIT — see [LICENSE](LICENSE).

Built by [kainatquaderee](https://github.com/kainatquaderee).
