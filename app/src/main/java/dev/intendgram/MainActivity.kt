package dev.intendgram

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import dev.intendgram.core.Urls
import dev.intendgram.ui.IntendgramRoot
import dev.intendgram.ui.theme.IntendgramTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val app: IntendApp get() = application as IntendApp

    /** System document picker for file inputs on the page (photos, videos, etc.). */
    private val fileLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        app.engine.onFilePromptResult(result.resultCode == RESULT_OK, result.data)
    }

    /** Runtime permission prompts requested by the page (camera, microphone). */
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        app.engine.onPermissionResult(result.isNotEmpty() && result.values.all { it })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        app.engine.filePicker = { intent -> fileLauncher.launch(intent) }
        app.engine.permissionRequest = { perms -> permissionLauncher.launch(perms) }

        // A deep link already on screen (e.g. a recreate) wins; otherwise load it,
        // otherwise the start page.
        val target = linkFrom(intent)
        if (savedInstanceState == null) {
            app.engine.load(target ?: app.settings.current.startPage)
        }

        keepScreenOn()

        setContent {
            IntendgramTheme {
                IntendgramRoot(
                    engine = app.engine,
                    settings = app.settings,
                    accounts = app.accounts,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        linkFrom(intent)?.let { app.engine.load(it) }
    }

    override fun onStart() {
        super.onStart()
        app.engine.onHostStarted()
    }

    override fun onStop() {
        app.engine.onHostStopped()
        super.onStop()
    }

    override fun onDestroy() {
        if (isFinishing) app.engine.onHostDestroyed()
        super.onDestroy()
    }

    /** The URL an incoming intent asks for, or null. */
    private fun linkFrom(intent: Intent?): String? {
        intent ?: return null
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (text != null) return Urls.firstLink(text) ?: text.trim().takeIf { it.isNotEmpty() }
        }
        return intent.dataString?.takeIf { it.isNotEmpty() }
    }

    private fun keepScreenOn() {
        lifecycleScope.launch {
            kotlinx.coroutines.flow.combine(
                app.settings.state,
                app.engine.mediaPlaying,
            ) { s, playing -> s.keepScreenOn || playing }.collect { on ->
                if (on) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
    }
}
