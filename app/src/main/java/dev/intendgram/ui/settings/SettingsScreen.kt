package dev.intendgram.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.intendgram.BuildConfig
import dev.intendgram.data.AppSettings
import dev.intendgram.data.SettingsStore
import dev.intendgram.ui.IGAction
import dev.intendgram.ui.IGGroup
import dev.intendgram.ui.IGRow
import dev.intendgram.ui.IGRowDivider
import dev.intendgram.ui.IGSwitchRow
import dev.intendgram.ui.theme.IGPalette

@Composable
fun SettingsScreen(
    settings: SettingsStore,
    blocked: Int,
    adsHidden: Int,
    onClearCache: () -> Unit,
    onClearData: () -> Unit,
    onAbout: () -> Unit,
) {
    val s = settings.current
    var confirmClear by remember { mutableStateOf(false) }

    fun update(block: (AppSettings) -> AppSettings) = settings.update(block)

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 32.dp),
    ) {
        IGGroup(
            title = "Blocking",
            footer = "Host blocking stops third-party ad and tracking servers. Sponsored posts are " +
                "served by Instagram itself, so they are removed inside the page instead.",
        ) {
            IGSwitchRow(
                title = "Ad blocker",
                subtitle = "Block ad and tracker hosts",
                checked = s.adBlockEnabled,
                onChange = { v -> update { it.copy(adBlockEnabled = v) } },
            )
            IGRowDivider()
            IGSwitchRow(
                title = "Hide sponsored posts",
                subtitle = "\"Sponsored\" and paid partnerships",
                checked = s.hideSponsored,
                onChange = { v -> update { it.copy(hideSponsored = v) } },
            )
            IGRowDivider()
            IGSwitchRow(
                title = "Hide suggested posts",
                subtitle = "\"Suggested for you\" filler in the feed",
                checked = s.hideSuggested,
                onChange = { v -> update { it.copy(hideSuggested = v) } },
            )
            IGRowDivider()
            IGRow(
                title = "This session",
                subtitle = "$blocked requests blocked · $adsHidden posts hidden",
            )
        }

        IGGroup(title = "Interface") {
            IGSwitchRow(
                title = "Hide Instagram header",
                subtitle = "Use only Intendgram's top bar",
                checked = s.hideInstagramChrome,
                onChange = { v -> update { it.copy(hideInstagramChrome = v) } },
            )
            IGRowDivider()
            IGSwitchRow(
                title = "Keep screen on",
                subtitle = "Never dim while the app is open (always on while video plays)",
                checked = s.keepScreenOn,
                onChange = { v -> update { it.copy(keepScreenOn = v) } },
            )
            IGRowDivider()
            IGSwitchRow(
                title = "Open links in system browser",
                subtitle = "Off = Instagram-style in-app browser",
                checked = s.openExternalLinks,
                onChange = { v -> update { it.copy(openExternalLinks = v) } },
            )
        }

        IGGroup(
            title = "Data",
            footer = "Clear cache frees disk space and keeps you signed in. Clearing data signs you out.",
        ) {
            IGAction(
                title = "Clear cache",
                onClick = onClearCache,
            )
            IGRowDivider()
            IGAction(
                title = "Clear Instagram data",
                tint = IGPalette.Accent,
                onClick = { confirmClear = true },
            )
        }

        IGGroup(title = "About") {
            IGRow(
                title = "Intendgram",
                subtitle = "Version ${BuildConfig.VERSION_NAME}",
                onClick = onAbout,
            )
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = IGPalette.Raised,
            title = { Text("Clear Instagram data?", color = IGPalette.Text) },
            text = {
                Text(
                    "This removes cookies and cached data and signs you out of Instagram in this app.",
                    color = IGPalette.Muted,
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; onClearData() }) {
                    Text("Clear", color = IGPalette.Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text("Cancel", color = IGPalette.Muted)
                }
            },
        )
    }
}
