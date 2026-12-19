package dev.intendgram.web

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.net.toUri
import dev.intendgram.core.Urls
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

/**
 * The single [GeckoView] the whole app is built around, plus everything that keeps
 * it honest: a URL/progress/nav state surface for the Compose chrome, the bundled
 * page extension, and the two-way bridge to it.
 *
 * One instance lives as long as the process (see [dev.intendgram.IntendApp]); the
 * activity attaches [view] and never recreates it.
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

    /** The page's port (opened by the extension's content script). */
    private var pagePort: WebExtension.Port? = null

    /** The extension background page's port, used for blocking config/reports. */
    private var blockPort: WebExtension.Port? = null

    /** False until the bundled extension is installed and its scripts will run. */
    private var extensionReady = false

    /** A load asked for before the extension was ready, replayed once it is. */
    private var pendingUrl: String? = null

    /** Cached settings JSON; rebuilt only when settings actually change. */
    @Volatile
    private var settingsCache: String = json(settings.current)
    private var settingsSource = settings.current

    internal val session: GeckoSession = GeckoSession(
        GeckoSessionSettings.Builder()
            .contextId(CONTEXT_ID)
            .usePrivateMode(false)
            .displayMode(GeckoSessionSettings.DISPLAY_MODE_MINIMAL_UI)
            .viewportMode(GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
            .userAgentMode(GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
            .build(),
    )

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
            setSession(this@WebEngine.session)
        }
        _view = v
        return v
    }

    init {
        session.setContentDelegate(EngineContent())
        session.setProgressDelegate(EngineProgress())
        session.setNavigationDelegate(EngineNavigation())
        session.setPermissionDelegate(EnginePermissions())

        session.open(runtime)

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
     * Installs the bundled WebExtension and wires the two ways it can reach us:
     * the page's content script connects through this session's controller, while
     * the extension's own background page connects through the extension itself.
     *
     * Nothing is loaded until this resolves, so the page's very first document
     * already has the extension's scripts.
     */
    fun installExtension() {
        runtime.webExtensionController.ensureBuiltIn(EXTENSION_URI, EXTENSION_ID).accept(
            { ext ->
                if (ext == null) return@accept
                // Both message-delegate setters are UI-thread-only and GeckoResult's
                // callback thread is unspecified, so hop to the main thread explicitly.
                main.post {
                    session.webExtensionController.setMessageDelegate(ext, MessageDelegate(), NATIVE_APP)
                    ext.setMessageDelegate(MessageDelegate(), NATIVE_APP)
                    extensionReady = true
                    val pending = pendingUrl
                    pendingUrl = null
                    if (pending != null) session.loadUri(pending)
                }
            },
            { e -> Log.e(TAG, "extension register failed", e) },
        )
    }

    // -------------------------------------------------------------- navigation

    fun load(url: String) {
        main.post {
            if (!extensionReady) {
                pendingUrl = url
                return@post
            }
            session.loadUri(url)
        }
    }

    fun goHome() = load(settings.current.startPage)

    fun back() {
        main.post { if (_canGoBack.value) session.goBack() }
    }

    fun forward() {
        main.post { if (_canGoForward.value) session.goForward() }
    }

    fun reload() {
        main.post { session.reload() }
    }

    fun stop() {
        main.post { session.stop() }
    }

    /** Wipes cookies/cache/storage and returns to the start page. */
    fun clearData() {
        main.post {
            runtime.storageController.clearData(StorageController.ClearFlags.ALL)
            session.purgeHistory()
            _adsHidden.value = 0
            _blocked.value = 0
            session.loadUri(settings.current.startPage)
        }
    }

    // -------------------------------------------------------------- page -> host

    /** Handles one JSON message from the page. Always on the main thread. */
    private fun handle(json: String) {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return
        if (o.optInt("top", 1) != 1) return
        when (o.optString("type")) {
            "ready" -> {
                _pageReady.value = true
                pushSettings()
            }
            "blocked" -> _adsHidden.value = o.optInt("count", 0)
            "log" -> if (DEBUGGABLE) Log.d(TAG, "page: " + o.optString("msg"))
            else -> Unit
        }
    }

    // -------------------------------------------------------------- host -> page

    private fun cmd(name: String, argJson: String = "null") {
        main.post {
            val p = pagePort ?: return@post
            runCatching {
                p.postMessage(
                    JSONObject().apply {
                        put("cmd", name)
                        put("arg", JSONObject(argJson))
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

    // ----------------------------------------------------------- lifecycle

    fun onHostStarted() {
        main.post { session.setActive(true) }
    }

    fun onHostStopped() {
        main.post { session.setActive(false) }
    }

    fun onHostDestroyed() {
        scope.cancel()
        main.post {
            runCatching { pagePort?.disconnect() }
            runCatching { blockPort?.disconnect() }
            pagePort = null
            blockPort = null
            session.close()
        }
    }

    // ------------------------------------------------------------- internals

    private fun openExternal(url: String) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure { Log.w(TAG, "no handler for $url") }
    }

    /** Leave the page's full-screen element; the page is told via the browser. */
    fun closeFullscreen() {
        main.post { runCatching { session.exitFullScreen() } }
    }

    private inner class EngineContent : GeckoSession.ContentDelegate {

        override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
            _fullscreen.value = fullScreen
        }

        override fun onFirstContentfulPaint(session: GeckoSession) {
            if (DEBUGGABLE) Log.d(TAG, "first paint")
        }

        override fun onCrash(session: GeckoSession) {
            Log.w(TAG, "content crashed")
            _loading.value = false
        }

        override fun onKill(session: GeckoSession) {
            Log.w(TAG, "content killed")
        }
    }

    private inner class EngineProgress : GeckoSession.ProgressDelegate {

        override fun onPageStart(session: GeckoSession, url: String) {
            _url.value = url
            _loading.value = true
            _pageReady.value = false
        }

        override fun onPageStop(session: GeckoSession, success: Boolean) {
            _loading.value = false
            if (success) _progress.value = 100
        }

        override fun onProgressChange(session: GeckoSession, progress: Int) {
            _progress.value = progress
            _loading.value = progress < 100
        }

        override fun onSessionStateChange(session: GeckoSession, state: GeckoSession.SessionState) {}
    }

    private inner class EngineNavigation : GeckoSession.NavigationDelegate {

        override fun onLocationChange(
            session: GeckoSession,
            url: String?,
            perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
            hasUserGesture: Boolean,
        ) {
            _url.value = url.orEmpty()
        }

        override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
            _canGoBack.value = canGoBack
        }

        override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
            _canGoForward.value = canGoForward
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
            if (scheme != "http" && scheme != "https" && scheme !in SKIP_SCHEMES) {
                return if (scheme in NON_WEB_SCHEMES) {
                    openExternal(uri)
                    GeckoResult.deny()
                } else {
                    null // about:, data:, blob: — the view's business
                }
            }
            // Popups cannot get their own view here, so auth/captcha helpers
            // (and everything when external links are off) load in this one.
            if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW) {
                if (Urls.isInternal(uri) || Urls.isCaptcha(uri) || !settings.current.openExternalLinks) {
                    main.post { session.loadUri(uri) }
                    return GeckoResult.deny()
                }
            }
            // Captcha widgets and social-login helpers must stay in this view,
            // whether they load as a top-level page, an iframe or a popup.
            if (Urls.isCaptcha(uri)) return null
            if (Urls.isExternal(uri) && settings.current.openExternalLinks) {
                openExternal(uri)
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

    private inner class EnginePermissions : GeckoSession.PermissionDelegate {

        override fun onContentPermissionRequest(
            session: GeckoSession,
            perm: GeckoSession.PermissionDelegate.ContentPermission,
        ): GeckoResult<Int> {
            // Autoplay is what keeps the feed alive; everything else prompts.
            return when (perm.permission) {
                GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE,
                GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE,
                -> GeckoResult.fromValue(GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW)
                else -> GeckoResult.fromValue(GeckoSession.PermissionDelegate.ContentPermission.VALUE_PROMPT)
            }
        }
    }

    /**
     * One delegate for both ports. The page's content-script port carries the
     * page's reports; the background page's port carries blocking counts. Which
     * one it is comes from the sender's environment.
     */
    private inner class MessageDelegate : WebExtension.MessageDelegate {

        override fun onConnect(port: WebExtension.Port) {
            val fromExtension =
                port.sender.environmentType == WebExtension.MessageSender.ENV_TYPE_EXTENSION
            main.post {
                if (fromExtension) {
                    blockPort = port
                    port.setDelegate(PortDelegate())
                    pushBlockingConfig()
                } else {
                    pagePort = port
                    port.setDelegate(PortDelegate())
                    pushSettings()
                }
            }
        }
    }

    private inner class PortDelegate : WebExtension.PortDelegate {

        override fun onPortMessage(message: Any, p: WebExtension.Port) {
            val obj = when (message) {
                is JSONObject -> message
                is String -> runCatching { JSONObject(message) }.getOrNull()
                else -> null
            } ?: return
            main.post {
                when (p) {
                    blockPort -> if (obj.optString("type") == "blocked") {
                        _blocked.value = obj.optInt("count", 0)
                    }
                    pagePort -> handle(obj.optString("payload"))
                    else -> Unit
                }
            }
        }

        override fun onDisconnect(p: WebExtension.Port) {
            main.post {
                if (pagePort === p) pagePort = null
                if (blockPort === p) blockPort = null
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

        /** Bundled extension: a `resource://android/assets/…` directory. */
        private const val EXTENSION_URI = "resource://android/assets/intendgram_ext/"
        private const val EXTENSION_ID = "intendgram@dev.intendgram"

        private val NON_WEB_SCHEMES = setOf(
            "mailto", "tel", "sms", "smsto", "whatsapp", "tg",
            "fb", "viber", "skype", "geo", "maps",
        )

        /** Schemes GeckoView should resolve itself, never hand to the OS. */
        private val SKIP_SCHEMES = setOf("about", "data", "blob", "javascript", "file", "resource")
    }
}
