package dev.intendgram.core

/**
 * URL predicates and deep-link extraction. Pure, so it is cheap to unit test
 * and safe to call from anywhere (page callbacks, intent handling, the client).
 */
object Urls {

    /** Where a cold start with no intent lands. */
    const val HOME = "https://www.instagram.com/"

    /**
     * Hosts the app keeps inside its own engine view. Instagram proper, plus the Meta
     * hosts its "log in with Facebook" flow and CDN assets bounce through — those
     * must NOT be treated as external, or tapping them would fling the user into
     * a browser mid-login.
     */
    val INTERNAL_HOSTS = listOf(
        "instagram.com",
        "cdninstagram.com",
        "facebook.com",
        "facebook.net",
        "fb.com",
        "fb.watch",
        "fbcdn.net",
        "messenger.com",
        "threads.net",
        "threads.com",
        "meta.com",
    )

    /** Host part of [url], or "" when it cannot be read. */
    fun host(url: String): String {
        val afterScheme = url.substringAfter("://", "")
        if (afterScheme.isEmpty()) return ""
        return afterScheme
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .substringBefore(':')
            .lowercase()
    }

    /** True when the app should handle [url] itself. */
    fun isInternal(url: String): Boolean {
        if (!isHttp(url)) return true // about:, data:, blob:, intent: — leave to the view
        val host = host(url)
        return INTERNAL_HOSTS.any { host == it || host.endsWith(".$it") }
    }

    /** True when [url] points outside the app and belongs in a real browser. */
    fun isExternal(url: String): Boolean = isHttp(url) && !isInternal(url)

    /**
     * Human-verification widgets (reCAPTCHA, hCaptcha, Arkose/FunCaptcha) are
     * third-party frames or popups that only work if they stay inside the view.
     * Sending them to a browser breaks sign-in and account challenges.
     */
    val CAPTCHA_HOSTS = listOf(
        "recaptcha.net",
        "hcaptcha.com",
        "arkoselabs.com",
        "funcaptcha.com",
    )

    /**
     * True when [url] belongs to a captcha/anti-bot provider. Google's
     * reCAPTCHA lives under google.com paths starting with `/recaptcha`, so a
     * plain google.com search link is still treated as external.
     */
    fun isCaptcha(url: String): Boolean {
        if (!isHttp(url)) return false
        val host = host(url)
        if (CAPTCHA_HOSTS.any { host == it || host.endsWith(".$it") }) return true
        if (host == "google.com" || host.endsWith(".google.com")) {
            val path = url.substringAfter("://", "").substringAfter('/', "")
                .substringBefore('?').substringBefore('#').lowercase()
            return path == "recaptcha" || path.startsWith("recaptcha/")
        }
        return false
    }

    /**
     * True when [url] is a site root — no path, or just "/". The header shows its
     * wordmark there (the feed) and a back arrow everywhere else, the same
     * title/up-button swap a native app makes.
     */
    fun isRoot(url: String): Boolean {
        val afterScheme = url.substringAfter("://", "")
        if (afterScheme.isEmpty()) return false
        return afterScheme.substringAfter('/', "").substringBefore('?').substringBefore('#').isEmpty()
    }

    private fun isHttp(url: String): Boolean =
        url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

    /**
     * First `http(s)://…` token in [text], or null. Used to pull a link out of a
     * shared plain-text body (ACTION_SEND) and out of Instagram's own copy-link
     * strings.
     */
    fun firstLink(text: String): String? {
        val start = listOf(text.indexOf("https://"), text.indexOf("http://"))
            .filter { it >= 0 }
            .minOrNull()
            ?: return null
        return text.substring(start)
            .takeWhile { !it.isWhitespace() }
            .trimEnd('.', ',', ')', ']', '"', '\'')
            .takeIf { it.length > 8 }
    }
}
