# Instagram vs Intendgram feature parity

Status legend: ✅ native/intendgram implementation · 🌐 Instagram web UI in GeckoView (vanilla) · ⚠️ web limitation.

| Instagram feature | Intendgram | Where / notes |
|---|---|---|
| Home feed | ✅ 🌐 | GeckoView; data-layer ad stripping in `intendgram.js` |
| Stories viewer | ✅ | `Urls.isImmersive` fullscreen + native back/close overlay |
| Reels viewer | ✅ | pluralized reel links, swipe-down dismiss |
| Explore + Search | ✅ | bottom tab + native header search icon → `/explore/` + `focusSearch` cmd |
| Create post (photo/video) | ✅ | desktop Create composer overlay (`engine.openComposer`) |
| Create story/reel | 🌐 | desktop Create modal (same composer); Story/Reel options where web offers them |
| Camera capture | ✅ | header menu "Take photo" → system camera → composer share flow; `onFilePrompt` also honors `Capture` |
| Share into Intendgram | ✅ | `ACTION_SEND`/`SEND_MULTIPLE` image/video → staged into composer |
| Direct messages | 🌐 ✅ | `/direct/inbox/` + native header messages icon + unread badge |
| Notifications / activity | 🌐 ✅ | `/accounts/activity/` + native header icon + unread badge + web push bridge |
| Web push notifications | ✅ | Gecko `WebNotificationDelegate` → Android notification channel, actions/taps. Verified on device 2026-12-21: tap/action intent → `WebNotifications.handleIntent` → `WebNotification.click()` → page `click`/`close` handlers fire and the shade entry clears. Caveat: Gecko does not propagate the action id, so the page sees `e.action === undefined` (Gecko limitation, not ours). |
| In-page Share / Copy link | ✅ | `navigator.share`/`canShare`/`clipboard.writeText` bridged to host |
| Like / comment / save/follow | 🌐 | Instagram web UI |
| Double-tap like | ✅ | `intendgram.js` heart animation + native haptic |
| Pull to refresh | ✅ | touch gesture in `intendgram.js` |
| Long-press links/media | ✅ | `ContextMenuSheet`: open/copy/share; save/share image & video |
| Save image/video to gallery | ✅ | `WebShare` → MediaStore `Pictures/Intendgram`, `Movies/Intendgram` |
| External link handling | ✅ | in-app browser overlay (own GeckoView) or system browser setting; `l.instagram.com` shim unwrapped |
| Captcha/sign-in hosts | ✅ | kept in main view (`Urls.isCaptcha` / `isSignIn`) |
| Multi-account | ✅ | per-account `GeckoSession` + `contextId`, AccountSwitcherSheet |
| Profile view/edit | 🌐 | Instagram web profile/settings routes |
| Settings hub | ✅ | native hub opening Instagram web settings routes + app settings |
| Notifications/activity screens | 🌐 ✅ | web routes, native entry points |
| Launcher shortcuts | ✅ | Home/Explore/Reels/Messages |
| Deep links / share text links | ✅ | `MainActivity` `ACTION_VIEW` / `ACTION_SEND` |
| Dark mode | ✅ | forced dark Gecko `preferredColorScheme` + dark Compose theme |
| Keep screen on while playing | ✅ | `mediaPlaying` + setting |
| File picker | ✅ | `content://` copied to cache + `Uri.fromFile` |
| Story replies / DMs media | 🌐 | web DM media picker uses same file prompt fix |
| Voice notes / live / notes / shop | ⚠️ | Instagram web doesn't implement these; out of scope for web wrapper |

## Deliberate non-goals
No native feed/player/DM reimplementation, no offline mode, no download manager UI, no background playback.
