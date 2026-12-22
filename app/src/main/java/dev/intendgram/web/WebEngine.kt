package dev.intendgram.web

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import dev.intendgram.core.Urls
import dev.intendgram.data.AccountStore
import dev.intendgram.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.StorageController
import org.mozilla.geckoview.WebExtension

/** What was long-pressed on the page, for the native context sheet. */
data class ContextTarget(
    val link: String?,
    val image: String?,
    val label: String?,
    val video: String? = null,
    val x: Int = 0,
    val y: Int = 0,
)

/** A pending overlay request held until the bundled extension is ready. */
private data class PendingInApp(
    val url: String,
    val desktop: Boolean,
    val cmd: String?,
)

/**
 * A page shown in the in-app browser overlay: external links (the way
 * Instagram's own app keeps you inside it) and the desktop web composer for
 * creating posts. The overlay swaps the view's session, leaving the feed and
 * its back stack untouched underneath.
 */
data class InAppPage(
    val url: String,
    val title: String = "",
    val loading: Boolean = true,
    val progress: Int = 0,
    val canBack: Boolean = false,
    val desktop: Boolean = false,
)

/**
 * The single [GeckoView] the whole app is built around, plus everything that keeps
 * it honest: a URL/progress/nav state surface for the Compose chrome, the bundled
 * page extension, and the two-way bridge to it.
 *
 * One instance lives as long as the process (see [dev.intendgram.IntendApp]); the
 * activity attaches [view] and never recreates it.
 *
 * Each account gets its own [GeckoSession] with its own storage partition
 * (`contextId`), so cookies never cross accounts. Only the active session is
 * attached to the view at any time.
 *
 * Everything the old WebView build injected as a document-start script now lives
 * in the bundled WebExtension under `assets/intendgram_ext/` — GeckoView has no
 * `evaluateJavascript`, so the page (MAIN world) and the host talk over extension
 * native messaging instead of a `@JavascriptInterface`, and request blocking is a
 * `webRequest` listener in the extension instead of `shouldInterceptRequest`.
 */
class WebEngine(
    private val context: Context,
    private val runtime: GeckoRuntime,
    private val settings: SettingsStore,
    private val accounts: AccountStore,
) {

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _url = MutableStateFlow(Urls.HOME)
    private val _progress = MutableStateFlow(0)
    private val _loading = MutableStateFlow(false)
    private val _canGoBack = MutableStateFlow(false)
    private val _canGoForward = MutableStateFlow(false)
    private val _blocked = MutableStateFlow(0)
    private val _adsHidden = MutableStateFlow(0)
    private val _pageReady = MutableStateFlow(false)
    private val _fullscreen = MutableStateFlow(false)
    private val _mediaPlaying = MutableStateFlow(false)
    private val _contextTarget = MutableStateFlow<ContextTarget?>(null)
    private val _activeAccount = MutableStateFlow(accounts.currentId)
    private val _activityBadge = MutableStateFlow(0)
    private val _messageBadge = MutableStateFlow(0)
    private val _inApp = MutableStateFlow<InAppPage?>(null)

    /** Tracked current address (updated on pushState too, not just full loads). */
    val url: StateFlow<String> = _url.asStateFlow()
    val progress: StateFlow<Int> = _progress.asStateFlow()
    val loading: StateFlow<Boolean> = _loading.asStateFlow()
    val canGoBack: StateFlow<Boolean> = _canGoBack.asStateFlow()
    val canGoForward: StateFlow<Boolean> = _canGoForward.asStateFlow()

    /** Requests the extension cancelled this session. */
    val blocked: StateFlow<Int> = _blocked.asStateFlow()

    /** Feed posts the page script dropped this session. */
    val adsHidden: StateFlow<Int> = _adsHidden.asStateFlow()

    val pageReady: StateFlow<Boolean> = _pageReady.asStateFlow()

    /** True while a page element is presented full-screen. */
    val fullscreen: StateFlow<Boolean> = _fullscreen.asStateFlow()

    /** True while a video on the page is actually playing. */
    val mediaPlaying: StateFlow<Boolean> = _mediaPlaying.asStateFlow()

    /** Set when the page reports a long-press worth a native sheet. */
    val contextMenu: StateFlow<ContextTarget?> = _contextTarget.asStateFlow()

    /** The id of the account whose session is attached to the view. */
    val activeAccount: StateFlow<String> = _activeAccount.asStateFlow()

    /** Unread counts reported by the active page for the header icons (0 = none). */
    val activityBadge: StateFlow<Int> = _activityBadge.asStateFlow()
    val messageBadge: StateFlow<Int> = _messageBadge.asStateFlow()

    /** Non-null while the in-app browser overlay is covering the account page. */
    val inApp: StateFlow<InAppPage?> = _inApp.asStateFlow()

    /** The overlay's own session, recreated when the desktop/mobile mode changes. */
    private var inAppSession: GeckoSession? = null
    private var _inAppView: GeckoView? = null
    private var inAppDesktop = false
    private var inAppPort: WebExtension.Port? = null
    private var inAppPendingCmd: String? = null

    /** The extension background page's port, used for blocking config/reports. */
    private var blockPort: WebExtension.Port? = null

    /** The installed extension, kept so late-created account sessions can use it. */
    private var extension: WebExtension? = null

    /** False until the bundled extension is installed and its scripts will run. */
    private var extensionReady = false

    /** A load asked for before the extension was ready, replayed once it is. */
    private var pendingUrl: String? = null

    /** An in-app overlay request asked for before the extension was ready. */
    private var pendingInApp: PendingInApp? = null

    /** Files staged by an inbound Android share, waiting for the composer file prompt. */
    private var pendingShared: List<Uri> = emptyList()

    /** Camera output file for the active file prompt, when capture was requested. */
    private var pendingCaptureFile: java.io.File? = null

    /** Cached settings JSON; rebuilt only when settings actually change. */
    @Volatile
    private var settingsCache: String = json(settings.current)
    private var settingsSource = settings.current

    /** Set by the Activity so GeckoView can open the system file picker. */
    var filePicker: ((Intent) -> Unit)? = null

    /** Set by the Activity so GeckoView can ask for runtime permissions. */
    var permissionRequest: ((Array<String>) -> Unit)? = null

    /** Set by the Activity to take a photo for the composer/story flow. */
    var cameraRequest: (() -> Unit)? = null

    private var pendingFilePrompt: GeckoSession.PromptDelegate.FilePrompt? = null
    private var pendingFileResult: GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? = null
    private val pendingPermissionCallbacks = mutableListOf<GeckoSession.PermissionDelegate.Callback>()
    private val pendingPermissionResults = mutableListOf<GeckoResult<Int>>()

    /** A settings row to click once the settings page has reported ready. */
    private var pendingSetting: Pair<List<String>, String>? = null

    /** Focus Explore's search box once the page has reported ready. */
    private var pendingSearch = false

    /** One browser session per account. */
    private inner class Slot(val id: String) {
        val session: GeckoSession = GeckoSession(
            GeckoSessionSettings.Builder()
                .contextId(if (id == AccountStore.DEFAULT_ID) CONTEXT_ID else "$CONTEXT_ID-$id")
                .usePrivateMode(false)
                .displayMode(GeckoSessionSettings.DISPLAY_MODE_MINIMAL_UI)
                .viewportMode(GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
                .userAgentMode(GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
                .suspendMediaWhenInactive(true)
                .build(),
        )
        var pagePort: WebExtension.Port? = null
        var url: String = Urls.HOME
        var everLoaded = false
        var canBack = false
        var canForward = false
        var activityBadge = 0
        var messageBadge = 0
    }

    private val slots = HashMap<String, Slot>()
    private var activeId: String = accounts.currentId
    private var activeSlot: Slot? = null

    /** The account currently attached to the view. */
    private fun current(): Slot {
        activeSlot?.let { if (it.id == activeId) return it }
        val s = slotFor(activeId)
        activeSlot = s
        return s
    }

    private fun slotFor(id: String): Slot = slots.getOrPut(id) { createSlot(id) }

    private fun createSlot(id: String): Slot {
        val slot = Slot(id)
        slot.session.setContentDelegate(EngineContent(slot))
        slot.session.setProgressDelegate(EngineProgress(slot))
        slot.session.setNavigationDelegate(EngineNavigation(slot))
        slot.session.setPermissionDelegate(EnginePermissions(slot))
        slot.session.setPromptDelegate(EnginePrompt())
        slot.session.open(runtime)
        extension?.let { registerSessionMessages(it, slot) }
        return slot
    }

    private fun registerSessionMessages(ext: WebExtension, slot: Slot) {
        slot.session.webExtensionController.setMessageDelegate(ext, SessionMessages(slot), NATIVE_APP)
    }

    /**
     * The single GeckoView, created on first use with the *hosting Activity's*
     * context. GeckoView's `onAttachedToWindow` casts its context to `Activity`
     * to install a window-insets (IME) listener; with an Application context that
     * cast is null and the listener is silently dropped, which breaks keyboard
     * insets on the login form.
     */
    private var _view: GeckoView? = null

    /** Returns the one GeckoView, creating it against [ctx] (an Activity) once. */
    fun view(ctx: Context): GeckoView {
        _view?.let { return it }
        val v = GeckoView(ctx).apply {
            setBackgroundColor(BACKGROUND)
            layoutParams = android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setSession(current().session)
        }
        _view = v
        return v
    }

    /**
     * The overlay browser gets its own GeckoView instead of swapping sessions on
     * the main one: re-binding a paused main session painted nothing until a
     * reload. This view is only attached while the overlay is open.
     */
    fun inAppView(ctx: Context): GeckoView {
        _inAppView?.let { v ->
            inAppSession?.let { s ->
                if (v.session !== s) v.setSession(s)
            }
            return v
        }
        val v = GeckoView(ctx).apply {
            setBackgroundColor(BACKGROUND)
            layoutParams = android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            )
            inAppSession?.let { s ->
                setSession(s)
                s.setActive(true)
            }
        }
        _inAppView = v
        return v
    }

    init {
        scope.launch {
            settings.state.collect { s ->
                if (s == settingsSource) return@collect
                settingsSource = s
                settingsCache = json(s)
                pushSettings()
                pushBlockingConfig()
            }
        }
    }

    // --------------------------------------------------------------- extension

    /**
     * Installs the bundled WebExtension and wires the ways it can reach us:
     * each session's content script connects through that session's controller,
     * while the extension's own background page connects through the extension
     * itself.
     *
     * Nothing is loaded until this resolves, so the page's very first document
     * already has the extension's scripts.
     */
    fun installExtension() {
        runtime.webExtensionController.ensureBuiltIn(EXTENSION_URI, EXTENSION_ID).accept(
            { ext ->
                if (ext == null) return@accept
                // Message-delegate setters are UI-thread-only and GeckoResult's
                // callback thread is unspecified, so hop to the main thread explicitly.
                main.post {
                    extension = ext
                    ext.setMessageDelegate(ExtensionMessages(), NATIVE_APP)
                    extensionReady = true
                    slots.values.forEach { registerSessionMessages(ext, it) }
                    val pending = pendingUrl
                    pendingUrl = null
                    if (pending != null) current().session.loadUri(pending)
                    pendingInApp?.let { req ->
                        pendingInApp = null
                        openInAppNow(req.url, req.desktop, req.cmd)
                    }
                }
            },
            { e -> Log.e(TAG, "extension register failed", e) },
        )
    }

    // -------------------------------------------------------------- navigation

    fun load(url: String) {
        main.post {
            if (_inApp.value != null) closeInAppNow()
            if (!extensionReady) {
                pendingUrl = url
                return@post
            }
            current().session.loadUri(url)
        }
    }

    fun goHome() = load(settings.current.startPage)

    fun back() {
        main.post { if (_canGoBack.value) current().session.goBack() }
    }

    fun forward() {
        main.post { if (_canGoForward.value) current().session.goForward() }
    }

    fun reload() {
        main.post { current().session.reload() }
    }

    fun stop() {
        main.post { current().session.stop() }
    }

    /** Tapping the already-active bottom tab: back to top, refresh on the feed. */
    fun tabTap() = cmd("tabTap")

    /**
     * Ask the page to resolve the best-quality photo and save it. With (x,y)
     * it resolves the photo under the long-press point; without coordinates it
     * picks the largest photo visible in the viewport (header-menu action).
     */
    fun resolvePhoto(x: Int? = null, y: Int? = null) {
        val arg = JSONObject().apply {
            if (x != null && y != null) {
                put("x", x)
                put("y", y)
            }
        }
        cmd("resolvePhoto", arg.toString())
    }

    /** Native header search: open Explore and focus its search box. */
    fun openSearch() {
        main.post {
            if (_inApp.value != null) closeInAppNow()
            val path = current().url
                .substringAfter("://", "")
                .substringAfter('/', "")
                .substringBefore('?')
            if (path.startsWith("explore") || path.startsWith("search")) {
                cmd("focusSearch")
            } else {
                pendingSearch = true
                if (!extensionReady) {
                    pendingUrl = "https://www.instagram.com/explore/"
                } else {
                    current().session.loadUri("https://www.instagram.com/explore/")
                }
            }
        }
    }

    /** Native "camera" action: take a photo, then feed it to the composer. */
    fun openCamera() {
        main.post {
            val request = cameraRequest
            if (request == null) {
                android.widget.Toast.makeText(
                    context.applicationContext,
                    "Camera unavailable",
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            } else {
                runCatching { request() }.onFailure { Log.w(TAG, "camera launch failed", it) }
            }
        }
    }

    /** Wipes cookies/cache/storage and returns to the start page. */
    /** Drops cached images/pages/video without touching cookies or login state. */
    fun clearCache() {
        main.post {
            runtime.storageController.clearData(StorageController.ClearFlags.ALL_CACHES)
        }
    }

    fun clearData() {
        main.post {
            runtime.storageController.clearData(StorageController.ClearFlags.ALL)
            slots.values.forEach { it.session.purgeHistory() }
            _adsHidden.value = 0
            _blocked.value = 0
            accounts.state.value.forEach { accounts.update(it.id, null, null, signedOut = true) }
            current().session.loadUri(settings.current.startPage)
        }
    }

    // -------------------------------------------------------------- accounts

    fun switchAccount(id: String) {
        main.post { show(slotFor(id)) }
    }

    fun addAccount() {
        main.post {
            val id = "a" + System.currentTimeMillis().toString(36)
            accounts.add(dev.intendgram.data.Account(id))
            show(slotFor(id))
        }
    }

    fun removeAccount(id: String) {
        main.post {
            if (accounts.state.value.size <= 1) return@post
            val wasActive = id == activeId
            val slot = slots.remove(id)
            if (slot != null) {
                if (activeSlot === slot) activeSlot = null
                runCatching { slot.pagePort?.disconnect() }
                runCatching { slot.session.close() }
            }
            accounts.remove(id)
            if (wasActive) {
                activeId = accounts.currentId
                show(slotFor(activeId))
            }
        }
    }

    /** Moves the view to [next]: deactivates the old session, binds the new one. */
    private fun show(next: Slot) {
        if (_inApp.value != null) closeInAppNow()
        val prev = activeSlot
        if (prev === next) return
        prev?.session?.setActive(false)
        prev?.session?.setPriorityHint(GeckoSession.PRIORITY_DEFAULT)
        activeSlot = next
        activeId = next.id
        _activeAccount.value = next.id
        accounts.setCurrent(next.id)
        _view?.setSession(next.session)
        next.session.setActive(true)
        next.session.setPriorityHint(GeckoSession.PRIORITY_HIGH)
        _url.value = next.url
        _canGoBack.value = next.canBack
        _canGoForward.value = next.canForward
        _loading.value = false
        _progress.value = 0
        _pageReady.value = next.everLoaded
        _fullscreen.value = false
        _mediaPlaying.value = false
        _contextTarget.value = null
        _activityBadge.value = next.activityBadge
        _messageBadge.value = next.messageBadge
        if (!next.everLoaded) next.session.loadUri(settings.current.startPage)
    }

    // -------------------------------------------------------------- page -> host

    /** Handles one JSON message from the page. Always on the main thread. */
    private fun handle(json: String, slot: Slot) {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return
        if (o.optInt("top", 1) != 1) return
        val type = o.optString("type")
        // Account identity is per-session, so record it even from a background
        // session; everything else only matters for the visible one.
        if (type == "account") {
            accounts.update(
                slot.id,
                username = o.optString("username").takeIf { it.isNotBlank() },
                avatar = o.optString("avatar").takeIf { it.isNotBlank() },
                signedOut = o.optBoolean("loggedOut", false),
            )
            return
        }
        if (slot.id != activeId) return
        when (type) {
            "ready" -> {
                _pageReady.value = true
                pushSettings()
                pendingSetting?.let { (labels, fallback) ->
                    pendingSetting = null
                    sendOpenSetting(labels, fallback)
                }
                if (pendingSearch) {
                    pendingSearch = false
                    cmd("focusSearch")
                }
            }
            "blocked" -> _adsHidden.value = o.optInt("count", 0)
            "badges" -> {
                val acts = o.optInt("activity", 0).coerceIn(0, 999)
                val msgs = o.optInt("messages", 0).coerceIn(0, 999)
                slot.activityBadge = acts
                slot.messageBadge = msgs
                _activityBadge.value = acts
                _messageBadge.value = msgs
            }
            "share" -> {
                val title = o.optString("title")
                val text = o.optString("text")
                val link = o.optString("url")
                val joined = listOf(text, link)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString(" ")
                if (joined.isNotBlank()) {
                    WebShare.shareText(context, joined, title.ifBlank { "Share" })
                }
            }
            "copy" -> {
                val text = o.optString("text")
                if (text.isNotEmpty()) WebShare.copyText(context, text)
            }
            "haptic" -> vibrate(if (o.optString("kind") == "like") 25L else 15L)
            "playing" -> _mediaPlaying.value = o.optBoolean("value", false)
            "click" -> {
                if (!o.optBoolean("ok", true)) {
                    val fallback = o.optString("fallback")
                    if (fallback.isNotBlank()) {
                        load(fallback)
                    } else {
                        android.widget.Toast.makeText(
                            context.applicationContext,
                            "Not available on Instagram web",
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            }
            "log" -> if (DEBUGGABLE) Log.d(TAG, "page: " + o.optString("msg"))
            "photo" -> {
                val url = o.optString("url")
                if (url.isNotBlank()) {
                    WebShare.saveImage(context, url)
                } else {
                    android.widget.Toast.makeText(
                        context.applicationContext,
                        "No photo found",
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                }
            }
            else -> Unit
        }
    }

    // -------------------------------------------------------------- host -> page

    private fun cmd(name: String, argJson: String = "null") {
        main.post {
            val p = current().pagePort ?: return@post
            val arg = runCatching { JSONObject(argJson) }.getOrNull() ?: JSONObject.NULL
            runCatching {
                p.postMessage(
                    JSONObject().apply {
                        put("cmd", name)
                        put("arg", arg)
                    },
                )
            }.onFailure { Log.w(TAG, "port post failed", it) }
        }
    }

    private fun pushSettings() = cmd("settings", settingsCache)

    /** Tells the extension whether the ad-block switch is on. */
    private fun pushBlockingConfig() {
        val enabled = settings.current.adBlockEnabled
        main.post {
            val p = blockPort ?: return@post
            runCatching {
                p.postMessage(
                    JSONObject().apply {
                        put("cmd", "blocking")
                        put("arg", JSONObject().put("enabled", enabled))
                    },
                )
            }.onFailure { Log.w(TAG, "blocking config post failed", it) }
        }
    }

    /** Serialised by hand: small, fixed shape. */
    private fun json(s: dev.intendgram.data.AppSettings): String = buildString {
        append('{')
        append("\"hideSponsored\":").append(s.hideSponsored).append(',')
        append("\"hideSuggested\"").append(':').append(s.hideSuggested).append(',')
        append("\"hideChrome\":").append(s.hideInstagramChrome)
        append('}')
    }

    // ----------------------------------------------------------- share / save

    fun dismissContextMenu() {
        _contextTarget.value = null
    }

    fun shareCurrent() {
        val u = _url.value
        if (u.isNotBlank()) WebShare.shareText(context, u)
    }

    fun openInBrowser() {
        val u = _url.value
        if (Urls.isExternal(u) || u.startsWith("https://", true)) openExternal(u)
    }

    // -------------------------------------------------------- in-app browser

    /**
     * Shows [url] in the overlay browser. It uses the active account's cookie
     * jar (the same way Instagram's in-app browser is signed in) but keeps its
     * own history, so the feed underneath is never navigated away from.
     *
     * [desktop] switches the overlay to a desktop user agent and viewport; that
     * is what makes Instagram's upload composer render at all, because the
     * mobile web build has no create UI.
     */
    fun openInApp(url: String, desktop: Boolean = false) {
        main.post { openInAppNow(url, desktop) }
    }

    /**
     * Opens Instagram's desktop create composer in the overlay. The mobile web
     * build has no upload UI at all, and `/create/select/` only redirects to a
     * profile; the desktop build opens the composer from the sidebar "+".
     */
    fun openComposer() {
        main.post { openInAppNow(Urls.HOME, desktop = true, cmd = "create") }
    }

    /**
     * Opens the composer with files shared into Intendgram from Android. The
     * files are copied into our cache first (shared content:// URIs only stay
     * readable while the intent is being handled), then handed to Instagram's
     * composer file input as soon as it asks for them.
     */
    fun openShared(uris: List<Uri>, mimeHint: String? = null) {
        if (uris.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            val staged = uris.mapNotNull { copyToPickCache(it, null, mimeHint)?.let(Uri::fromFile) }
            if (staged.isEmpty()) return@launch
            main.post {
                pendingShared = staged
                openInAppNow(Urls.HOME, desktop = true, cmd = "share")
            }
        }
    }

    fun closeInApp() {
        main.post { closeInAppNow() }
    }

    fun inAppBack() {
        main.post { if (_inApp.value?.canBack == true) inAppSession?.goBack() else closeInAppNow() }
    }

    fun inAppForward() {
        main.post { inAppSession?.goForward() }
    }

    fun inAppReload() {
        main.post { inAppSession?.reload() }
    }

    /** Share/open the URL the overlay is showing. */
    fun shareInApp() {
        _inApp.value?.url?.takeIf { it.isNotBlank() }?.let { WebShare.shareText(context, it) }
    }

    fun openInAppExternally() {
        _inApp.value?.url?.takeIf { it.isNotBlank() }?.let(::openExternal)
    }

    private fun openInAppNow(url: String, desktop: Boolean, cmd: String? = null) {
        if (!extensionReady || extension == null) {
            pendingInApp = PendingInApp(url, desktop, cmd)
            return
        }
        if (inAppSession == null || inAppDesktop != desktop) {
            runCatching { inAppPort?.disconnect() }
            inAppPort = null
            inAppSession?.let { runCatching { it.close() } }
            inAppDesktop = desktop
            inAppSession = GeckoSession(
                GeckoSessionSettings.Builder()
                    .contextId(if (activeId == AccountStore.DEFAULT_ID) CONTEXT_ID else "$CONTEXT_ID-$activeId")
                    .usePrivateMode(false)
                    .displayMode(GeckoSessionSettings.DISPLAY_MODE_MINIMAL_UI)
                    .viewportMode(
                        if (desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                        else GeckoSessionSettings.VIEWPORT_MODE_MOBILE,
                    )
                    .userAgentMode(
                        if (desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                        else GeckoSessionSettings.USER_AGENT_MODE_MOBILE,
                    )
                    .build(),
            ).also { s ->
                s.setContentDelegate(InAppContent())
                s.setProgressDelegate(InAppProgress())
                s.setNavigationDelegate(InAppNavigation())
                s.setPermissionDelegate(EnginePermissions(current()))
                s.setPromptDelegate(EnginePrompt())
                s.open(runtime)
                extension?.let { ext ->
                    runCatching {
                        s.webExtensionController.setMessageDelegate(ext, InAppMessages(), NATIVE_APP)
                    }.onFailure { Log.w(TAG, "in-app delegate failed", it) }
                }
            }
        }
        val s = inAppSession ?: return
        if (_inAppView?.session !== s) _inAppView?.setSession(s)
        s.setActive(true)
        inAppPendingCmd = cmd
        _inApp.value = InAppPage(url = url, desktop = desktop)
        s.loadUri(url)
    }

    private fun closeInAppNow() {
        if (_inApp.value == null) return
        inAppSession?.setActive(false)
        inAppPendingCmd = null
        runCatching { inAppPort?.disconnect() }
        inAppPort = null
        _inApp.value = null
    }

    fun saveImage(url: String) = WebShare.saveImage(context, url)

    fun shareImage(url: String) = WebShare.shareImage(context, url)

    fun saveVideo(url: String) = WebShare.saveVideo(context, url)

    fun shareVideo(url: String) = WebShare.shareVideo(context, url)

    /**
     * Asks the page to click one of Instagram's own settings rows, trying each
     * candidate label in order. If none is found, loads [fallback] when given.
     */
    fun openSetting(labels: List<String>, fallback: String = "") {
        main.post {
            val path = current().url
                .substringAfter("://", "")
                .substringAfter('/', "")
                .substringBefore('?')
            val onSettings = path.startsWith("accounts/settings") ||
                path.startsWith("accounts/edit") ||
                path.startsWith("your_activity") ||
                path.startsWith("saved")
            if (onSettings) {
                sendOpenSetting(labels, fallback)
            } else {
                // The settings rows only exist on Instagram's settings screen, so
                // load it and click the real row as soon as it reports ready.
                pendingSetting = labels to fallback
                current().session.loadUri(SETTINGS_URL)
            }
        }
    }

    private fun sendOpenSetting(labels: List<String>, fallback: String) {
        val arr = org.json.JSONArray()
        labels.forEach { arr.put(it) }
        val arg = JSONObject().apply {
            put("labels", arr)
            put("fallback", fallback)
        }
        cmd("openSetting", arg.toString())
    }

    // ----------------------------------------------------------- lifecycle

    fun onHostStarted() {
        main.post {
            if (_inApp.value != null) inAppSession?.setActive(true) else current().session.setActive(true)
        }
    }

    fun onHostStopped() {
        main.post {
            inAppSession?.setActive(false)
            current().session.setActive(false)
        }
    }

    fun onHostDestroyed() {
        filePicker = null
        permissionRequest = null
        cameraRequest = null
        scope.cancel()
        main.post {
            slots.values.forEach { slot ->
                runCatching { slot.pagePort?.disconnect() }
                runCatching { slot.session.close() }
            }
            slots.clear()
            activeSlot = null
            runCatching { inAppSession?.close() }
            inAppSession = null
            runCatching { blockPort?.disconnect() }
            blockPort = null
        }
    }

    // ----------------------------------------------------------- file / perms

    /** Called by the Activity when the system document picker or camera returns. */
    fun onFilePromptResult(ok: Boolean, data: Intent?) {
        val prompt = pendingFilePrompt ?: return
        val result = pendingFileResult ?: return
        pendingFilePrompt = null
        pendingFileResult = null
        val capture = pendingCaptureFile
        pendingCaptureFile = null
        if (capture != null) {
            if (ok && capture.exists() && capture.length() > 0) {
                result.complete(prompt.confirm(context, arrayOf(Uri.fromFile(capture))))
            } else {
                result.complete(prompt.dismiss())
            }
            return
        }
        if (!ok || data == null) {
            result.complete(prompt.dismiss())
            return
        }
        val uris = ArrayList<Uri>()
        val clip = data.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) clip.getItemAt(i)?.uri?.let(uris::add)
        }
        data.data?.let { if (uris.isEmpty()) uris.add(it) }
        if (uris.isEmpty()) {
            result.complete(prompt.dismiss())
            return
        }
        val local = ArrayList<Uri>()
        for (u in uris) {
            if (u.scheme == "file") {
                local.add(u)
            } else {
                copyToPickCache(u, prompt.mimeTypes)?.let { local.add(Uri.fromFile(it)) }
            }
        }
        if (local.isEmpty()) {
            result.complete(prompt.dismiss())
            return
        }
        result.complete(prompt.confirm(context, local.toTypedArray()))
    }

    /**
     * GeckoView's own file-prompt resolver only understands raw document and
     * `_data` paths, so picks from MediaStore/Downloads providers (the default
     * "Recent" tab in DocumentsUI) come back as null and the page gets
     * "Unrecognized path". Copying the stream into app cache gives the engine a
     * real file it can always read.
     */
    private fun copyToPickCache(
        uri: Uri,
        mimeTypes: Array<out String>?,
        mimeHint: String? = null,
    ): java.io.File? {
        return runCatching {
            val resolver = context.contentResolver
            val types = android.webkit.MimeTypeMap.getSingleton()
            // `file://` URIs have no provider to ask, so fall back to the path
            // extension; otherwise Instagram rejects the copy as ".bin".
            val pathExt = uri.lastPathSegment
                ?.substringAfterLast('.', "")
                ?.lowercase()
                ?.takeIf { it.isNotEmpty() && types.getMimeTypeFromExtension(it) != null }
            val mime = resolver.getType(uri)
                ?.substringBefore(';')
                ?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
                ?: mimeHint?.substringBefore(';')?.trim()?.takeIf { it.isNotEmpty() && it != "*/*" }
                ?: mimeTypes?.firstOrNull { !it.isBlank() && it != "*/*" }
                ?: pathExt?.let { types.getMimeTypeFromExtension(it) }
            val ext = mime?.let { types.getExtensionFromMimeType(it) }
                ?.takeIf { it.isNotBlank() }
                ?: pathExt
                ?: "bin"
            val dir = java.io.File(context.cacheDir, "picks").apply { mkdirs() }
            val out = java.io.File(dir, "pick_${System.currentTimeMillis()}_${dir.list()?.size ?: 0}.$ext")
            resolver.openInputStream(uri)?.use { input ->
                out.outputStream().use { output -> input.copyTo(output) }
            } ?: return null
            if (out.length() <= 0L) {
                out.delete()
                return null
            }
            out
        }.getOrNull()
    }

    /** Called by the Activity when a runtime permission request returns. */
    fun onPermissionResult(granted: Boolean) {
        val callbacks = pendingPermissionCallbacks.toList()
        pendingPermissionCallbacks.clear()
        callbacks.forEach { if (granted) it.grant() else it.reject() }
        val results = pendingPermissionResults.toList()
        pendingPermissionResults.clear()
        results.forEach {
            it.complete(
                if (granted) GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                else GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY,
            )
        }
    }

    // ------------------------------------------------------------- internals

    private fun vibrate(ms: Long) {
        val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)
                ?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return
        if (!vib.hasVibrator()) return
        runCatching {
            vib.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    private fun openExternal(url: String) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure { Log.w(TAG, "no handler for $url") }
    }

    /** Leave the page's full-screen element; the page is told via the browser. */
    fun closeFullscreen() {
        main.post { runCatching { current().session.exitFullScreen() } }
    }

    // ------------------------------------------------------ overlay delegates

    private inner class InAppContent : GeckoSession.ContentDelegate {

        override fun onTitleChange(session: GeckoSession, title: String?) {
            _inApp.value = _inApp.value?.copy(title = title.orEmpty())
        }

        override fun onCrash(session: GeckoSession) {
            _inApp.value = _inApp.value?.copy(loading = false)
        }
    }

    private inner class InAppProgress : GeckoSession.ProgressDelegate {

        override fun onPageStart(session: GeckoSession, url: String) {
            _inApp.value = _inApp.value?.copy(url = url, loading = true, progress = 0)
        }

        override fun onPageStop(session: GeckoSession, success: Boolean) {
            _inApp.value = _inApp.value?.copy(
                loading = false,
                progress = if (success) 100 else 0,
            )
        }

        override fun onProgressChange(session: GeckoSession, progress: Int) {
            _inApp.value = _inApp.value?.copy(progress = progress, loading = progress < 100)
        }

        override fun onSessionStateChange(session: GeckoSession, state: GeckoSession.SessionState) {}
    }

    /**
     * The overlay page's content-script port. It only gets settings and an
     * optional one-shot command (e.g. click desktop "Create") — reports from
     * the overlay must never touch the active account's state.
     */
    private inner class InAppMessages : WebExtension.MessageDelegate {

        override fun onConnect(port: WebExtension.Port) {
            if (port.sender.environmentType == WebExtension.MessageSender.ENV_TYPE_EXTENSION) return
            main.post {
                // The desktop page can have several matching frames, each with
                // its own relay port. Never disconnect one for another; only the
                // top frame is allowed to own commands and pending actions.
                port.setDelegate(object : WebExtension.PortDelegate {
                    override fun onPortMessage(message: Any, p: WebExtension.Port) {
                        val obj = when (message) {
                            is JSONObject -> message
                            is String -> runCatching { JSONObject(message) }.getOrNull()
                            else -> null
                        } ?: return
                        val payload = obj.optString("payload")
                        val inner = runCatching { JSONObject(payload) }.getOrNull() ?: return
                        val type = inner.optString("type")
                        if (type == "shared" && inner.optBoolean("ok")) {
                            main.post { pendingShared = emptyList() }
                            return
                        }
                        if (type != "ready") return
                        if (inner.optInt("top", 0) != 1) return
                        main.post {
                            if (inAppPort !== null && inAppPort !== p) {
                                runCatching { inAppPort?.disconnect() }
                            }
                            inAppPort = p
                            sendInAppSettings(p)
                            inAppPendingCmd?.let { cmd ->
                                inAppPendingCmd = null
                                if (cmd == "share" && pendingShared.isNotEmpty()) {
                                    sendSharedFiles(p)
                                } else {
                                    runCatching {
                                        p.postMessage(
                                            JSONObject().apply {
                                                put("cmd", cmd)
                                                put("arg", JSONObject.NULL)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    override fun onDisconnect(p: WebExtension.Port) {
                        main.post { if (inAppPort === p) inAppPort = null }
                    }
                })
                sendInAppSettings(port)
            }
        }
    }

    /**
     * Hands staged shared files to the page's composer. GeckoView only opens
     * its file prompt from a real user gesture, so a synthetic click on the
     * page's hidden file input does nothing; instead the bytes travel over the
     * port and the page builds File objects and assigns them to the input.
     * Files over 40 MB are left for the manual "Select from device" tap, whose
     * prompt the host satisfies from [pendingShared].
     */
    private fun sendSharedFiles(p: WebExtension.Port) {
        val uris = pendingShared
        scope.launch(Dispatchers.IO) {
            val arr = org.json.JSONArray()
            for (u in uris) {
                val f = java.io.File(u.path ?: continue)
                if (!f.isFile || f.length() <= 0L || f.length() > 40L * 1024 * 1024) continue
                val ext = f.extension.lowercase()
                val mime = android.webkit.MimeTypeMap.getSingleton()
                    .getMimeTypeFromExtension(ext) ?: "application/octet-stream"
                val b64 = android.util.Base64.encodeToString(f.readBytes(), android.util.Base64.NO_WRAP)
                arr.put(
                    JSONObject().apply {
                        put("name", f.name)
                        put("mime", mime)
                        put("data", b64)
                    },
                )
            }
            main.post {
                val arg = JSONObject().apply { put("files", arr) }
                runCatching {
                    p.postMessage(
                        JSONObject().apply {
                            put("cmd", "share")
                            put("arg", arg)
                        },
                    )
                }
            }
        }
    }

    private fun sendInAppSettings(p: WebExtension.Port) {
        runCatching {
            p.postMessage(
                JSONObject().apply {
                    put("cmd", "settings")
                    put("arg", JSONObject(settingsCache))
                },
            )
        }
    }

    private inner class InAppNavigation : GeckoSession.NavigationDelegate {

        override fun onLocationChange(
            session: GeckoSession,
            url: String?,
            perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
            hasUserGesture: Boolean,
        ) {
            _inApp.value = _inApp.value?.copy(url = url.orEmpty())
        }

        override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
            _inApp.value = _inApp.value?.copy(canBack = canGoBack)
        }

        override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {}

        override fun onLoadRequest(
            session: GeckoSession,
            request: GeckoSession.NavigationDelegate.LoadRequest,
        ): GeckoResult<AllowOrDeny>? {
            val uri = request.uri
            val scheme = uri.substringBefore(':').lowercase()
            if (scheme == "instagram" || scheme == "intent" || scheme == "market") {
                return GeckoResult.deny()
            }
            if (scheme != "http" && scheme != "https" && scheme !in SKIP_SCHEMES) {
                return if (scheme in NON_WEB_SCHEMES) {
                    openExternal(uri)
                    GeckoResult.deny()
                } else {
                    null
                }
            }
            // A link that insists on a new window still belongs to this overlay.
            if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW) {
                main.post { session.loadUri(uri) }
                return GeckoResult.deny()
            }
            return null
        }

        override fun onSubframeLoadRequest(
            session: GeckoSession,
            request: GeckoSession.NavigationDelegate.LoadRequest,
        ): GeckoResult<AllowOrDeny>? {
            val scheme = request.uri.substringBefore(':').lowercase()
            if (scheme == "http" || scheme == "https") return null
            if (scheme in SKIP_SCHEMES) return null
            return GeckoResult.deny()
        }
    }

    private inner class EngineContent(private val slot: Slot) : GeckoSession.ContentDelegate {

        override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
            if (slot.id == activeId) _fullscreen.value = fullScreen
        }

        override fun onFirstContentfulPaint(session: GeckoSession) {
            if (DEBUGGABLE) Log.d(TAG, "first paint")
        }

        override fun onCrash(session: GeckoSession) {
            Log.w(TAG, "content crashed")
            if (slot.id == activeId) _loading.value = false
        }

        override fun onKill(session: GeckoSession) {
            Log.w(TAG, "content killed")
        }

        override fun onContextMenu(
            session: GeckoSession,
            x: Int,
            y: Int,
            element: GeckoSession.ContentDelegate.ContextElement,
        ) {
            if (slot.id != activeId) return
            val link = element.linkUri
            val image = if (element.type == GeckoSession.ContentDelegate.ContextElement.TYPE_IMAGE) {
                element.srcUri
            } else {
                null
            }
            val video = if (element.type == GeckoSession.ContentDelegate.ContextElement.TYPE_VIDEO) {
                element.srcUri
            } else {
                null
            }
            if (link.isNullOrBlank() && image.isNullOrBlank() && video.isNullOrBlank()) return
            vibrate(15L)
            _contextTarget.value = ContextTarget(
                link = link?.takeIf { it.isNotBlank() },
                image = image?.takeIf { it.isNotBlank() },
                label = element.linkText ?: element.altText ?: element.title,
                video = video?.takeIf { it.isNotBlank() },
                x = x,
                y = y,
            )
        }
    }

    private inner class EngineProgress(private val slot: Slot) : GeckoSession.ProgressDelegate {

        override fun onPageStart(session: GeckoSession, url: String) {
            slot.url = url
            slot.everLoaded = true
            if (slot.id != activeId) return
            _url.value = url
            _loading.value = true
            _pageReady.value = false
            _mediaPlaying.value = false
        }

        override fun onPageStop(session: GeckoSession, success: Boolean) {
            if (slot.id != activeId) return
            _loading.value = false
            if (success) _progress.value = 100
        }

        override fun onProgressChange(session: GeckoSession, progress: Int) {
            if (slot.id != activeId) return
            _progress.value = progress
            _loading.value = progress < 100
        }

        override fun onSessionStateChange(session: GeckoSession, state: GeckoSession.SessionState) {}
    }

    private inner class EngineNavigation(private val slot: Slot) : GeckoSession.NavigationDelegate {

        override fun onLocationChange(
            session: GeckoSession,
            url: String?,
            perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
            hasUserGesture: Boolean,
        ) {
            slot.url = url.orEmpty()
            if (slot.id == activeId) _url.value = slot.url
        }

        override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
            slot.canBack = canGoBack
            if (slot.id == activeId) _canGoBack.value = canGoBack
        }

        override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
            slot.canForward = canGoForward
            if (slot.id == activeId) _canGoForward.value = canGoForward
        }

        override fun onLoadRequest(
            session: GeckoSession,
            request: GeckoSession.NavigationDelegate.LoadRequest,
        ): GeckoResult<AllowOrDeny>? {
            val uri = request.uri
            val scheme = uri.substringBefore(':').lowercase()

            // Instagram's own "open the app / Play Store" deep links. We ARE the
            // app, and we never hand off to Instagram Lite or the store.
            if (scheme == "instagram" || scheme == "intent" || scheme == "market") {
                return GeckoResult.deny()
            }
            // Outbound link shim: route straight to the destination instead of
            // letting the main view sit on l.instagram.com's blank interstitial.
            Urls.unwrapLink(uri)?.let { target ->
                if (Urls.isCaptcha(target) || Urls.isSignIn(target)) {
                    main.post { session.loadUri(target) }
                } else if (Urls.isExternal(target)) {
                    if (settings.current.openExternalLinks) openExternal(target)
                    else main.post { openInAppNow(target, desktop = false) }
                } else {
                    main.post { session.loadUri(target) }
                }
                return GeckoResult.deny()
            }
            // Instagram's singular /reel/<code>/ link is its mobile "post"
            // layout: a capped video box with the like row underneath. The
            // plural /reels/<code>/ route is the real player — fullscreen,
            // autoplaying, vertical swipe to the next reel. Reels belong in
            // the player no matter how the link was reached (grid tap, DM,
            // shared link, refresh).
            REEL_LINK.matchEntire(uri)?.let { match ->
                val viewer = "https://www.instagram.com/reels/${match.groupValues[1]}/"
                main.post { session.loadUri(viewer) }
                return GeckoResult.deny()
            }
            if (scheme != "http" && scheme != "https" && scheme !in SKIP_SCHEMES) {
                return if (scheme in NON_WEB_SCHEMES) {
                    openExternal(uri)
                    GeckoResult.deny()
                } else {
                    null // about:, data:, blob: — the view's business
                }
            }
            // Popups cannot get their own view here, so auth/captcha helpers
            // stay in this one. Everything else that opens a window follows the
            // same in-app/system-browser split as a normal tap.
            if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW) {
                if (Urls.isInternal(uri) || Urls.isCaptcha(uri) || Urls.isSignIn(uri)) {
                    main.post { session.loadUri(uri) }
                    return GeckoResult.deny()
                }
                if (Urls.isExternal(uri)) {
                    if (settings.current.openExternalLinks) openExternal(uri)
                    else main.post { openInAppNow(uri, desktop = false) }
                    return GeckoResult.deny()
                }
            }
            // Captcha widgets and social-login helpers must stay in this view,
            // whether they load as a top-level page, an iframe or a popup.
            if (Urls.isCaptcha(uri)) return null
            if (Urls.isSignIn(uri)) return null
            if (Urls.isExternal(uri)) {
                // Instagram's own app opens links in an in-app browser by
                // default; the setting pulls the system browser forward instead.
                if (settings.current.openExternalLinks) openExternal(uri)
                else main.post { openInAppNow(uri, desktop = false) }
                return GeckoResult.deny()
            }
            // Ad/tracker hosts are cancelled by the extension's webRequest
            // listener, which also sees subresources this delegate never does.
            return null
        }

        override fun onSubframeLoadRequest(
            session: GeckoSession,
            request: GeckoSession.NavigationDelegate.LoadRequest,
        ): GeckoResult<AllowOrDeny>? {
            val scheme = request.uri.substringBefore(':').lowercase()
            // A subframe must never launch another app or a browser. Captcha
            // checkbox/challenge frames and OAuth embeds live on third-party
            // hosts; let http(s) frames render in place and only veto OS/app
            // handoff schemes.
            if (scheme == "http" || scheme == "https") return null
            if (scheme in SKIP_SCHEMES) return null
            return GeckoResult.deny()
        }
    }

    private inner class EnginePrompt : GeckoSession.PromptDelegate {

        override fun onFilePrompt(
            session: GeckoSession,
            prompt: GeckoSession.PromptDelegate.FilePrompt,
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? {
            val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            val picker = filePicker
            if (prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.FOLDER || picker == null) {
                result.complete(prompt.dismiss())
                return result
            }
            main.post {
                if (pendingFilePrompt != null) {
                    result.complete(prompt.dismiss())
                    return@post
                }
                // Inbound Android share already staged its files; hand them to the
                // composer's file input instead of opening a picker.
                val shared = pendingShared
                if (shared.isNotEmpty()) {
                    pendingShared = emptyList()
                    val take = if (prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE) {
                        shared
                    } else {
                        shared.take(1)
                    }
                    result.complete(prompt.confirm(context, take.toTypedArray()))
                    return@post
                }
                pendingFilePrompt = prompt
                pendingFileResult = result
                if (prompt.capture != GeckoSession.PromptDelegate.FilePrompt.Capture.NONE &&
                    launchCapture(prompt, picker, result)
                ) {
                    return@post
                }
                launchDocumentPicker(prompt, picker, result)
            }
            return result
        }

        private fun launchDocumentPicker(
            prompt: GeckoSession.PromptDelegate.FilePrompt,
            picker: (Intent) -> Unit,
            result: GeckoResult<GeckoSession.PromptDelegate.PromptResponse>,
        ) {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                val types: Array<out String> = prompt.mimeTypes ?: emptyArray()
                type = if (types.size == 1) types[0] else "*/*"
                if (types.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, types)
                if (prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE) {
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
            }
            runCatching { picker(intent) }.onFailure {
                pendingFilePrompt = null
                pendingFileResult = null
                result.complete(prompt.dismiss())
            }
        }

        private fun launchCapture(
            prompt: GeckoSession.PromptDelegate.FilePrompt,
            picker: (Intent) -> Unit,
            result: GeckoResult<GeckoSession.PromptDelegate.PromptResponse>,
        ): Boolean {
            val types: Array<out String> = prompt.mimeTypes ?: emptyArray()
            val video = types.isNotEmpty() && types.all { it.startsWith("video/") }
            val dir = java.io.File(context.cacheDir, "camera").apply { mkdirs() }
            val ext = if (video) "mp4" else "jpg"
            val file = java.io.File(dir, "capture_${System.currentTimeMillis()}.$ext")
            val uri = androidx.core.content.FileProvider.getUriForFile(
                context,
                "${context.packageName}.files",
                file,
            )
            val action = if (video) {
                android.provider.MediaStore.ACTION_VIDEO_CAPTURE
            } else {
                android.provider.MediaStore.ACTION_IMAGE_CAPTURE
            }
            val intent = Intent(action).apply {
                putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
                if (video) putExtra(android.provider.MediaStore.EXTRA_VIDEO_QUALITY, 1)
                clipData = android.content.ClipData.newRawUri("capture", uri)
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            pendingCaptureFile = file
            return runCatching { picker(intent) }.fold(
                onSuccess = { true },
                onFailure = {
                    pendingCaptureFile = null
                    launchDocumentPicker(prompt, picker, result)
                    true
                },
            )
        }
    }

    private inner class EnginePermissions(private val slot: Slot) : GeckoSession.PermissionDelegate {

        override fun onContentPermissionRequest(
            session: GeckoSession,
            perm: GeckoSession.PermissionDelegate.ContentPermission,
        ): GeckoResult<Int> {
            if (perm.permission == GeckoSession.PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION) {
                // Only Instagram's own pages may raise system notifications, and
                // Android 13+ still needs the runtime notification grant.
                if (!Urls.isInternal(perm.uri)) {
                    return GeckoResult.fromValue(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(
                        context,
                        android.Manifest.permission.POST_NOTIFICATIONS,
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    val result = GeckoResult<Int>()
                    main.post {
                        val request = permissionRequest
                        if (request == null) {
                            result.complete(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
                        } else {
                            pendingPermissionResults.add(result)
                            runCatching {
                                request(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS))
                            }.onFailure {
                                pendingPermissionResults.remove(result)
                                result.complete(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
                            }
                        }
                    }
                    return result
                }
                return GeckoResult.fromValue(GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW)
            }
            // Autoplay is what keeps the feed alive; persistent storage keeps the
            // login session; we have no UI for geolocation, so deny.
            val value = when (perm.permission) {
                GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE,
                GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE,
                GeckoSession.PermissionDelegate.PERMISSION_PERSISTENT_STORAGE,
                -> GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                else -> GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
            }
            return GeckoResult.fromValue(value)
        }

        override fun onAndroidPermissionsRequest(
            session: GeckoSession,
            permissions: Array<out String>?,
            callback: GeckoSession.PermissionDelegate.Callback,
        ) {
            main.post {
                val missing = permissions.orEmpty().filter {
                    ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
                }
                if (missing.isEmpty()) {
                    callback.grant()
                    return@post
                }
                val request = permissionRequest
                if (request == null) {
                    callback.reject()
                    return@post
                }
                pendingPermissionCallbacks.add(callback)
                runCatching { request(missing.toTypedArray()) }.onFailure {
                    pendingPermissionCallbacks.remove(callback)
                    callback.reject()
                }
            }
        }

        override fun onMediaPermissionRequest(
            session: GeckoSession,
            uri: String,
            video: Array<out GeckoSession.PermissionDelegate.MediaSource>?,
            audio: Array<out GeckoSession.PermissionDelegate.MediaSource>?,
            callback: GeckoSession.PermissionDelegate.MediaCallback,
        ) {
            // Camera/mic prompts come from the page; ask Android for the matching
            // runtime permissions rather than granting silently.
            val needed = ArrayList<String>()
            if (!video.isNullOrEmpty()) needed.add(android.Manifest.permission.CAMERA)
            if (!audio.isNullOrEmpty()) needed.add(android.Manifest.permission.RECORD_AUDIO)
            main.post {
                val missing = needed.filter {
                    ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
                }
                if (missing.isEmpty()) {
                    grantMedia(video, audio, callback)
                    return@post
                }
                val request = permissionRequest
                if (request == null) {
                    callback.reject()
                    return@post
                }
                val proxy = object : GeckoSession.PermissionDelegate.Callback {
                    override fun grant() = grantMedia(video, audio, callback)
                    override fun reject() = callback.reject()
                }
                pendingPermissionCallbacks.add(proxy)
                runCatching { request(missing.toTypedArray()) }.onFailure {
                    pendingPermissionCallbacks.remove(proxy)
                    callback.reject()
                }
            }
        }
    }

    private fun grantMedia(
        video: Array<out GeckoSession.PermissionDelegate.MediaSource>?,
        audio: Array<out GeckoSession.PermissionDelegate.MediaSource>?,
        callback: GeckoSession.PermissionDelegate.MediaCallback,
    ) {
        val videoId = video?.firstOrNull()?.id
        val audioId = audio?.firstOrNull()?.id
        runCatching {
            callback.grant(videoId, audioId)
        }.onFailure { callback.reject() }
    }

    /**
     * Extension-level delegate: the background page's port. Page content-script
     * ports arrive on the per-session delegates below.
     */
    private inner class ExtensionMessages : WebExtension.MessageDelegate {

        override fun onConnect(port: WebExtension.Port) {
            if (port.sender.environmentType != WebExtension.MessageSender.ENV_TYPE_EXTENSION) return
            main.post {
                attachBlockPort(port)
            }
        }
    }

    /** Session-level delegate: one per account, so ports know their slot. */
    private inner class SessionMessages(private val slot: Slot) : WebExtension.MessageDelegate {

        override fun onConnect(port: WebExtension.Port) {
            val fromExtension =
                port.sender.environmentType == WebExtension.MessageSender.ENV_TYPE_EXTENSION
            main.post {
                if (fromExtension) {
                    attachBlockPort(port)
                } else {
                    slot.pagePort?.let { runCatching { it.disconnect() } }
                    slot.pagePort = port
                    port.setDelegate(PortDelegate(slot))
                    runCatching {
                        port.postMessage(
                            JSONObject().apply {
                                put("cmd", "settings")
                                put("arg", JSONObject(settingsCache))
                            },
                        )
                    }
                }
            }
        }
    }

    private fun attachBlockPort(port: WebExtension.Port) {
        runCatching { blockPort?.disconnect() }
        blockPort = port
        port.setDelegate(PortDelegate(null))
        pushBlockingConfig()
    }

    private inner class PortDelegate(private val slot: Slot?) : WebExtension.PortDelegate {

        override fun onPortMessage(message: Any, p: WebExtension.Port) {
            val obj = when (message) {
                is JSONObject -> message
                is String -> runCatching { JSONObject(message) }.getOrNull()
                else -> null
            } ?: return
            main.post {
                if (slot == null) {
                    if (obj.optString("type") == "blocked") {
                        _blocked.value = obj.optInt("count", 0)
                    }
                } else if (p == slot.pagePort) {
                    handle(obj.optString("payload"), slot)
                }
            }
        }

        override fun onDisconnect(p: WebExtension.Port) {
            main.post {
                if (slot == null) {
                    if (blockPort === p) blockPort = null
                } else if (slot.pagePort === p) {
                    slot.pagePort = null
                }
            }
        }
    }

    companion object {
        private const val TAG = "intendgram"
        private const val BACKGROUND = 0xFF0A0A0C.toInt()
        private val DEBUGGABLE = dev.intendgram.BuildConfig.DEBUG

        /** Native app name both extension ports connect to. */
        const val NATIVE_APP = "intendgram"

        private const val CONTEXT_ID = "intendgram"
        private const val SETTINGS_URL = "https://www.instagram.com/accounts/settings/"

        /** Bundled extension: a `resource://android/assets/…` directory. */
        private const val EXTENSION_URI = "resource://android/assets/intendgram_ext/"
        private const val EXTENSION_ID = "intendgram@local"

        private val NON_WEB_SCHEMES = setOf(
            "mailto", "tel", "sms", "smsto", "whatsapp", "tg",
            "fb", "viber", "skype", "geo", "maps",
        )

        /** Schemes GeckoView should resolve itself, never hand to the OS. */
        private val SKIP_SCHEMES = setOf("about", "data", "blob", "javascript", "file", "resource")

        /**
         * Instagram's singular reel URL (`/reel/<code>/`, optionally behind the
         * creator's username). Rewritten to the plural viewer route.
         */
        private val REEL_LINK = Regex(
            """https?://(?:www\.)?instagram\.com(?:/[^/?#]+)?/reel/([A-Za-z0-9_-]+)/?(?:[?#].*)?$""",
            RegexOption.IGNORE_CASE,
        )
    }
}