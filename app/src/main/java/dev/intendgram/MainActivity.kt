package dev.intendgram

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import dev.intendgram.core.Urls
import dev.intendgram.ui.IntendgramRoot
import dev.intendgram.web.WebNotifications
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

    /** Output of the native "Take photo" camera action. */
    private var cameraUri: Uri? = null
    private val cameraLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { ok ->
        val uri = cameraUri
        cameraUri = null
        if (ok && uri != null) app.engine.openShared(listOf(uri), "image/jpeg")
    }
    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) takePhoto() else {
            Toast.makeText(this, "Camera permission needed", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        app.engine.filePicker = { intent -> fileLauncher.launch(intent) }
        app.engine.permissionRequest = { perms -> permissionLauncher.launch(perms) }
        app.engine.cameraRequest = { takePhoto() }

        // A notification tap should reach the page before anything else; a deep
        // link already on screen (e.g. a recreate) wins, otherwise load it,
        // otherwise the start page.
        WebNotifications.handleIntent(intent)
        val target = linkFrom(intent)
        if (savedInstanceState == null) {
            app.engine.load(target ?: app.settings.current.startPage)
        }
        sharedUris(intent)?.let { app.engine.openShared(it, intent.type) }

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
        WebNotifications.handleIntent(intent)
        linkFrom(intent)?.let { app.engine.load(it) }
        sharedUris(intent)?.let { app.engine.openShared(it, intent.type) }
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

    /** Launches the system camera for a new post/story photo. */
    private fun takePhoto() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            return
        }
        val dir = java.io.File(cacheDir, "camera").apply { mkdirs() }
        val file = java.io.File(dir, "camera_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        cameraUri = uri
        runCatching { cameraLauncher.launch(uri) }.onFailure {
            cameraUri = null
            Toast.makeText(this, "Camera unavailable", Toast.LENGTH_SHORT).show()
        }
    }

    /** The URL an incoming intent asks for, or null. */
    private fun linkFrom(intent: Intent?): String? {
        intent ?: return null
        if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (text != null) return Urls.firstLink(text) ?: text.trim().takeIf { it.isNotEmpty() }
        }
        return intent.dataString?.takeIf { it.isNotEmpty() }
    }

    /** Images/videos shared into the app from the Android share sheet. */
    private fun sharedUris(intent: Intent?): List<android.net.Uri>? {
        intent ?: return null
        val multi = intent.action == Intent.ACTION_SEND_MULTIPLE
        if (intent.action != Intent.ACTION_SEND && !multi) return null
        val type = intent.type.orEmpty()
        if (!type.startsWith("image/") && !type.startsWith("video/")) return null
        val out = ArrayList<android.net.Uri>()
        val clip = intent.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) clip.getItemAt(i)?.uri?.let(out::add)
        }
        if (multi) {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra<android.net.Uri>(Intent.EXTRA_STREAM)?.let(out::addAll)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)?.let(out::add)
        }
        return out.takeIf { it.isNotEmpty() }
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
