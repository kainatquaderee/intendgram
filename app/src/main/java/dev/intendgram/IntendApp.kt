package dev.intendgram

import android.app.Application
import android.os.Build
import dev.intendgram.data.AccountStore
import dev.intendgram.data.SettingsStore
import dev.intendgram.web.WebEngine
import java.io.File
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings

/**
 * Holds the process-wide singletons. The [GeckoRuntime] and the [WebEngine]'s
 * GeckoView are created here, once, and live as long as the process — recreating
 * them on every rotation is the main source of jank on a page as heavy as
 * Instagram's.
 */
class IntendApp : Application() {

    lateinit var settings: SettingsStore
        private set

    lateinit var accounts: AccountStore
        private set

    lateinit var runtime: GeckoRuntime
        private set

    lateinit var engine: WebEngine
        private set

    override fun onCreate() {
        super.onCreate()

        // GeckoView runs its content processes (:tab, :gpu, :crashhelper, …) inside
        // this same app, and Android calls Application.onCreate in every one of them.
        // Creating the GeckoRuntime there would spawn a nested runtime, which spawns
        // more child processes — a fork storm that gets the whole app SIGKILLed.
        // Only the main process owns the runtime and the engine.
        if (!isMainProcess()) return

        settings = SettingsStore(this)
        accounts = AccountStore(this)

        val runtimeSettings = GeckoRuntimeSettings.Builder()
            .consoleOutput(BuildConfig.DEBUG)
            .remoteDebuggingEnabled(BuildConfig.DEBUG)
            .webManifest(false)
            .aboutConfigEnabled(false)
            .build()
        runtime = GeckoRuntime.create(this, runtimeSettings)

        engine = WebEngine(this, runtime, settings, accounts)
        engine.installExtension()
    }

    private fun isMainProcess(): Boolean {
        val name = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Application.getProcessName()
        } else {
            runCatching { File("/proc/self/cmdline").readText().trimEnd('\u0000') }.getOrNull()
        }
        return name == null || name == packageName
    }
}
