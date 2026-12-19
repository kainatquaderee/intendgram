# Intendgram 0.2.1

Instagram in a fast, ad-free Android shell.

## What's new in 0.2.1

- **Sign-in captcha works in-app again.** Instagram's reCAPTCHA widget renders
  inside GeckoView instead of being bounced to the external browser. Subframes
  (captcha checkboxes, OAuth embeds) are never sent to another app or the system
  browser anymore; captcha popups load in the same view.
- **Meta login/captcha endpoints unblocked.** `connect.facebook.net` and
  `graph.facebook.com` were removed from the host blocklist so Meta auth and
  captcha flows can load normally.

## 0.2.0

- **A new engine: Mozilla GeckoView.** Intendgram no longer rides on the system
  WebView. It ships Mozilla's GeckoView engine — the same engine behind Firefox
  for Android — inside the APK, so the engine is ours to update and no longer
  varies with whatever WebView a device happens to have.
- **Video plays again.** Many posts used to fail with "Sorry, we're having
  trouble playing this video": the system WebView opened a hardware video decoder
  per preloaded post, hit the chip's concurrent-decoder limit, and had no software
  fallback. GeckoView brings its own media stack — including a software decoder —
  so those posts play.
- **The same ad-free feed.** Ads and Reels ad units are still removed at the data
  layer: nothing is hidden after the fact, so there are no blank stretches on a
  hard fling.
- **Everything else is unchanged** — one clean native header, no app nags, dark
  only, and you log in on Instagram's own page.

## Everything else

- **Ad & tracker blocking** — third-party ad/tracker hosts rejected before they
  load, plus Instagram's own telemetry paths.
- **Feed-post filtering** — "Ad", "Sponsored" and "Suggested for you" stripped
  from the feed data before they render.
- **One clean header** — slim native bar (back / forward / refresh / home /
  menu) replaces Instagram's own.
- **No app nags** — "Open in app" / "Get the app" / store deep links hidden and
  defused.
- **Mostly vanilla Instagram** — no background playback, no reimagined feed.

Sign in on Instagram's own login page; the session stays in the app's private
browser store.

## Install

```sh
adb install -r Intendgram-v0.2.1.apk
```

Android 8.0 (SDK 26) or newer. One universal APK — every architecture, ~244 MB,
signed with APK Signature Scheme v2 and v3.

Intendgram is an independent client and is not affiliated with, endorsed by, or
connected to Instagram or Meta Platforms, Inc.
