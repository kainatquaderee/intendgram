package dev.intendgram.data

import android.content.Context
import dev.intendgram.core.Urls
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * User-facing knobs. Pushed to the page over the bundled extension's native port
 * every time they change, so the page script can honour them without a reload.
 */
data class AppSettings(
    /** Master switch for the host blacklist in the extension's `webRequest` listener. */
    val adBlockEnabled: Boolean = true,
    /** Hide feed posts whose header reads "Sponsored" / "Paid partnership". */
    val hideSponsored: Boolean = true,
    /** Hide "Suggested for you" filler posts. */
    val hideSuggested: Boolean = true,
    /** Hide Instagram's own top header so the app has one header — ours. */
    val hideInstagramChrome: Boolean = true,
    /** Keep the screen awake while the app is in the foreground. */
    val keepScreenOn: Boolean = false,
    /** Open off-Instagram links in the system browser instead of the in-app browser. */
    val openExternalLinks: Boolean = false,
    /** Page loaded on a cold start with no deep link. */
    val startPage: String = Urls.HOME,
    /** Set once the first-run disclaimer has been acknowledged. Fresh installs read `false`. */
    val disclaimerAccepted: Boolean = false,
)

/**
 * SharedPreferences-backed store exposed as a [StateFlow]. Reads once on
 * construction, writes the whole set back on every change (small, so this is
 * cheaper than tracking keys).
 */
class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("intendgram", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())

    val state: StateFlow<AppSettings> = _state.asStateFlow()
    val current: AppSettings get() = _state.value

    fun update(block: (AppSettings) -> AppSettings) {
        val next = block(_state.value)
        if (next == _state.value) return
        write(next)
        _state.value = next
    }

    private fun read() = AppSettings(
        adBlockEnabled = prefs.getBoolean(K_AD_BLOCK, true),
        hideSponsored = prefs.getBoolean(K_HIDE_SPONSORED, true),
        hideSuggested = prefs.getBoolean(K_HIDE_SUGGESTED, true),
        hideInstagramChrome = prefs.getBoolean(K_HIDE_CHROME, true),
        keepScreenOn = prefs.getBoolean(K_KEEP_SCREEN_ON, false),
        openExternalLinks = prefs.getBoolean(K_OPEN_EXTERNAL, false),
        startPage = prefs.getString(K_START_PAGE, Urls.HOME)?.takeIf { it.isNotBlank() } ?: Urls.HOME,
        disclaimerAccepted = prefs.getBoolean(K_DISCLAIMER, false),
    )

    private fun write(s: AppSettings) = with(prefs.edit()) {
        putBoolean(K_AD_BLOCK, s.adBlockEnabled)
        putBoolean(K_HIDE_SPONSORED, s.hideSponsored)
        putBoolean(K_HIDE_SUGGESTED, s.hideSuggested)
        putBoolean(K_HIDE_CHROME, s.hideInstagramChrome)
        putBoolean(K_KEEP_SCREEN_ON, s.keepScreenOn)
        putBoolean(K_OPEN_EXTERNAL, s.openExternalLinks)
        putString(K_START_PAGE, s.startPage)
        putBoolean(K_DISCLAIMER, s.disclaimerAccepted)
        apply()
    }

    private companion object {
        const val K_AD_BLOCK = "adBlockEnabled"
        const val K_HIDE_SPONSORED = "hideSponsored"
        const val K_HIDE_SUGGESTED = "hideSuggested"
        const val K_HIDE_CHROME = "hideInstagramChrome"
        const val K_KEEP_SCREEN_ON = "keepScreenOn"
        const val K_OPEN_EXTERNAL = "openExternalLinks"
        const val K_START_PAGE = "startPage"
        const val K_DISCLAIMER = "disclaimerAccepted"
    }
}
