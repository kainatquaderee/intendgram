# Intendgram 0.1.3

Instagram in a fast, ad-free Android shell.

## What's new in 0.1.3

- **Ads are now removed before they render.** Instagram's ads arrive inside the
  same feed data as normal posts, so the old build hid the *rendered* ad post.
  That hid the ad but also confused Instagram's scrolling feed — a hard fling
  could leave the screen blank. The client now drops ad entries straight out of
  the incoming feed/reels data, so an ad never enters the feed at all. No hiding,
  no blank feed.
- **Reels ads are gone too.** Ad units injected into Reels are stripped the same
  way, at the data layer.
- **No blank stretches.** Verified across repeated hard flings: the feed keeps
  mounting posts all the way down.

## Everything else

- **Ad & tracker blocking** — third-party ad/tracker hosts rejected before they
  load, plus Instagram's own telemetry paths.
- **Feed-post filtering** — "Ad", "Sponsored" and "Suggested for you" removed.
- **One clean header** — slim native bar (back / forward / refresh / home /
  menu) replaces Instagram's own.
- **No app nags** — "Open in app" / "Get the app" / store deep links hidden and
  defused.
- **Mostly vanilla Instagram** — no background playback, no reimagined feed.

Sign in on Instagram's own login page; the session stays in the app's WebView.

## Install

```sh
adb install -r Intendgram-v0.1.3.apk
```

Android 8.0 (SDK 26) or newer. One universal APK, ~10 MB, signed with APK
Signature Scheme v2 and v3.

Intendgram is an independent client and is not affiliated with, endorsed by, or
connected to Instagram or Meta Platforms, Inc.
