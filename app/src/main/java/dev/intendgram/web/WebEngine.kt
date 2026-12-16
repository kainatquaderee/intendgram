package dev.intendgram.web

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.net.toUri
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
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

/**
 * The single [WebView] the whole app is built around, plus everything that keeps
 * it honest: a URL/progress/nav state surface for the Compose chrome, the ad
 * blocker hook, the injected page script, and the two-way bridge.
 *
 * One instance lives as long as the process (see [dev.intendgram.IntendApp]); the
 * activity attaches [view] and never recreates it.
 */
class WebEngine(
    private val context: Context,
    private val settings: SettingsStore,
    private val adBlocker: AdBlocker,
) {

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val script: String by lazy { readAsset(SCRIPT) }
    private val documentStartSupported = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)

    private val _url = MutableStateFlow(Urls.HOME)
    private val _progress = MutableStateFlow(0)
    private val _loading = MutableStateFlow(false)
    private val _canGoBack = MutableStateFlow(false)
    private val _canGoForward = MutableStateFlow(false)
    private val _blocked = MutableStateFlow(0)
    private val _adsHidden = MutableStateFlow(0)
    private val _pageReady = MutableStateFlow(false)
    private val _fullscreen = MutableStateFlow<Fullscreen?>(null)

    /** Tracked current address (updated on pushState too, not just full loads). */
    val url: StateFlow<String> = _url.asStateFlow()
    val progress: StateFlow<Int> = _progress.asStateFlow()
    val loading: StateFlow<Boolean> = _loading.asStateFlow()
    val canGoBack: StateFlow<Boolean> = _canGoBack.asStateFlow()
    val canGoForward: StateFlow<Boolean> = _canGoForward.asStateFlow()

    /** Requests stopped by the host blacklist this session. */
    val blocked: StateFlow<Int> = _blocked.asStateFlow()

    /** Feed posts the page script hid this session. */
    val adsHidden: StateFlow<Int> = _adsHidden.asStateFlow()

    val pageReady: StateFlow<Boolean> = _pageReady.asStateFlow()

    /** Non-null while a page is presenting a full-screen video element. */
    val fullscreen: StateFlow<Fullscreen?> = _fullscreen.asStateFlow()

    /** Cached settings JSON; rebuilt only when settings actually change. */
    private var settingsCache: String = json(settings.current)
    private var settingsSource = settings.current

    val view: WebView = createView()

    init {
        scope.launch {
            settings.state.collect { s ->
                if (s != settingsSource) {
                    settingsSource = s
                    settingsCache = json(s)
                    pushSettings()
                }
            }
        }
    }

    // ------------------------------------------------------------------ setup

    @SuppressLint("SetJavaScriptEnabled")
    private fun createView(): WebView {
        val web = FillWebView(context)
        WebView.setWebContentsDebuggingEnabled(DEBUGGABLE)
        web.setBackgroundColor(BACKGROUND)
        web.layoutParams = android.view.ViewGroup.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
        )
        val flags = debugFlags()
        fun flag(k: String, def: Boolean) = when (flags[k]) { "1", "true" -> true; "0", "false" -> false; else -> def }
        if (flag("layer", true)) web.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        web.isScrollbarFadingEnabled = true

        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadsImagesAutomatically = true
            useWideViewPort = flag("wide", true)
            loadWithOverviewMode = flag("overview", true)
            mediaPlaybackRequiresUserGesture = false
            // Instagram is https-only; leave mixed content alone rather than
            // let it load insecure subresources.
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_DEFAULT
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            // Rasterise offscreen content ahead of the scroll — the difference
            // between a smooth feed and a stuttery one.
            setOffscreenPreRaster(true)
            userAgentString = MOBILE_UA
        }

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true)
        }

        web.addJavascriptInterface(WebBridge(this), WebBridge.NAME)
        web.webViewClient = EngineClient()
        web.webChromeClient = EngineChrome()
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) && script.isNotEmpty()) {
            WebViewCompat.addDocumentStartJavaScript(web, script, ALLOWED_ORIGINS)
        }
        return web
    }

    /**
     * Debug-only: extra WebView knobs from a pushed `webflags.txt`, so viewport
     * tuning can be A/B'd on a device without a rebuild. Format: `key=value` lines.
     * Ignored entirely in release builds.
     */
    private fun debugFlags(): Map<String, String> {
        if (!DEBUGGABLE) return emptyMap()
        val f = java.io.File(context.getExternalFilesDir(null), "webflags.txt")
        if (!f.exists()) return emptyMap()
        return runCatching {
            f.readLines().mapNotNull { line ->
                val i = line.indexOf('=')
                if (i <= 0) null else line.substring(0, i).trim() to line.substring(i + 1).trim()
            }.toMap()
        }.getOrDefault(emptyMap())
    }

    private fun readAsset(name: String): String =
        runCatching { context.assets.open(name).bufferedReader().use { it.readText() } }
            .getOrElse {
                Log.e(TAG, "missing asset $name", it)
                ""
            }

    // -------------------------------------------------------------- navigation

    // A WebView that starts loading while it is still unattached and 0x0 latches a
    // zero-height layout viewport: every page that sizes its root with vh/percent
    // (Instagram's Bloks login route) then collapses to nothing. So the first load
    // waits until the view is attached and measured; later loads go straight through.
    private var pending: String? = null
    private var pumpTries = 0
    private val pump = object : Runnable {
        override fun run() {
            val u = pending ?: return
            if ((view.isAttachedToWindow && view.width > 0 && view.height > 0) || pumpTries >= 200) {
                pending = null
                view.loadUrl(u)
            } else {
                pumpTries++
                main.postDelayed(this, 32)
            }
        }
    }

    fun load(url: String) {
        main.post {
            pending = url
            pumpTries = 0
            main.removeCallbacks(pump)
            pump.run()
        }
    }

    fun goHome() = load(settings.current.startPage)

    fun back() {
        main.post { if (view.canGoBack()) view.goBack() }
    }

    fun forward() {
        main.post { if (view.canGoForward()) view.goForward() }
    }

    fun reload() {
        main.post { view.reload() }
    }

    fun stop() {
        main.post { view.stopLoading() }
    }

    /** Wipes cookies/cache/storage and returns to the start page. */
    fun clearData() {
        main.post {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
            view.clearCache(true)
            view.clearHistory()
            _adsHidden.value = 0
            _blocked.value = 0
            view.loadUrl(settings.current.startPage)
        }
    }

    // -------------------------------------------------------------- page -> host

    /** Called by [WebBridge] on a WebView background thread. Never touch views here. */
    fun onPageMessage(json: String) {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return
        main.post { handle(o) }
    }

    private fun handle(o: JSONObject) {
        // Only the top frame speaks for the page; sub-frames run the same script.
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
        val js = "window.__ig && window.__ig.cmd(${payload(name, argJson)})"
        main.post { view.evaluateJavascript(js, null) }
    }

    private fun payload(name: String, argJson: String) =
        "{\"cmd\":${quote(name)},\"arg\":$argJson}"

    private fun pushSettings() = cmd("settings", settingsCache)

    /** Serialised by hand: this string is injected into a JavaScript expression. */
    private fun json(s: dev.intendgram.data.AppSettings): String = buildString {
        append('{')
        append("\"hideSponsored\":").append(s.hideSponsored).append(',')
        append("\"hideSuggested\":").append(s.hideSuggested).append(',')
        append("\"hideChrome\":").append(s.hideInstagramChrome)
        append('}')
    }

    /** Same payload the bridge hands back through `Intendgram.getSettings()`. */
    fun settingsJson(): String = settingsCache

    private fun quote(s: String): String = buildString {
        append('"')
        for (c in s) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c < ' ') append("\\u%04x".format(c.code)) else append(c)
            }
        }
        append('"')
    }

    // ----------------------------------------------------------- lifecycle

    fun onHostStarted() {
        main.post { view.onResume(); view.resumeTimers() }
    }

    fun onHostStopped() {
        main.post { view.onPause(); view.pauseTimers() }
    }

    fun onHostDestroyed() {
        scope.cancel()
        main.post {
            (view.parent as? android.view.ViewGroup)?.removeView(view)
            view.stopLoading()
            view.loadUrl("about:blank")
            view.destroy()
        }
    }

    // ------------------------------------------------------------- internals

    private fun refreshNav() {
        _canGoBack.value = view.canGoBack()
        _canGoForward.value = view.canGoForward()
    }

    private fun enterFullscreen(v: View, cb: WebChromeClient.CustomViewCallback?) {
        _fullscreen.value = Fullscreen(v, cb)
    }

    private fun exitFullscreen() {
        _fullscreen.value = null
    }

    /** Called by the chrome when the user leaves our full-screen overlay. */
    fun closeFullscreen() {
        val f = _fullscreen.value ?: return
        f.callback?.onCustomViewHidden() // -> EngineChrome.onHideCustomView -> exitFullscreen()
        if (_fullscreen.value === f) exitFullscreen() // fallback if the page never answers
    }

    private fun openExternal(url: String) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure { Log.w(TAG, "no handler for $url") }
    }

    private inner class EngineClient : WebViewClient() {

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (!settings.current.adBlockEnabled) return null
            val url = request.url.toString()
            if (!adBlocker.shouldBlock(url)) return null
            if (DEBUGGABLE) Log.d(TAG, "blocked $url")
            _blocked.value += 1
            // Echo the caller's own origin so a credentialed cross-origin fetch
            // can read the empty answer instead of tripping CORS and retrying.
            val origin = request.requestHeaders.entries
                .firstOrNull { it.key.equals("Origin", ignoreCase = true) }
                ?.value
                ?.takeIf { it.isNotBlank() }
            return adBlocker.blockedResponse(origin)
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            val scheme = request.url.scheme?.lowercase().orEmpty()
            // Instagram's own "open the app / Play Store" deep links. We ARE the
            // app, and we never hand off to Instagram Lite or the store.
            if (scheme == "instagram" || scheme == "intent" || scheme == "market") return true
            if (scheme != "http" && scheme != "https") {
                return if (scheme in NON_WEB_SCHEMES) {
                    openExternal(url); true
                } else {
                    false // about:, data:, blob:, javascript: — the view's business
                }
            }
            if (Urls.isExternal(url) && settings.current.openExternalLinks) {
                openExternal(url)
                return true
            }
            return false
        }

        override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
            _url.value = url.orEmpty()
            _loading.value = true
            _pageReady.value = false
            refreshNav()
            // Fallback for WebViews without document-start support.
            if (!documentStartSupported && script.isNotEmpty()) {
                view.evaluateJavascript(script, null)
            }
        }

        override fun onPageFinished(view: WebView, url: String) {
            _url.value = url.orEmpty()
            _loading.value = false
            refreshNav()
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            // Catches Instagram's client-side pushState navigations.
            _url.value = url.orEmpty()
            refreshNav()
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
            if (request.isForMainFrame) {
                Log.w(TAG, "main-frame error ${error.errorCode}: ${error.description} @ ${request.url}")
                _loading.value = false
            }
        }
    }

    private inner class EngineChrome : WebChromeClient() {

        override fun onProgressChanged(view: WebView, newProgress: Int) {
            _progress.value = newProgress
            _loading.value = newProgress < 100
            if (newProgress == 100) refreshNav()
        }

        override fun onShowCustomView(v: View, callback: CustomViewCallback?) {
            enterFullscreen(v, callback)
        }

        override fun onHideCustomView() {
            exitFullscreen()
        }

        override fun onConsoleMessage(msg: android.webkit.ConsoleMessage): Boolean {
            if (DEBUGGABLE) Log.d(TAG, "console ${msg.messageLevel()} ${msg.message()} @${msg.lineNumber()}")
            return true
        }
    }

    /** A page-presented full-screen view plus the handle to give it back. */
    class Fullscreen(val view: View, internal val callback: WebChromeClient.CustomViewCallback?)

    /**
     * A WebView that never keeps WRAP_CONTENT layout params.
     *
     * Chromium's AwLayoutSizer calls `setForceZeroLayoutHeight(layoutParams.height
     * == WRAP_CONTENT)` on every size/param change (AwContents.AwLayoutSizerDelegate
     * -> AwLayoutSizer.updateLayoutSettings). A WRAP_CONTENT height therefore forces
     * a 0-height layout viewport, which disables the viewport meta: any page that
     * sizes its root with vh/percent (all of Instagram's Bloks UI) renders blank
     * while innerHeight still reports the real height. Compose's AndroidView hands
     * the view default WRAP_CONTENT params just by adding it to a ViewGroup, so we
     * coerce them to fill before Chromium ever reads them.
     */
    private class FillWebView(context: Context) : WebView(context) {
        override fun setLayoutParams(params: android.view.ViewGroup.LayoutParams?) {
            val p = params ?: android.view.ViewGroup.LayoutParams(MATCH, MATCH)
            if (p.height == android.view.ViewGroup.LayoutParams.WRAP_CONTENT) p.height = MATCH
            if (p.width == android.view.ViewGroup.LayoutParams.WRAP_CONTENT) p.width = MATCH
            super.setLayoutParams(p)
        }

        private companion object {
            const val MATCH = android.view.ViewGroup.LayoutParams.MATCH_PARENT
        }
    }

    companion object {
        private const val TAG = "intendgram"
        private const val SCRIPT = "intendgram.js"
        private const val BACKGROUND = 0xFF0A0A0C.toInt()
        private val DEBUGGABLE = dev.intendgram.BuildConfig.DEBUG

        private const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        private val NON_WEB_SCHEMES = setOf(
            "mailto", "tel", "sms", "smsto", "whatsapp", "tg",
            "fb", "viber", "skype", "geo", "maps",
        )

        /** Origins the injected script (and bridge) is allowed to run on. */
        private val ALLOWED_ORIGINS: Set<String> = buildSet {
            for (h in Urls.INTERNAL_HOSTS) {
                add("https://$h")
                add("https://*.$h")
            }
        }
    }
}
