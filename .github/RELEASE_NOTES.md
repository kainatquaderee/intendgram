# Intendgram 0.2.8

Instagram in a fast, ad-free Android shell.

## What's new in 0.2.8

- **Download pill under every photo post** — each feed photo now gets a visible
  pill button right under the post that saves that post's best-quality image.
- **Download buttons in the header and viewer** — a download icon in the native
  header (next to search/notifications/messages) and a top-right download button
  in the fullscreen post/reel/story viewer.
- **Long-press download** — the context sheet always offers "Download photo"
  alongside "Save image".

## 0.2.7

Instagram in a fast, ad-free Android shell.

## What's new in 0.2.7

- **Photo download** — save any Instagram photo straight from the header menu
  ("Download photo") or long-press context sheet. The page resolves the
  best-quality original, strips Instagram's thumbnail/transform params, and
  handles http, `data:` and blob-backed images.
- **Faster, smoother feed** — larger disk/memory/media caches, more bfcache
  viewers and parallel connections, HTTP/2, WASM baseline JIT, media suspended
  for background sessions, and page cleanup that pauses while hidden.

## 0.2.6

- **More reliable unread badges** — the native header's activity and message
  counts now also understand labels like "5 unread" and "3 new notifications",
  not just bare numbers.
- **Notification routing verified on device** — taps and action buttons on web
  notifications reach the page's click/close handlers and clear the Android
  notification.

## 0.2.5

Instagram in a fast, ad-free Android shell.

## What's new in 0.2.5

- **Ad-free desktop overlay** — the desktop Create/composer overlay now filters
  sponsored posts from preloaded/SSR JSON, `fetch()` responses and parsed JSON,
  not just XHR, so no ads appear behind the composer.
- **More reliable cleanup** — ad edges are recognized even when they carry only
  an `ad` node without the usual `ad_id`/`explore_story` markers.

## 0.2.4

- **Share photos and videos into Intendgram** — use Android's share sheet from
  any gallery or app and the Create composer opens with the media attached.
- **Take photo** — a header menu action launches the system camera and feeds the
  shot straight into the composer.
- **Web push notifications** — Instagram notifications now arrive through a
  native Android channel with action buttons and tap routing back to the page.
- **Unread badges and header search** — the native header's activity and message
  icons show unread counts, and the search icon opens Explore with the search
  box focused.
- **In-page Share and Copy** — `navigator.share` and clipboard writes are bridged
  to native Android sharing and clipboard.
- **Video context actions** — long-press a video to share or save it to the
  gallery, alongside the existing image and link actions.

## 0.2.3

- **Instagram-style in-app browser** — external links now open in a built-in
  browser overlay with back/forward, refresh, share, open-in-system-browser and
  an optional desktop mode. Sign-in and CAPTCHA flows still stay in the main view.
- **Create / upload composer** — the Create tab opens Instagram's desktop
  composer in the overlay, so posting photos from the device works.
- **Fixed device uploads** — picked images/videos are copied into app cache
  before handoff, fixing GeckoView's `NS_ERROR_FILE_UNRECOGNIZED_PATH` failure.
- **Immersive post/reel/story viewer** — native bars hide for full-screen media,
  with a native back/close button, swipe-down dismiss, and horizontal swipe
  between creator-grid posts; reel tiles open in the proper reel viewer.
- **Faster loading** — tuned Gecko disk/memory/media caches, preconnect and
  speculative connection hints, bfcache, decode-immediately, and forced dark
  rendering.
- **Gestures & extras** — pull-to-refresh, double-tap to like with heart
  animation + haptic, long-press haptic context menu, keep screen on while
  video plays, copy-link action, and Home/Explore/Reels/Messages launcher
  shortcuts.

## 0.2.2

- **Native bottom navigation** — Home, Explore, Reels, Create and Profile tabs
  in a fixed bottom bar. Instagram's own web bottom bar is hidden so the two
  never stack.
- **Messages and Notifications in the header** — the heart opens Activity and
  the paper-plane opens Direct messages, straight from the top bar.
- **Account switching** — multiple signed-in accounts, each in its own isolated
  engine session. Switch, add, or remove from the account sheet; an account's
  session state never leaks into another.
- **Native Settings and activity hub** — a searchable native screen mirroring
  Instagram's settings categories; rows open the real Instagram setting page.
- **Long-press context menu** — copy/open/share/save links and images from the
  page with a native sheet, plus native share and save-to-gallery.
- **File uploads & permissions** — the create flow's file picker, camera and
  microphone prompts are wired to Android's picker and runtime permissions.
- **System-bar insets fixed** — native screens (settings hub, about, sheets)
  no longer draw under the status bar.

## 0.2.1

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
adb install -r Intendgram-v0.2.4.apk
```

Android 8.0 (SDK 26) or newer. One universal APK — every architecture, ~244 MB,
signed with APK Signature Scheme v2 and v3.

Intendgram is an independent client and is not affiliated with, endorsed by, or
connected to Instagram or Meta Platforms, Inc.
