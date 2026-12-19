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
     * Third-party identity-provider pages ("Log in with Google/Apple"). These
     * must stay in the main view rather than going to the in-app browser or the
     * system one, because their redirect has to return to instagram.com and
     * finish the login there.
     */
    val SIGN_IN_HOSTS = listOf(
        "accounts.google.com",
        "appleid.apple.com",
    )

    /** True when [url] is a third-party sign-in page that must stay in-view. */
    fun isSignIn(url: String): Boolean {
        if (!isHttp(url)) return false
        val host = host(url)
        return SIGN_IN_HOSTS.any { host == it || host.endsWith(".$it") }
    }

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

    /**
     * True when [url] is a full-bleed media viewer — a single post, reel, TV
     * clip or story — the pages the Instagram app shows edge-to-edge with no
     * tab bar and no title bar. The root `/reels/` feed and a profile grid are
     * not included: those keep the shell's chrome.
     */
    fun isImmersive(url: String): Boolean {
        if (!isHttp(url)) return false
        val path = url.substringAfter("://", "")
            .substringAfter('/', "")
            .substringBefore('?')
            .substringBefore('#')
            .trim('/')
            .lowercase()
        if (path.isEmpty()) return false
        val parts = path.split('/')
        // /p/<code>, /reel/<code>, /reels/<code>, /tv/<code>
        if (parts.size >= 2 && parts[0] in setOf("p", "reel", "reels", "tv") && parts[1].isNotEmpty()) {
            return true
        }
        // /<username>/p/<code>, /<username>/reel/<code>, /<username>/tv/<code>
        if (parts.size >= 3 && parts[1] in setOf("p", "reel", "tv") && parts[2].isNotEmpty()) {
            return true
        }
        // /stories/<username>/<storyId>
        if (parts.size >= 3 && parts[0] == "stories" && parts[2].isNotEmpty()) return true
        return false
    }

    /**
     * Instagram wraps outbound links in its `l.instagram.com/?u=<encoded>` shim.
     * Following the shim inside the main view leaves a blank interstitial page
     * behind, so unwrap it and route straight to the real destination.
     */
    fun unwrapLink(url: String): String? {
        if (!isHttp(url)) return null
        val host = host(url)
        if (host != "l.instagram.com" && host != "lm.instagram.com") return null
        val query = url.substringAfter('?', "").substringBefore('#')
        val raw = query.split('&').firstOrNull { it.startsWith("u=") }?.substring(2) ?: return null
        val decoded = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrNull() ?: return null
        return decoded.takeIf {
            it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        }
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
