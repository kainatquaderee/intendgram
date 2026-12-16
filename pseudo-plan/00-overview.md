# Intendgram — plan / pseudo-notes

Scratch space for design, pseudocode and decisions. Not shipped, not documentation
for users. Read top-to-bottom; newest notes are appended per file.

## What this is
Intendgram = an Android client that wraps **Instagram web** (`instagram.com`) in the
system `WebView`, with **native Compose chrome** around it. Ad-free, fast, minimal.

Reuses the wetubeZero recipe (Kotlin + Compose, single universal APK, one long-lived
`WebView`, JS bridge + native chrome). Different target, so the page script, ad rules
and chrome are all retuned for Instagram. No KFC for this project (user call).

## Files (planned)
```
settings.gradle.kts / build.gradle.kts / gradle.properties / local.properties
gradle/wrapper/*        (copied verbatim from wetubeZero — Gradle 8.13)
app/build.gradle.kts    namespace+applicationId dev.intendgram, v0.1.0 (code 1)
app/src/main/AndroidManifest.xml
app/src/main/assets/
    intendgram.js         injected @document-start page script (ad-killer + bridge)
    adblock_hosts.txt     host blacklist for shouldInterceptRequest
app/src/main/java/dev/intendgram/
    IntendApp.kt          Application; owns Settings + AdBlocker singletons
    MainActivity.kt       ComponentActivity; edge-to-edge; deep links; setContent
    core/Urls.kt          URL predicates + deep-link extraction (pure, unit-tested)
    data/Settings.kt      SharedPreferences + StateFlow store
    ui/theme/Theme.kt     IGPalette + darkColorScheme + Typography
    ui/App.kt             IGRoot: top bar, progress, menu, screen routing
    ui/Common.kt          ZeroCard/SettingGroup/SettingRow/... widgets
    ui/settings/SettingsScreen.kt
    ui/AboutScreen.kt
    web/AdBlocker.kt      host + path blocking, empty-200 CORS-aware response
    web/WebBridge.kt      @JavascriptInterface post/getSettings/bridgeVersion
    web/WebEngine.kt      the single WebView + client/chrome + command bus
pseudo-plan/            this folder
docs/                   GitHub Pages site
README.md
.github/workflows/android.yml
```

## Why these choices
- **One long-lived WebView**: Instagram web is a heavy React SPA; tearing it down and
  rebuilding it on every navigation/cfg-change is the single biggest jank source. One
  WebView, parked with `.alpha(0f)` when a native screen covers it, never detached.
- **document-start injection** (`WebViewCompat.addDocumentStartJavaScript`): runs before
  any page script, so sponsored-post hiding is installed before the feed paints.
- **Empty-200 ad responses, not null**: `shouldInterceptRequest` returning null = "do the
  real request". To actually kill a request we must return a synthetic empty 200, and echo
  the caller Origin so credentialed cross-origin fetches can read it (CORS).
- **No okhttp / media3 / exoplayer**: nothing native to play or download. Smaller APK,
  faster cold start.

## Instagram-specific notes
- Mobile UA → Instagram serves the mobile web app (`www.instagram.com`). Bottom nav is
  Instagram's own; we do **not** draw a native bottom bar (avoids double chrome).
- Sponsored posts are **first-party** (served from instagram.com CDN) so a host blacklist
  cannot catch them. They are killed in `intendgram.js` by scanning feed `<article>`s for
  the "Sponsored" / "Suggested for you" / "Paid partnership" label and hiding the article.
- Third-party trackers/ads (doubleclick, adnxs, google-analytics, …) are host-blocked.
- Login: Instagram web needs auth for most surfaces; WebView cookies are persistent so
  the user logs in once. `setAcceptThirdPartyCookies(true)` + a browser-like UA keep the
  login flow from looping.
- Do **not** block `facebook.com`/`fbcdn.net` wholesale — Instagram web uses Meta infra
  for assets/GraphQL; blanket-blocking breaks the feed.

_(Details per subsystem in `01-web-engine.md`, `02-adblock.md`, `03-ui.md`.)_
