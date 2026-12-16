# Intendgram 0.1.2

Instagram in a fast, ad-free Android shell.

## What's new in 0.1.2

- **Every "Ad" post is now removed.** The first pass missed ads whose header has
  no profile link and whose label sits deep in the markup. The filter now finds
  the marker by where it sits (the thin header strip at the top of the post),
  so those ads are caught too.
- **No false positives.** A user whose handle is literally "ad", or a caption
  that just reads "ad", is left alone — the marker is only removed when it is a
  plain header label, not a link or a caption.

## Everything else

- **Ad & tracker blocking** — third-party ad/tracker hosts rejected before they
  load, plus Instagram's own telemetry paths.
- **Feed-post filtering** — "Ad", "Sponsored", paid partnerships and
  "Suggested for you" removed inside the feed.
- **One clean header** — slim native bar (back / forward / refresh / home /
  menu) replaces Instagram's own.
- **No app nags** — "Open in app" / "Get the app" / store deep links hidden and
  defused.
- **Mostly vanilla Instagram** — no background playback, no reimagined feed.

Sign in on Instagram's own login page; the session stays in the app's WebView.

## Install

```sh
adb install -r Intendgram-v0.1.2.apk
```

Android 8.0 (SDK 26) or newer. One universal APK, ~10 MB, signed with APK
Signature Scheme v2 and v3.

Intendgram is an independent client and is not affiliated with, endorsed by, or
connected to Instagram or Meta Platforms, Inc.
