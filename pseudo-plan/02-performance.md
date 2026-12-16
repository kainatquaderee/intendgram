# Performance notes — what we cache, and why

Build a wrapper, keep it fast. Nothing here is clever; the wins are all "do the
expensive thing once".

## WebView (the whole app is this object)
- **One WebView for the process**, created in the engine constructor, never
  destroyed until the activity is really finishing. Recreating it (rotation,
  navigation) is the single biggest jank source on a React app like Instagram.
- `cacheMode = LOAD_DEFAULT` — WebView's own HTTP cache serves repeat assets
  (bundles, avatars, fonts) from disk without a round trip. Not
  `LOAD_CACHE_ELSE_NETWORK`: the feed must be fresh.
- `setOffscreenPreRaster(true)` — rasterises offscreen content ahead of scroll,
  which is what makes an infinite image feed feel smooth.
- `setDomStorageEnabled(true)` — Instagram keeps client state in
  localStorage/IndexedDB; losing it means re-fetching and re-hydrating.
- Persistent cookies (`CookieManager.acceptCookie` + `flush()`), so login and
  session survive cold starts instead of forcing a web login every launch.
- `setLayerType(LAYER_TYPE_HARDWARE)` explicitly.
- Zoom/form-autofill/JS-window features left off — each is work the page never
  uses here.
- No `setBlockNetworkImage` — images are the product.

## Our own code
- Injected script read from assets **once** (`by lazy`), not per navigation.
- Ad host set read from assets **once** (`by lazy`), as a `HashSet` → O(1)/O(labels)
  lookups inside `shouldInterceptRequest`, which runs on a hot background thread.
- Blocked-request response reuses a single zero-length `ByteArray`; header maps are
  built per call (tiny, and WebView may retain them).
- Settings → page JSON is cached and only rebuilt when `AppSettings` actually
  changes (the engine collects the `StateFlow` and pushes on change), not on every
  page event.
- `Roboto`/theme colours are constants; no per-frame allocation in the chrome.
- Progress reported as an `Int` flow; the bar recomposes only on change.

## Deliberately NOT done
- No `LOAD_CACHE_ELSE_NETWORK`, no page-prefetch/background loads (battery, and
  Instagram is already aggressive about fetching).
- No service worker / offline layer — Instagram web has its own.
- No third-party HTTP client (okhttp) — nothing native fetches.

## The zero-height layout viewport (the "blank login page" bug)

Symptom: Instagram's feed and login rendered **blank** while its fixed-position
splash survived. `innerHeight` read the real height (715) but every `100vh` /
`100%` / `html`/`body` box measured **0**, and the Bloks `#mount` stayed 0-tall.

Cause: Chromium's `AwLayoutSizer` calls
`setForceZeroLayoutHeight(layoutParams.height == WRAP_CONTENT)` on every size or
parameter change (`AwContents.AwLayoutSizerDelegate` →
`AwLayoutSizer.updateLayoutSettings`). A WebView whose own `layoutParams.height`
is `WRAP_CONTENT` therefore forces a **0-height initial containing block**, which
disables the viewport meta — every `vh`/percent-sized root collapses. Compose's
`AndroidView` drops the view into a plain `ViewGroup` whose
`generateDefaultLayoutParams()` is exactly `WRAP_CONTENT × WRAP_CONTENT`, so the
view started life wrap-content and latched the zero viewport.

Fix (two parts, both in `WebEngine`):
- `FillWebView` overrides `setLayoutParams` to coerce any `WRAP_CONTENT` width or
  height to `MATCH_PARENT` before Chromium can read it; the initial params are set
  to `MATCH_PARENT × MATCH_PARENT` up front.
- `load(url)` is deferred through a `pump` `Runnable` that waits until the view is
  `isAttachedToWindow` and measured (`width > 0 && height > 0`) before the first
  `loadUrl`, so the first navigation never begins against a 0-sized container
  (the activity calls `engine.load(...)` in `onCreate`, before `setContent`).

Tuning knobs (`useWideViewPort`, `loadWithOverviewMode`, hardware layer) can be
A/B'd on device via `webflags.txt` in the app's external files dir; read only in
debug builds (`debugFlags()`), so releases ignore it.

