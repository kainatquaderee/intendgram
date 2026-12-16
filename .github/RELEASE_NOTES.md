# Intendgram 0.1.0

First release. Instagram in a fast, ad-free Android shell.

- **Ad & tracker blocking** — third-party ad/tracker hosts rejected before they
  load, plus Instagram's own telemetry paths.
- **Feed-post filtering** — "Sponsored", paid partnerships and "Suggested for
  you" removed inside the feed.
- **One clean header** — slim native bar (back / forward / refresh / home /
  menu) replaces Instagram's own.
- **No app nags** — "Open in app" / "Get the app" / store deep links hidden and
  defused.
- **Mostly vanilla Instagram** — no background playback, no reimagined feed.

Sign in on Instagram's own login page; the session stays in the app's WebView.

## Install

```sh
adb install -r Intendgram-v0.1.0.apk
```

Android 8.0 (SDK 26) or newer. One universal APK, ~10 MB, signed with APK
Signature Scheme v2 and v3.

Intendgram is an independent client and is not affiliated with, endorsed by, or
connected to Instagram or Meta Platforms, Inc.
