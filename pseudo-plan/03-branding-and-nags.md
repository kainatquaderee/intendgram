# Hostile-to-the-page notes: branding & app nags

User: *"remove any promotion to open in instagram app, open instagram lite etc...
dont let people know this is a webversion"*.

Three places handle this:

## 1. In the page — `intendgram.js`
- `hidePromos()`: exact-text match on the nag labels ("Open in app", "Get the app",
  "Install app", "Continue in app", …), then hides the surrounding link/button
  (or the small parent bar). Uses `hideSoft` so it is NOT counted as a blocked ad.
- `blockAppHandoff` (capture-phase `click`): `preventDefault`s anchors whose href is
  `instagram://…`, `intent://…`, `market://…`, or a Play/App-Store link **for the
  Instagram app**, so a tap cannot launch Instagram or the store.
- Runs from `sweep()` (on every mutation) and on a 2s interval, because Instagram
  re-injects these bars after client-side navigation.

## 2. In the engine — `WebEngine.shouldOverrideUrlLoading`
- `instagram://`, `intent://`, `market://` are **swallowed** (`return true`, no
  navigation, no external launch). Previously `intent:` was routed to
  `ACTION_VIEW`, which would have opened the Instagram app if installed.
- `NON_WEB_SCHEMES` no longer contains `intent`/`market`.

## 3. Not giving the web away
- Custom **mobile Chrome UA** (`.settings.userAgentString`) — no `; wv` token, so
  Instagram's webview sniffing doesn't trip the worst of its nags in the first place.
- No URL bar, no "web" wording anywhere in our chrome or About.
- `hideInstagramChrome` removes Instagram's own header so the app reads as one
  product, not a page in a frame.

## Not done (deliberately)
- We do not fake `navigator`/client-hint fingerprints beyond the UA. Over-forging
  them risks breaking Instagram's own scripts for no user-visible gain.
- We do not strip `X-Requested-With` (WebView adds it internally; no public API to
  remove it, and Instagram's UI does not key off it).
