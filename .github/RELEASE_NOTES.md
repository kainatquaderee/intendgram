# Intendgram 0.1.1

Instagram in a fast, ad-free Android shell.

## What's new in 0.1.1

- **Ads labelled "Ad" are now removed.** Instagram stopped printing "Sponsored"
  on most ads and now shows a bare **"Ad"** in the post header. That label is
  matched now, so those posts disappear like the rest.
- **Late labels are caught.** Instagram often mounts a post first and fills in
  its "Ad" / "Sponsored" label as text afterwards. The filter watches text
  changes too, and re-sweeps the feed periodically, so a delayed label no longer
  slips through.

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
adb install -r Intendgram-v0.1.1.apk
```

Android 8.0 (SDK 26) or newer. One universal APK, ~10 MB, signed with APK
Signature Scheme v2 and v3.

Intendgram is an independent client and is not affiliated with, endorsed by, or
connected to Instagram or Meta Platforms, Inc.
