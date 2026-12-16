package dev.intendgram.web

import android.content.Context
import android.util.Log
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

/**
 * Request-level ad and tracker blocking for [WebEngine]'s `shouldInterceptRequest`.
 *
 * Two layers:
 *  1. a host blacklist read from `assets/adblock_hosts.txt` (third-party ad and
 *     telemetry networks), with parent-domain matching so `a.b.tracker.com`
 *     matches `tracker.com`; and
 *  2. a short path list applied only on Instagram's own hosts, for its pure
 *     telemetry beacons — the feed's GraphQL must stay untouched.
 *
 * First-party "Sponsored" feed posts are not a URL problem at all; they are served
 * from instagram.com like any other post and are removed by `intendgram.js`.
 */
class AdBlocker(private val context: Context) {

    private val hosts: Set<String> by lazy { loadHosts() }

    /** Instagram paths that carry only telemetry, never content. */
    private val telemetryPaths = listOf(
        "/ajax/bz",
        "/logging_client_events",
        "/api/v1/logging",
    )

    private val instagramHosts = listOf("instagram.com", "cdninstagram.com")

    private fun loadHosts(): Set<String> = runCatching {
        context.assets.open(FILE).bufferedReader().useLines { lines ->
            lines
                .map { it.substringBefore('#').trim().lowercase() }
                .filter { it.isNotEmpty() && it.contains('.') }
                .toSet()
        }
    }.getOrElse {
        Log.e(TAG, "missing asset $FILE", it)
        emptySet()
    }

    /** True when [host] is blocked outright or shares a blocked parent domain. */
    fun isHostBlocked(host: String): Boolean {
        if (host.isEmpty()) return false
        if (host in hosts) return true
        var rest = host
        while (true) {
            val dot = rest.indexOf('.')
            if (dot < 0) return false
            rest = rest.substring(dot + 1)
            if (rest in hosts) return true
            if (!rest.contains('.')) return false
        }
    }

    private fun isTelemetryPath(url: String): Boolean {
        val rest = url.substringAfter("://", "")
        val host = rest.substringBefore('/').substringBefore(':').substringBefore('?').lowercase()
        if (instagramHosts.none { host == it || host.endsWith(".$it") }) return false
        val path = "/" + rest.substringAfter('/', "").substringBefore('?').substringBefore('#')
        return telemetryPaths.any { path.startsWith(it) }
    }

    fun shouldBlock(url: String): Boolean {
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return false
        val host = url.substringAfter("://", "").substringBefore('/').substringBefore(':').substringBefore('?').lowercase()
        if (host.isEmpty()) return false
        return isHostBlocked(host) || isTelemetryPath(url)
    }

    /**
     * A synthetic empty HTTP 200 standing in for a blocked request.
     *
     * Returning `null` from `shouldInterceptRequest` means "carry on with the real
     * request", so an empty 200 is the only way to actually kill one. The caller's
     * own `Origin` is echoed back (with credentials allowed) so a credentialed
     * cross-origin fetch reads the empty body instead of failing CORS and, in some
     * pages, retrying — a wildcard `*` would be rejected on a credentialed request
     * and cause exactly that retry.
     */
    fun blockedResponse(origin: String?): WebResourceResponse {
        val allowOrigin = origin?.takeIf { it.isNotBlank() && it != "null" }
        val headers = HashMap<String, String>(4)
        headers["Access-Control-Allow-Origin"] = allowOrigin ?: "*"
        headers["Access-Control-Allow-Methods"] = "GET, POST, OPTIONS"
        headers["Access-Control-Allow-Headers"] = "*"
        if (allowOrigin != null) headers["Access-Control-Allow-Credentials"] = "true"
        return WebResourceResponse(
            "text/plain",
            "utf-8",
            200,
            "OK",
            headers,
            ByteArrayInputStream(EMPTY),
        )
    }

    private companion object {
        const val TAG = "intendgram"
        const val FILE = "adblock_hosts.txt"
        val EMPTY = ByteArray(0)
    }
}
