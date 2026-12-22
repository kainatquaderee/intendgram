package dev.intendgram.ui

import android.widget.Toast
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import dev.intendgram.web.InAppPage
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
    val activityBadge by engine.activityBadge.collectAsStateWithLifecycle()
    val messageBadge by engine.messageBadge.collectAsStateWithLifecycle()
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
    val inApp by engine.inApp.collectAsStateWithLifecycle()
    val immersive = Urls.isImmersive(url)
    val chromeHidden = fullscreen || immersive || inApp != null

    var screen by rememberSaveable { mutableStateOf<Screen?>(null) }
    var showAccounts by remember { mutableStateOf(false) }
    var everReady by remember { mutableStateOf(false) }
    if (pageReady) everReady = true

    val activity = LocalActivity.current
    val activeUsername = accountList.firstOrNull { it.id == activeAccount }?.username
    val activeTab = tabFor(url, activeUsername)

    // Fullscreen and media viewers hide the bars; leaving brings them back until the OS restores us.
    FullscreenSystemBars(active = chromeHidden)

    BackHandler(enabled = fullscreen) { engine.closeFullscreen() }
    BackHandler(enabled = !fullscreen && contextMenu != null) { engine.dismissContextMenu() }
    BackHandler(enabled = !fullscreen && contextMenu == null && showAccounts) { showAccounts = false }
    BackHandler(enabled = !fullscreen && contextMenu == null && !showAccounts && screen != null) { screen = null }
    BackHandler(enabled = !fullscreen && contextMenu == null && !showAccounts && screen == null) {
        if (canBack) engine.back() else activity?.finish()
    }
    // First run: the disclaimer must be acknowledged, so swallow back until it is.
    BackHandler(enabled = !app.disclaimerAccepted) { /* must be acknowledged */ }
    // In-app browser overlay owns back while it is open: history first, then close.
    BackHandler(enabled = app.disclaimerAccepted && inApp != null) { engine.inAppBack() }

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
                if (inApp != null) {
                    InAppBar(
                        page = inApp!!,
                        onClose = engine::closeInApp,
                        onBack = engine::inAppBack,
                        onRefresh = engine::inAppReload,
                        onShare = engine::shareInApp,
                        onOpenExternal = engine::openInAppExternally,
                    )
                } else if (!chromeHidden) {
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
                        onSearch = engine::openSearch,
                        onCamera = engine::openCamera,
                        activityBadge = activityBadge,
                        messageBadge = messageBadge,
                        onSettings = { screen = Screen.Settings },
                        onActivity = { screen = Screen.Activity },
                        onNotifications = { engine.load("https://www.instagram.com/accounts/activity/") },
                        onMessages = { engine.load("https://www.instagram.com/direct/inbox/") },
                        onAccounts = { showAccounts = true },
                        onSharePage = engine::shareCurrent,
                        onCopyLink = {
                            clipboard.setText(AnnotatedString(url))
                            Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                        },
                        onOpenInBrowser = engine::openInBrowser,
                        onDownloadPhoto = { engine.resolvePhoto() },
                        onAbout = { screen = Screen.About },
                    )
                }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    AndroidView(factory = { engine.view(it) }, modifier = Modifier.fillMaxSize())
                    if (inApp != null) {
                        AndroidView(
                            factory = { engine.inAppView(it) },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    if (!everReady) Splash()
                }
            }
            if (!chromeHidden) {
                BottomNavBar(
                    active = activeTab,
                    onCreate = engine::openComposer,
                    onSelect = { tab ->
                        if (tab == activeTab) {
                            engine.tabTap()
                        } else {
                            when (tab) {
                                Tab.Home -> engine.load(Urls.HOME)
                                Tab.Explore -> engine.load("https://www.instagram.com/explore/")
                                Tab.Reels -> engine.load("https://www.instagram.com/reels/")
                                Tab.Create -> engine.openComposer()
                                Tab.Profile ->
                                    activeUsername?.let { engine.load("https://www.instagram.com/$it/") }
                                        ?: engine.load(Urls.HOME)
                            }
                        }
                    },
                )
            }
        }

        // Media viewers hide the shell bars, so give them a native escape hatch
        // in the same top-left spot Instagram puts its own back / close button,
        // and a matching download button at the top-right.
        if (immersive && screen == null && inApp == null) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 12.dp, top = 26.dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.42f))
                    .clickable { if (canBack) engine.back() else engine.goHome() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (url.contains("/stories/")) Icons.Rounded.Close
                    else Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp),
                )
            }
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 12.dp, top = 26.dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.42f))
                    .clickable { engine.resolvePhoto() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Download,
                    contentDescription = "Download photo",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp),
                )
            }
        }

        when (screen) {
            Screen.Settings -> NativeScreen("Settings", onClose = { screen = null }) {
                SettingsScreen(
                    settings = settings,
                    blocked = blocked,
                    adsHidden = adsHidden,
                    onClearCache = { engine.clearCache() },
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
                onSaveVideo = { url ->
                    engine.dismissContextMenu()
                    engine.saveVideo(url)
                },
                onShareVideo = { url ->
                    engine.dismissContextMenu()
                    engine.shareVideo(url)
                },
                onDownloadPhoto = { x, y ->
                    engine.dismissContextMenu()
                    engine.resolvePhoto(x, y)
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
    onSearch: () -> Unit,
    onCamera: () -> Unit,
    activityBadge: Int,
    messageBadge: Int,
    onSettings: () -> Unit,
    onActivity: () -> Unit,
    onNotifications: () -> Unit,
    onMessages: () -> Unit,
    onAccounts: () -> Unit,
    onSharePage: () -> Unit,
    onCopyLink: () -> Unit,
    onOpenInBrowser: () -> Unit,
    onDownloadPhoto: (() -> Unit)? = null,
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

            BarIcon(Icons.Rounded.Search, "Search", enabled = true, onClick = onSearch)
            if (onDownloadPhoto != null) {
                BarIcon(
                    Icons.Rounded.Download,
                    "Download photo",
                    enabled = true,
                    onClick = onDownloadPhoto,
                )
            }
            BarIcon(
                Icons.Outlined.FavoriteBorder,
                "Notifications",
                enabled = true,
                onClick = onNotifications,
                badge = activityBadge,
            )
            BarIcon(
                Icons.AutoMirrored.Outlined.Send,
                "Messages",
                enabled = true,
                onClick = onMessages,
                badge = messageBadge,
            )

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
                    MenuItem(Icons.Rounded.PhotoCamera, "Take photo", enabled = true) {
                        menu = false; onCamera()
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
                    MenuItem(Icons.Rounded.ContentCopy, "Copy link", enabled = true) {
                        menu = false; onCopyLink()
                    }
                    MenuItem(Icons.Rounded.OpenInBrowser, "Open in browser", enabled = true) {
                        menu = false; onOpenInBrowser()
                    }
                    MenuItem(Icons.Rounded.Download, "Download photo", enabled = onDownloadPhoto != null) {
                        menu = false; onDownloadPhoto?.invoke()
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

/**
 * Toolbar for the in-app browser overlay: close, page identity, reload and
 * "open in the system browser". Shaped like a native app's in-app browser, not
 * a desktop tab strip.
 */
@Composable
private fun InAppBar(
    page: InAppPage,
    onClose: () -> Unit,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onShare: () -> Unit,
    onOpenExternal: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().background(IGPalette.Canvas)) {
        Row(
            Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BarIcon(Icons.Rounded.Close, "Close", enabled = true, onClick = onClose)
            if (page.canBack) {
                BarIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", enabled = true, onClick = onBack)
            }
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                Text(
                    page.title.ifBlank { Urls.host(page.url) },
                    color = IGPalette.Text,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (page.title.isNotBlank()) {
                    Text(
                        Urls.host(page.url),
                        color = IGPalette.Dim,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            BarIcon(Icons.Rounded.Refresh, "Refresh", enabled = true, onClick = onRefresh)
            BarIcon(Icons.Rounded.Share, "Share", enabled = true, onClick = onShare)
            BarIcon(Icons.Rounded.OpenInBrowser, "Open in browser", enabled = true, onClick = onOpenExternal)
        }
        Box(Modifier.fillMaxWidth().height(2.dp)) {
            if (page.loading) {
                LinearProgressIndicator(
                    progress = { (page.progress.coerceIn(0, 100)) / 100f },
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
    badge: Int = 0,
) {
    IconButtonBox(onClick = { if (enabled) onClick() }) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (enabled) IGPalette.Text else IGPalette.Dim.copy(alpha = 0.5f),
                modifier = Modifier.size(22.dp),
            )
            if (badge > 0) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 4.dp, end = 2.dp)
                        .height(16.dp)
                        .widthIn(min = 16.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFFF3040))
                        .padding(horizontal = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (badge > 99) "99+" else badge.toString(),
                        color = Color.White,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 10.sp,
                    )
                }
            }
        }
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
