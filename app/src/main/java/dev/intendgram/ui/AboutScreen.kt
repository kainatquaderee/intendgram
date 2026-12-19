package dev.intendgram.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import dev.intendgram.BuildConfig
import dev.intendgram.R
import dev.intendgram.ui.theme.IGPalette

@Composable
fun AboutScreen() {
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 8.dp),
    ) {
        Text("Intendgram", style = MaterialTheme.typography.headlineMedium, color = IGPalette.Text)
        Spacer(Modifier.height(4.dp))
        Text(
            "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            style = MaterialTheme.typography.labelMedium,
            color = IGPalette.Dim,
        )

        Spacer(Modifier.height(22.dp))
        Text(
            "Instagram in a fast, ad-free shell.",
            style = MaterialTheme.typography.titleMedium,
            color = IGPalette.Text,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Intendgram wraps the Instagram website in Mozilla's GeckoView engine and adds a " +
                "small native layer around it: an ad and tracker blocker, feed-post filtering, " +
                "and a single clean header. The page itself is unchanged — you log in as you " +
                "normally would, and Instagram works exactly as it does in a browser.",
            style = MaterialTheme.typography.bodyMedium,
            color = IGPalette.Muted,
        )

        Spacer(Modifier.height(22.dp))
        Text(
            "Blocking",
            style = MaterialTheme.typography.titleSmall,
            color = IGPalette.Text,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "· Third-party ad, tracker and analytics hosts are blocked before they load.\n" +
                "· \"Sponsored\" and paid-partnership posts, and \"Suggested for you\" filler, are " +
                "stripped from the feed's own data before they render. They come from Instagram " +
                "itself, so they cannot be blocked by host.",
            style = MaterialTheme.typography.bodyMedium,
            color = IGPalette.Muted,
        )

        Spacer(Modifier.height(22.dp))
        Text(
            "Disclaimer",
            style = MaterialTheme.typography.titleSmall,
            color = IGPalette.Text,
        )
        Spacer(Modifier.height(8.dp))
        DisclaimerBlock()
        Spacer(Modifier.height(22.dp))
        Text(
            "Made by",
            style = MaterialTheme.typography.titleSmall,
            color = IGPalette.Text,
        )
        Spacer(Modifier.height(8.dp))
        AuthorCard()
        Spacer(Modifier.height(32.dp))
    }
}

/** The author credit: name, GitHub handle, and a tap-through to the profile. */
@Composable
private fun AuthorCard() {
    val uri = LocalUriHandler.current
    val url = stringResource(R.string.about_author_url)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(IGPalette.Elevated)
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Text(
            stringResource(R.string.about_author_name),
            style = MaterialTheme.typography.titleMedium,
            color = IGPalette.Text,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            stringResource(R.string.about_author_handle),
            style = MaterialTheme.typography.bodyMedium,
            color = IGPalette.Muted,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            url,
            style = MaterialTheme.typography.bodySmall,
            color = IGPalette.Accent,
            textDecoration = TextDecoration.Underline,
            modifier = Modifier.clickable { runCatching { uri.openUri(url) } },
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "Intendgram is free and open source. Bug reports and contributions are welcome.",
            style = MaterialTheme.typography.bodySmall,
            color = IGPalette.Dim,
        )
    }
}
