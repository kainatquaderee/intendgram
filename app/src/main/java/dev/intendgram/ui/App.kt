package dev.intendgram.ui

import android.app.Activity
import android.graphics.Color as AndroidColor
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.intendgram.core.Urls
import dev.intendgram.data.SettingsStore
import dev.intendgram.ui.settings.SettingsScreen
import dev.intendgram.ui.theme.IGPalette
import dev.intendgram.web.AdBlocker
import dev.intendgram.web.WebEngine

private enum class Screen { Settings, About }

/**
 * The whole native shell: one slim header, the WebView, and two native screens
 * (Settings, About) that cover it. Nothing here reimplements Instagram — the
 * point is to add an ad blocker and a header, and then get out of the way.
 */
@Composable
fun IntendgramRoot(
    engine: WebEngine,
    settings: SettingsStore,
    adBlocker: AdBlocker,
) {
    val app by settings.state.collectAsStateWithLifecycle()
    val url by engine.url.collectAsStateWithLifecycle()
    val progress by engine.progress.collectAsStateWithLifecycle()
    val loading by engine.loading.collectAsStateWithLifecycle()
    val canBack by engine.canGoBack.collectAsStateWithLifecycle()
    val canForward by engine.canGoForward.collectAsStateWithLifecycle()
    val blocked by engine.blocked.collectAsStateWithLifecycle()
    val adsHidden by engine.adsHidden.collectAsStateWithLifecycle()
    val pageReady by engine.pageReady.collectAsStateWithLifecycle()
    val fullscreen by engine.fullscreen.collectAsStateWithLifecycle()

    var screen by rememberSaveable { mutableStateOf<Screen?>(null) }
    var everReady by remember { mutableStateOf(false) }
    if (pageReady) everReady = true

    val context = LocalContext.current
    val activity = context as? Activity

    // Fullscreen hides the bars; leaving it brings them back until the OS restores us.
    FullscreenSystemBars(active = fullscreen != null)

    BackHandler(enabled = fullscreen != null) { engine.closeFullscreen() }
    BackHandler(enabled = fullscreen == null && screen != null) { screen = null }
    BackHandler(enabled = fullscreen == null && screen == null) {
        if (canBack) engine.back() else activity?.finish()
    }
    // First run: the disclaimer must be acknowledged, so swallow back until it is.
    BackHandler(enabled = !app.disclaimerAccepted) { /* must be acknowledged */ }

    Box(Modifier.fillMaxSize().background(IGPalette.Canvas)) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars),
        ) {
            TopBar(
                url = url,
                loading = loading,
                progress = progress,
                canBack = canBack,
                canForward = canForward,
                onBack = engine::back,
                onForward = engine::forward,
                onRefresh = engine::reload,
                onHome = engine::goHome,
                onSettings = { screen = Screen.Settings },
                onAbout = { screen = Screen.About },
            )
            Box(Modifier.fillMaxWidth().weight(1f)) {
                AndroidView(factory = { engine.view }, modifier = Modifier.fillMaxSize())
                if (!everReady) Splash()
            }
        }

        fullscreen?.let { fs ->
            FullscreenLayer(fs) { engine.closeFullscreen() }
        }

        when (screen) {
            Screen.Settings -> NativeScreen("Settings", onClose = { screen = null }) {
                SettingsScreen(
                    settings = settings,
                    blocked = blocked,
                    adsHidden = adsHidden,
                    onClearData = { engine.clearData() },
                    onAbout = { screen = Screen.About },
                )
            }
            Screen.About -> NativeScreen("About", onClose = { screen = null }) {
                AboutScreen()
            }
            null -> Unit
        }

        // First run, data-less: everything else is built and loading behind this,
        // but nothing is reachable until the disclaimer is acknowledged.
        if (!app.disclaimerAccepted) {
            DisclaimerScreen(onAccept = { settings.update { it.copy(disclaimerAccepted = true) } })
        }
    }
}

/**
 * The app header. Deliberately shaped like a phone app's title bar, not a browser
 * toolbar: on the feed it is the wordmark and one menu, and on any deeper screen
 * the wordmark is swapped for a back arrow — the same title/up-button swap a
 * native app does. Forward, refresh and home live behind the menu; a loading
 * line shows only while a page is in flight.
 */
@Composable
private fun TopBar(
    url: String,
    loading: Boolean,
    progress: Int,
    canBack: Boolean,
    canForward: Boolean,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onRefresh: () -> Unit,
    onHome: () -> Unit,
    onSettings: () -> Unit,
    onAbout: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val atRoot = Urls.isRoot(url)

    Column(Modifier.fillMaxWidth().background(IGPalette.Canvas)) {
        Row(
            Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (canBack && !atRoot) {
                BarIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", enabled = true, onClick = onBack)
                Spacer(Modifier.weight(1f))
            } else {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onHome)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Intendgram",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.4).sp,
                        ),
                        color = IGPalette.Text,
                    )
                    Spacer(Modifier.width(4.dp))
                    Box(Modifier.size(6.dp).clip(CircleShape).background(IGPalette.Accent))
                }
                Spacer(Modifier.weight(1f))
            }

            Box {
                BarIcon(Icons.Rounded.MoreVert, "Menu", enabled = true, onClick = { menu = true })
                DropdownMenu(
                    expanded = menu,
                    onDismissRequest = { menu = false },
                    containerColor = IGPalette.Raised,
                ) {
                    MenuItem(Icons.Rounded.Refresh, "Refresh", enabled = true) {
                        menu = false; onRefresh()
                    }
                    MenuItem(Icons.AutoMirrored.Rounded.ArrowForward, "Forward", enabled = canForward) {
                        menu = false; onForward()
                    }
                    MenuItem(Icons.Rounded.Home, "Home", enabled = true) {
                        menu = false; onHome()
                    }
                    MenuItem(Icons.Rounded.Settings, "Settings", enabled = true) {
                        menu = false; onSettings()
                    }
                    MenuItem(Icons.Rounded.Info, "About", enabled = true) {
                        menu = false; onAbout()
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(2.dp)) {
            if (loading) {
                LinearProgressIndicator(
                    progress = { (progress.coerceIn(0, 100)) / 100f },
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = IGPalette.Accent,
                    trackColor = IGPalette.Outline,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            }
        }
    }
}

@Composable
private fun MenuItem(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        enabled = enabled,
        text = { Text(label, color = if (enabled) IGPalette.Text else IGPalette.Dim) },
        leadingIcon = {
            Icon(
                icon,
                contentDescription = null,
                tint = if (enabled) IGPalette.Muted else IGPalette.Dim.copy(alpha = 0.5f),
                modifier = Modifier.size(20.dp),
            )
        },
        onClick = onClick,
    )
}

@Composable
private fun BarIcon(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    IconButtonBox(onClick = { if (enabled) onClick() }) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (enabled) IGPalette.Text else IGPalette.Dim.copy(alpha = 0.5f),
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun Splash() {
    Box(Modifier.fillMaxSize().background(IGPalette.Canvas), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Intendgram", style = MaterialTheme.typography.headlineMedium, color = IGPalette.Text)
            Spacer(Modifier.height(20.dp))
            CircularProgressIndicator(
                color = IGPalette.Accent,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(26.dp),
            )
        }
    }
}

@Composable
private fun FullscreenLayer(fs: WebEngine.Fullscreen, onClose: () -> Unit) {
    Box(Modifier.fillMaxSize().background(IGPalette.Canvas)) {
        AndroidView(
            factory = { ctx ->
                FrameLayout(ctx).apply {
                    setBackgroundColor(AndroidColor.BLACK)
                    (fs.view.parent as? ViewGroup)?.removeView(fs.view)
                    addView(
                        fs.view,
                        FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        ),
                    )
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        IconButtonBox(onClick = onClose) {
            Icon(Icons.Rounded.Close, contentDescription = "Close", tint = IGPalette.Text, modifier = Modifier.size(22.dp))
        }
    }
}

/** Full-screen native surface laid over the WebView (which stays alive below). */
@Composable
private fun NativeScreen(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(IGPalette.Canvas)
            .windowInsetsPadding(WindowInsets.systemBars),
    ) {
        IGScreenHeader(title, onClose)
        content()
    }
}

@Composable
private fun FullscreenSystemBars(active: Boolean) {
    val view = LocalContext.current as? Activity ?: return
    val window = view.window
    val controller = WindowCompat.getInsetsController(window, window.decorView)
    androidx.compose.runtime.DisposableEffect(active) {
        if (active) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { }
    }
}
