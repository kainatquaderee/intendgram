# AGENTS.md

Intendgram = a thin native shell around **instagram.com** (Kotlin + Jetpack Compose,
single universal APK, one long-lived web-engine view, a page↔host bridge, and an
ad/tracker blocker). Not affiliated with Instagram or Meta.

## Commands

```sh
./gradlew :app:assembleDebug            # debug APK (release applicationId, debug key)
./gradlew :app:testDebugUnitTest        # unit tests
./gradlew :app:testDebugUnitTest --tests 'dev.intendgram.core.UrlsTest'   # one test class
./gradlew lintDebug                     # lint (abortOnError = true)
./gradlew :app:assembleRelease          # release APK — needs a signing key, see below
```

- Local JDK 17 is fine; CI builds on JDK 21. Do **not** override `JAVA_HOME`.
- SDK path comes from `local.properties` (`sdk.dir=…`, git-ignored). This working copy
  has `platforms;android-36` + `build-tools;36.0.0` (and `35.0.0`).
- `:app:dependencies`, `--dry-run`, and `tasks` do **not** download AARs. To force a real
  fetch use `:app:assembleDebug` (or `--configuration debugRuntimeClasspath` is only a
  resolution check, not a download).
- `apksigner` / `aapt2` / `zipalign` live under `<sdk>/build-tools/<ver>/`.

## Versioning — bump in TWO places or CI fails

`.github/workflows/android.yml` sets `INTENDGRAM_VERSION_NAME` / `INTENDGRAM_VERSION_CODE`
and its APK assertions compare those against the packaged manifest. A bump that touches
only one of:

- `app/build.gradle.kts` → `versionCode` / `versionName`
- `.github/workflows/android.yml` → `INTENDGRAM_VERSION_NAME` / `INTENDGRAM_VERSION_CODE`

…fails the build. Also keep in sync by habit (not enforced): `docs/index.html` badge,
`README.md` install line, `.github/RELEASE_NOTES.md`.

## Signing

- Local key: git-ignored `keystore.properties` (points at `release.jks`, alias `intendgram`).
- CI: `INTENDGRAM_KEYSTORE_BASE64` + `_PASSWORD` / `_KEY_ALIAS` / `_KEY_PASSWORD` secrets.
- Env-var fallbacks: `INTENDGRAM_KEYSTORE_PATH` / `_PASSWORD` / `INTENDGRAM_KEY_ALIAS` /
  `INTENDGRAM_KEY_PASSWORD`.
- A release build **refuses to package** without a key (pass `-PallowDebugSigning=true`
  only for a throwaway). Signed with APK Signature Scheme v2+v3. **Never lose `release.jks`**
  — the same key must sign every update.

## CI notes

- Both the debug and release verification steps assert `extractNativeLibs == "true"`:
  GeckoView loads `libxul.so` from disk, so `packaging.jniLibs.useLegacyPackaging = true` is
  required. Both also assert 16 KB page alignment; the release job additionally fails on a
  `CN=Android Debug` signer.
- The workflow installs `platforms;android-36` / `build-tools;36.0.0` to match `compileSdk`.
- Publishing runs only for `v*` tags and only when signing secrets exist. The debug APK is
  always built and uploaded.
- **Stale resource cache gotcha:** after renaming a `res/` directory, `processDebugResources`
  can fail with `AAPT: error: resource … not found` even though the file exists. It is the
  incremental merge cache, not the tree: `rm -rf app/build/intermediates/merged_res
  app/build/intermediates/packaged_res` then rerun with `--rerun-tasks`.
- Lint runs with `abortOnError = true`, so `./gradlew lintDebug` must be green before CI is.
  `LocalContext.current as? Activity` is now an error — use `LocalActivity.current`, and
  any `@UiThread`-only GeckoView setter reached from a `GeckoResult` callback must be posted
  to the main `Handler`.

## Architecture (non-obvious wiring)

```
MainActivity ─▶ IntendgramRoot (Compose chrome)
                    │
                    ▼
                WebEngine ── GeckoView ──▶ instagram.com
                    ├── bundled WebExtension ──▶ webRequest host blocking
                    ├── MAIN-world content script ──▶ feed-data filtering
                    └── native messaging ◀── page → host bridge
```

- **One `GeckoView` for the whole process**, lazily created by `WebEngine.view(ctx)` and
  owned by the `Application` singleton (`IntendApp`). The activity attaches it and never
  recreates it; rotation is absorbed by the activity's `configChanges`. Recreating it is the
  biggest jank source.
- **Multi-account = one `GeckoSession` per account slot**, each with its own Gecko
  `contextId` (`CONTEXT_ID` default, `"$CONTEXT_ID-$accountId"` otherwise) and persisted in
  SharedPreferences `"intendgram_accounts"`. Only the active slot's session is attached to
  the single `GeckoView`; switching accounts swaps the session (`setSession`).
- Native **5-tab bottom nav** (`ui/BottomNav.kt`) is driven by the active session URL via
  `tabFor(url, username)`; Instagram's own bottom bar is hidden by `hideBottomNav()` in
  `intendgram.js`. Tapping the active tab sends `tabTap` over the port (scroll-to-top, or
  reload feed on `/`). Launcher static shortcuts in `res/xml/shortcuts.xml` open
  Home/Explore/Reels/Messages via deep links.
- **Only the main process may build it.** GeckoView declares its own `android:process=":…"`
  services and Android runs `Application.onCreate` in each, so `IntendApp.onCreate` returns
  early unless `isMainProcess()`. Without that guard the child processes build nested runtimes
  and the main process is **SIGKILLed within ~6 s**. Use `Application.getProcessName()`
  (static, API 28+); the Kotlin `processName` property does not resolve.
- `WebEngine.view(ctx)` lazily creates the single `GeckoView` and is attached with
  `AndroidView(factory = { engine.view(it) })` using the **Activity** context. Passing the
  `Application` context NPEs inside `attachWindowInsetsListener` (it needs the Activity window),
  so `ui/App.kt` takes `LocalActivity.current`.
- `IntendApp` owns `settings: SettingsStore` and `engine: WebEngine`. `IntendApp.onCreate`
  registers `WebNotifications` on the `GeckoRuntime`. `MainActivity` wires deep links
  (`ACTION_VIEW` / `ACTION_SEND text/plain` via `core/Urls.kt`), inbound image/video shares
  (`ACTION_SEND`/`SEND_MULTIPLE`), notification taps, camera capture, and lifecycle
  (`onHostStarted/Stopped/Destroyed`; `onHostDestroyed` only when `isFinishing`).
- **Inbound share & camera**: shared images/videos are staged into `cacheDir/picks` and opened
  in the desktop composer overlay with one-shot `cmd="share"`. `intendgram.js` `openShare()`
  clicks Create and then either builds `File` objects from bytes sent over the port
  (`WebEngine.sendSharedFiles`, ≤40 MB) or lets the hidden file input open the prompt, which
  `onFilePrompt` satisfies from `pendingShared`. Camera uses FileProvider `cacheDir/camera` +
  `TakePicture` → `openShared`. `copyToPickCache` derives MIME/extension from path/`DISPLAY_NAME`
  when the resolver returns null.
- **Web notifications**: `web/WebNotifications.kt` creates channel `web_notifications`, bridges
  `WebNotificationDelegate` (permission prompts only for internal Instagram origins, Android
  `POST_NOTIFICATIONS` on API 33+) with actions and tap intents. Device-verified: tap/action
  intent → `handleIntent` → `WebNotification.click()` → page `click`/`close` handlers fire.
  Gecko drops the action id, so the page always sees `e.action === undefined`.
- **Header extras & page bridges**: `intendgram.js` reports unread `badges` (activity/messages)
  → `WebEngine.activityBadge`/`messageBadge` StateFlows rendered on the header icons (parses
  numbers, plus labels like "5 unread" / "3 new notifications"); header
  search calls `openSearch()` (`/explore/` + `focusSearch`). `installWebBridges` shims
  `navigator.share`/`canShare` and `Clipboard.writeText` to host `share`/`copy` messages.
- **There is no `evaluateJS`.** `GeckoSession` cannot run script from the host, so host→page
  commands go over WebExtension native messaging (`Port.postMessage`). The page exposes
  `window.Intendgram.post/getSettings/bridgeVersion`; page→host messages are JSON
  `handle(type=ready|blocked|log)`; host→page commands go through `window.__ig.cmd({cmd,arg})`.
  Settings are pushed as `{"hideSponsored","hideSuggested","hideChrome"}` whenever
  `AppSettings` changes.
- `core/Urls.kt` (`INTERNAL_HOSTS`, `isRoot`, `isExternal`, `isCaptcha`, `isSignIn`,
  `isImmersive`, `firstLink`) is pure and the only unit-tested code (`app/src/test/…/UrlsTest.kt`).
  Keep it dependency-free.
- Dark-only theme; accent Instagram pink `#E1306C`; palette lives in `ui/theme/Theme.kt`.
- **In-app browser overlay**: external links open in an overlay `GeckoSession` owned by
  `WebEngine` (`InAppPage`, `inApp: StateFlow<InAppPage?>`), shown under `InAppBar` in `App.kt`
  in its own lazily created `GeckoView` (`engine.inAppView(ctx)`, attached over the main view
  only while `inApp != null`). Swapping sessions on the single main `GeckoView` and back left
  the overlay's pixels on screen until a reload, so the overlay must not share it; the main
  session stays active underneath and `closeInAppNow()` only deactivates the overlay session
  and clears `_inApp`. The overlay session reuses the account's `contextId`, can switch
  mobile/desktop UA+viewport, and has its own `InAppContent`/`InAppProgress`/`InAppNavigation`
  delegates and `InAppMessages` port delegate (settings + one-shot host command; ignores
  non-top frames and never writes account state). `openExternalLinks` settings toggle
  (default `false` = in-app browser) controls routing; CAPTCHA/sign-in hosts
  (`Urls.isCaptcha`/`Urls.isSignIn`) always stay in the main view. Main `load()`/`show(next)`
  also closes the overlay.
- **Desktop Create composer**: mobile Instagram web has no upload UI. The Create tab/button
  calls `engine.openComposer()`, which opens the overlay with desktop UA at
  `https://www.instagram.com/` and sends the one-shot `"create"` port command; `intendgram.js`
  `openCreate()` waits for and clicks the desktop sidebar create entry (`<a href="#">` with
  text containing "Create" / aria-label "Create" or "New post"), opening the "Create new post"
  modal (there is no working `/create/select/` URL — it redirects to the profile).
- **File picker**: GeckoView 153's `FilePrompt.confirm` only resolves `file://` / raw
  `com.android.externalstorage.documents` paths; MediaStore/Downloads document URIs fail with
  `NS_ERROR_FILE_UNRECOGNIZED_PATH`. `WebEngine.onFilePromptResult` copies each picked
  `content://` stream into `cacheDir/picks/pick_<ts>_<n>.<ext>` and confirms with
  `Uri.fromFile`, dismissing on copy failure. `MainActivity` wires the
  `ACTION_OPEN_DOCUMENT` launcher.
- **Settings hub**: native settings screen opens Instagram web settings routes; per-row
  "open in Instagram" actions go through `openSetting` (`clickLabel` on the page labels with a
  route fallback). Context menu (long-press) offers copy/open/share/save for links and
  image/video media via `WebShare` + FileProvider; haptics on long-press and double-tap like.
- **Immersive viewer**: `Urls.isImmersive(url)` covers `/p/<code>`, `/reel/<code>`,
  `/reels/<code>`, `/tv/<code>`, `/<user>/p|reel|tv/<code>`, `/stories/<user>/<id>`. In
  immersive mode `App.kt` hides the native top bar, bottom nav and system bars (transient-bars
  restore) and overlays a 40dp native back/close button (Close for stories, ArrowBack
  otherwise). Back exits the viewer; swipe-down dismisses reels/stories in page JS.
- **Creator grid**: singular `/reel/<code>/` clicks are rewritten to plural `/reels/<code>/`
  (page JS + `onLoadRequest`) so reels open in the reel viewer. Grid order is remembered in
  `sessionStorage["intendgram.grid"]`; horizontal swipe on `/p/<code>/` navigates to the
  neighbour (carousel pages excluded).
- **Page gestures & extras**: pull-to-refresh via touch handling; double-tap media like with
  heart animation + native haptic; keep-screen-on while a video plays (`mediaPlaying`);
  `isGlobalHeader` keeps profile `<header>`s intact while hiding only slim global bars
  (skips headers inside `<article>`, top ≥150, height ≤0/≥110, or containing followers/following
  links).
- **Caching/speed**: `assets/geckoview-config.yaml` is copied to `filesDir` on start when
  changed and passed to `GeckoRuntimeSettings.configFilePath`; it tunes disk/memory/media
  caches, bfcache for viewers, preconnect/speculative parallelism and decode-immediately.
  `preferredColorScheme(COLOR_SCHEME_DARK)` forces dark rendering.

## Instagram-specific rules (easy to get wrong)

- **Ads are filtered at the data layer, in `assets/intendgram_ext/intendgram.js`** (MAIN world),
  not by hiding DOM nodes. Hiding/removing a mounted feed `<article>` poisons Instagram's
  virtualized flex column and produces a **blank feed**. Strip ads from the *data* instead.
- The mobile build fetches its feed/reels GraphQL over **XMLHttpRequest, not `fetch`**; the
  script patches the `responseText`/`response` accessors (listener-order independent). The
  desktop overlay also loads data via preloaded/SSR JSON (`JSON.parse`, `__additionalDataLoaded`)
  and possibly `fetch()`, so those are filtered too.
- Ad locations: feed → `data.xdt_api__v1__feed__timeline__connection.edges[]`; reels →
  `data.xdt_injected_reels_units.ad_media_items[]`. Fast-gate markers: `ad_id`, `explore_story`,
  `"ad":` (an `ad` node can appear without the other markers).
- `intendgram.js` may use `display:none` **only** for Instagram's own top bar and app-promo
  nags — never on feed posts.
- **Do NOT block `facebook.com` / `fbcdn.net` / `facebook.net`** or `instagram.*.fna.fbcdn.net`
  — Instagram web uses Meta infra for assets and login; blanket-blocking breaks the feed and
  login. `background.js` blocks third-party ad/tracker hosts (host set kept byte-identical to
  the deleted `assets/adblock_hosts.txt`, 132 hosts) plus Instagram's own telemetry paths
  (`/ajax/bz`, `/logging_client_events`, `/api/v1/logging`). Under GeckoView a blocked request
  is just `{cancel: true}` from the `webRequest` listener — there is no synthetic response to
  fake (the WebView build's empty-HTTP-200-echoing-`Origin` trick is gone; returning nothing
  from the listener would mean "let it through"). Cancelled beacons may log benign CORS errors.
- **Use the engine's own UA** — `sessionSettings.userAgentMode(USER_AGENT_MODE_MOBILE)`.
  GeckoView already sends a mobile Firefox UA with no `GeckoView` token and no `; wv`, so no
  override is needed. App nags ("Open in app", "Get the app", store links) are hidden and their
  `instagram://` / `intent://` / `market://` handoffs swallowed. Don't reveal it's a web view.

## GeckoView engine (0.2.0)

Committed history up to tag `v0.1.3` is the system-`WebView` build. 0.2.0 replaces the engine
with **Mozilla GeckoView**, bundled inside the APK (so the engine is ours to update and no
longer varies with the device's WebView). It also fixes a video bug: many posts failed with
`Sorry, we're having trouble playing this video` because Chromium WebView opens a hardware
`MediaCodec` per preloaded video and exhausts the Qualcomm concurrent-decoder cap
(`No of concurrent codecs: 9`) with no software fallback. GeckoView ships its own media stack
(media3/ExoPlayer plus a software decoder), which sidesteps the cap.

- Pinned to **`org.mozilla.geckoview:geckoview:153.0.20260810162159`** (universal all-ABI,
  `MOZ_APP_VERSION` 153.0.4) — the newest GeckoView whose AAR metadata is `minCompileSdk=1`.
  154+ declares `minCompileSdk=37`, which AGP 9.0 cannot satisfy (it maxes at API 36.1).
  APK size is deliberately not optimised: universal debug ≈ **267 MB**, release ≈ **244 MB**.
- Toolchain: AGP **8.13.2**, Gradle wrapper **8.13**, Kotlin **2.4.21**, compileSdk/targetSdk
  **36**, minSdk 26, `packaging.jniLibs.useLegacyPackaging = true`.
  `maven.mozilla.org` is added in `settings.gradle.kts` (with
  `RepositoriesMode.FAIL_ON_PROJECT_REPOS` — add all repos there, never per-project). Kotlin 2.4
  removed `kotlinOptions{}`: set `jvmTarget` via top-level `kotlin { compilerOptions { … } }`.
  Gradle 8.13 prints a deprecated-Gradle warning — harmless; Kotlin 2.5 will need Gradle ≥ 8.14.4.
- AndroidX is held at the AGP 8.13 / compileSdk 36 ceiling: `compose-bom:2026.06.01`,
  `core-ktx:1.18.0`, `activity-compose:1.12.4`, `lifecycle-runtime-ktx` + `-compose:2.10.0`.
- The bundled page script is now an MV2 WebExtension in `app/src/main/assets/intendgram_ext/`,
  matching 11 Meta hosts with two `document_start`, `all_frames` content scripts: `relay.js`
  (isolated world, bridges MAIN ↔ native over `runtime.connectNative`) and `bridge.js` +
  `intendgram.js` (`world: "MAIN"`). `background.js` is the persistent `webRequest` blocker.
  Register the native-app message delegate on **both**
  `session.webExtensionController.setMessageDelegate(ext, …)` and `ext.setMessageDelegate(…)`
  (both `@UiThread`-only — post to the main `Handler`).
- Gecko runtime settings: `consoleOutput` and `remoteDebuggingEnabled` gated on
  `BuildConfig.DEBUG`, `webManifest(false)`, `aboutConfigEnabled(false)`.
- Fullscreen is `ContentDelegate.onFullScreen` → `fullscreen: StateFlow<Boolean>` +
  `session.exitFullScreen()`; the Compose chrome hides its top bar while true, and back exits.
- The WebView-specific `FillWebView` zero-height-viewport fix is gone (unnecessary under Gecko).

## Conventions

- No KFC for this project (user call). Plans/pseudocode/drafts live in `pseudo-plan/` and are
  not shipped.
- Author identity is baked into the committed `app/src/main/res/values/credits.xml` from the
  git-ignored `.SECRETS.env` (`GITHUB_USERNAME` / `GITHUB_ACCOUNT_NAME` / `GITHUB_PROFILE`). No
  generator script is committed — edit `credits.xml` by hand if the account changes.
- Licence: MIT. Site (`docs/`) is published via GitHub Pages from `main`.

## Testing on device

- **Take the shared ADB lock first — mandatory.** The handset is shared with the other
  projects in `../Working_Projects/`. Before any `adb` command: `ls
  ../Working_Projects/locks/*_adb.lock` — if **any** lock exists, the phone is busy, do not
  run `adb`. To work, atomically create `../Working_Projects/locks/intendgram_adb.lock` with
  `set -o noclobber` (fails if another agent already holds it; re-check after). `rm` it the
  moment you stop using the device, including when handing off or pausing. Never touch a
  lock you did not create.
- Test device `69479f8e` (CPH2465), 1080×2400. Debug and release share `applicationId
  dev.intendgram` and the `CN=Intendgram` key, so `adb install -r` upgrades either way.
- Remote debugging is on in debug builds only (`remoteDebuggingEnabled(BuildConfig.DEBUG)`).
  Forward GeckoView's debugger socket to desktop Firefox **about:debugging**:
  `adb -s 69479f8e forward tcp:9333 localabstract:dev.intendgram/firefox-debugger-socket`
  (9222 is taken). Confirmed empirically — the socket in `/proc/net/unix` is
  `@dev.intendgram/firefox-debugger-socket`, i.e. `<package>/firefox-debugger-socket`.
- `screencap` PNGs are **1080×2400** but render ~900×2000 in the viewer, so **scale displayed
  coordinates by 1.2** before `adb shell input tap`.
- Always check `logcat` after install; a green build is not a working app. Verify: login,
  ad-free feed with **no blank regions** (hard-fling to end-of-feed), ad-free Reels, and video
  playback on previously-failing posts.
