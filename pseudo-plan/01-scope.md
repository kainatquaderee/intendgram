# Scope decision (user, this turn)

> "fast ship okay? no mistake. and this one has not much features. no need for
> background play etc... keep mostly vanilla instagram only change ux a bit, add
> blocker, remove instagram branding..."

So Intendgram is:
- **Vanilla Instagram web**, wrapped. No reimplementation, no native feed/reels/
  player, no background playback, no download manager, no offline. The page does
  everything; we only surround it.
- **Ad blocker**: host blacklist + telemetry path rules + injected `intendgram.js`
  that hides first-party "Sponsored" / "Suggested" feed posts.
- **Light UX changes**:
  - Our own minimal native top bar (back / forward / refresh / home / menu).
  - Hide Instagram's own top header/wordmark (`hideInstagramChrome`, default on)
    so the app has one header — ours — instead of two. Toggleable in Settings in
    case a layout change ever makes the heuristic wrong.
  - Progress bar under the bar; pull-free, no gestures.
- **Remove Instagram branding** from the shell: our name, our icon, our theme.
  (The page is still Instagram; we just don't add its name to the chrome.)

## Deliberately dropped (was in the earlier, bigger plan)
- No bottom bar (Instagram has its own; a second one is noise).
- No settings beyond: ad block on/off, hide sponsored, hide suggested, hide IG
  header, keep screen on, clear Instagram data, open external links.
- No `okhttp` / `media3` / `exoplayer` deps. Nothing native to play.
- No KFC (user call), no native "You"/Downloads/Accounts screens.

## "no mistake" checklist before ship
- Login flow not broken (facebook.com kept internal, third-party cookies on).
- Ad responses are empty-200 with correct CORS, never `null`.
- One WebView, never recreated; survives rotation via configChanges.
- Release packaging fails loudly with no key (same guard as wetubeZero).
- `assembleDebug` green + installs + errors in logcat checked.
