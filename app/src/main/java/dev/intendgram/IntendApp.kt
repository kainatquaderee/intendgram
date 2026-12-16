package dev.intendgram

import android.app.Application
import dev.intendgram.data.SettingsStore
import dev.intendgram.web.AdBlocker
import dev.intendgram.web.WebEngine

/**
 * Holds the process-wide singletons. The [WebEngine]'s WebView is created here,
 * once, and lives as long as the process — recreating it on every rotation is
 * the main source of jank on a page as heavy as Instagram's.
 */
class IntendApp : Application() {

    lateinit var settings: SettingsStore
        private set

    lateinit var adBlocker: AdBlocker
        private set

    lateinit var engine: WebEngine
        private set

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
        adBlocker = AdBlocker(this)
        engine = WebEngine(this, settings, adBlocker)
    }
}
