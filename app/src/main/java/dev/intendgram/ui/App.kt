package dev.intendgram.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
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
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.automirrored.outlined.Send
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.intendgram.core.Urls
import dev.intendgram.data.AccountStore
import dev.intendgram.data.SettingsStore
import dev.intendgram.ui.activities.SettingsActivityScreen
import dev.intendgram.ui.settings.SettingsScreen
import dev.intendgram.web.WebShare
import dev.intendgram.ui.theme.IGPalette
import dev.intendgram.web.WebEngine

private enum class Screen { Settings, Activity, About }

/**
 * The whole native shell: one slim header, the web engine view, and two native
 * screens (Settings, About) that cover it. Nothing here reimplements Instagram —
 * the point is to add an ad blocker and a header, and then get out of the way.
 */
@Composable
fun IntendgramRoot(
    engine: WebEngine,
    settings: SettingsStore,
    accounts: AccountStore,
) {
    val app by settings.state.collectAsStateWithLifecycle()
    val accountList by accounts.state.collectAsStateWithLifecycle()
    val activeAccount by engine.activeAccount.collectAsStateWithLifecycle()
    val contextMenu by engine.contextMenu.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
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
    var showAccounts by remember { mutableStateOf(false) }
    var everReady by remember { mutableStateOf(false) }
    if (pageReady) everReady = true

    val activity = LocalActivity.current
    val activeUsername = accountList.firstOrNull { it.id == activeAccount }?.username
    val activeTab = tabFor(url, activeUsername)

    // Fullscreen hides the bars; leaving it brings them back until the OS restores us.
    FullscreenSystemBars(active = fullscreen)

    BackHandler(enabled = fullscreen) { engine.closeFullscreen() }
    BackHandler(enabled = !fullscreen && contextMenu != null) { engine.dismissContextMenu() }
    BackHandler(enabled = !fullscreen && contextMenu == null && showAccounts) { showAccounts = false }
    BackHandler(enabled = !fullscreen && contextMenu == null && !showAccounts && screen != null) { screen = null }
    BackHandler(enabled = !fullscreen && contextMenu == null && !showAccounts && screen == null) {
        if (canBack) engine.back() else activity?.finish()
    }
    // First run: the disclaimer must be acknowledged, so swallow back until it is.
    BackHandler(enabled = !app.disclaimerAccepted) { /* must be acknowledged */ }

    Box(Modifier.fillMaxSize().background(IGPalette.Canvas)) {
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .windowInsetsPadding(
                        WindowInsets.systemBars.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                    ),
            ) {
                if (!fullscreen) {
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
                        onActivity = { screen = Screen.Activity },
                        onNotifications = { engine.load("https://www.instagram.com/accounts/activity/") },
                        onMessages = { engine.load("https://www.instagram.com/direct/inbox/") },
                        onAccounts = { showAccounts = true },
                        onSharePage = engine::shareCurrent,
                        onOpenInBrowser = engine::openInBrowser,
                        onAbout = { screen = Screen.About },
                    )
                }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    AndroidView(factory = { engine.view(it) }, modifier = Modifier.fillMaxSize())
                    if (!everReady) Splash()
                }
            }
            if (!fullscreen) {
                BottomNavBar(
                    active = activeTab,
                    onCreate = { engine.load("https://www.instagram.com/create/select/") },
                    onSelect = { tab ->
                        when (tab) {
                            Tab.Home -> engine.load(Urls.HOME)
                            Tab.Explore -> engine.load("https://www.instagram.com/explore/")
                            Tab.Reels -> engine.load("https://www.instagram.com/reels/")
                            Tab.Create -> engine.load("https://www.instagram.com/create/select/")
                            Tab.Profile ->
                                activeUsername?.let { engine.load("https://www.instagram.com/$it/") }
                                    ?: engine.load(Urls.HOME)
                        }
                    },
                )
            }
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
            Screen.Activity -> Box(
                Modifier
                    .fillMaxSize()
                    .background(IGPalette.Canvas)
                    .windowInsetsPadding(WindowInsets.systemBars),
            ) {
                SettingsActivityScreen(
                    onBack = { screen = null },
                    onOpen = { labels, fallback ->
                        screen = null
                        engine.openSetting(labels, fallback)
                    },
                )
            }
            Screen.About -> NativeScreen("About", onClose = { screen = null }) {
                AboutScreen()
            }
            null -> Unit
        }

        if (showAccounts) {
            AccountSwitcherSheet(
                accounts = accountList,
                activeId = activeAccount,
                onSwitch = {
                    showAccounts = false
                    engine.switchAccount(it)
                },
                onAdd = {
                    showAccounts = false
                    engine.addAccount()
                },
                onRemove = { engine.removeAccount(it) },
                onMetaSettings = {
                    showAccounts = false
                    engine.openSetting(
                        listOf("Meta Account"),
                        "https://accountscenter.instagram.com/",
                    )
                },
                onDismiss = { showAccounts = false },
            )
        }

        contextMenu?.let { target ->
            ContextMenuSheet(
                target = target,
                onCopy = { text ->
                    clipboard.setText(AnnotatedString(text))
                    engine.dismissContextMenu()
                },
                onOpen = { link ->
                    engine.dismissContextMenu()
                    engine.load(link)
                },
                onShare = { link ->
                    engine.dismissContextMenu()
                    WebShare.shareText(context, link)
                },
                onSaveImage = { url ->
                    engine.dismissContextMenu()
                    engine.saveImage(url)
                },
                onShareImage = { url ->
                    engine.dismissContextMenu()
                    engine.shareImage(url)
                },
                onDismiss = engine::dismissContextMenu,
            )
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
    onActivity: () -> Unit,
    onNotifications: () -> Unit,
    onMessages: () -> Unit,
    onAccounts: () -> Unit,
    onSharePage: () -> Unit,
    onOpenInBrowser: () -> Unit,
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

            BarIcon(Icons.Outlined.FavoriteBorder, "Notifications", enabled = true, onClick = onNotifications)
            BarIcon(Icons.AutoMirrored.Outlined.Send, "Messages", enabled = true, onClick = onMessages)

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
                    MenuItem(Icons.Rounded.AccountCircle, "Switch account", enabled = true) {
                        menu = false; onAccounts()
                    }
                    MenuItem(Icons.Rounded.Tune, "Settings and activity", enabled = true) {
                        menu = false; onActivity()
                    }
                    MenuItem(Icons.Rounded.Settings, "Intendgram settings", enabled = true) {
                        menu = false; onSettings()
                    }
                    MenuItem(Icons.Rounded.Share, "Share page", enabled = true) {
                        menu = false; onSharePage()
                    }
                    MenuItem(Icons.Rounded.OpenInBrowser, "Open in browser", enabled = true) {
                        menu = false; onOpenInBrowser()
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

/** Full-screen native surface laid over the engine view (which stays alive below). */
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

/** Which bottom-bar tab the current URL belongs to, or null for a detail page. */
private fun tabFor(url: String, username: String?): Tab? {
    val path = url.substringAfter("://", "")
        .substringAfter('/', "")
        .substringBefore('?')
        .substringBefore('#')
        .trim('/')
        .lowercase()
    if (path.isEmpty() || path == "feed" || path == "feed/") return Tab.Home
    val first = path.substringBefore('/')
    return when (first) {
        "explore", "search" -> Tab.Explore
        "reels", "reel" -> Tab.Reels
        "create" -> Tab.Create
        else -> if (!username.isNullOrBlank() && first == username.lowercase()) Tab.Profile else null
    }
}

@Composable
private fun FullscreenSystemBars(active: Boolean) {
    val activity = LocalActivity.current ?: return
    val window = activity.window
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
