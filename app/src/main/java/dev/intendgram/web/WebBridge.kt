package dev.intendgram.web

/**
 * The page's handle on the host. Every method is called by the WebView on a
 * background thread, so nothing here may touch views — [WebEngine] hops to the
 * main thread itself.
 *
 * The page reaches this as `Intendgram.<method>(...)`.
 */
class WebBridge(private val engine: WebEngine) {

    @android.webkit.JavascriptInterface
    fun post(json: String) = engine.onPageMessage(json)

    @android.webkit.JavascriptInterface
    fun getSettings(): String = engine.settingsJson()

    @android.webkit.JavascriptInterface
    fun bridgeVersion(): Int = BRIDGE_VERSION

    companion object {
        /** Name the page uses: `window.Intendgram`. */
        const val NAME = "Intendgram"

        /** Bumped whenever the page/host message contract changes. */
        const val BRIDGE_VERSION = 1
    }
}
