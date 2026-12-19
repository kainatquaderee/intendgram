package dev.intendgram.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.intendgram.ui.theme.IGPalette

/**
 * The first-run consent screen. Shown once, on a data-less install, before the
 * app is usable, so nobody can claim they were not told what this is: an
 * unofficial, open-source, browser-based client that simply shows Instagram.
 */
@Composable
fun DisclaimerScreen(onAccept: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(IGPalette.Canvas)
            .windowInsetsPadding(WindowInsets.systemBars),
    ) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 26.dp),
        ) {
            Spacer(Modifier.height(40.dp))

            IntendgramWordmark()

            Spacer(Modifier.height(30.dp))
            Text("Before you start", style = MaterialTheme.typography.headlineMedium, color = IGPalette.Text)
            Spacer(Modifier.height(12.dp))
            DisclaimerBlock()
            Spacer(Modifier.height(26.dp))
        }

        Column(Modifier.fillMaxWidth().padding(horizontal = 26.dp)) {
            Button(
                onClick = onAccept,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = IGPalette.Accent,
                    contentColor = IGPalette.OnAccent,
                ),
            ) {
                Text("I understand", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "You can read this again any time under About.",
                style = MaterialTheme.typography.labelMedium,
                color = IGPalette.Dim,
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            )
        }
    }
}

@Composable
private fun IntendgramWordmark() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Intendgram",
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
            ),
            color = IGPalette.Text,
        )
        Spacer(Modifier.width(5.dp))
        Box(Modifier.size(7.dp).clip(CircleShape).background(IGPalette.Accent))
    }
}

/**
 * The disclaimer copy itself: the one-line summary plus the four points.
 *
 * Shared by the first-run gate and by About, so the promise printed under the
 * gate button — "You can read this again any time under About." — stays
 * literally true and the two can never drift apart.
 */
@Composable
fun DisclaimerBlock() {
    Text(
        "Intendgram is an unofficial, free and open-source app. It is not the Instagram " +
            "app — it is a browser that shows Instagram.",
        style = MaterialTheme.typography.bodyLarge,
        color = IGPalette.Muted,
    )

    Spacer(Modifier.height(26.dp))
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(IGPalette.Elevated)
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Point(
            "Unofficial",
            "Not made by, affiliated with, endorsed by, or connected to Instagram or " +
                "Meta Platforms, Inc.",
        )
        Point(
            "Browser-based",
            "Intendgram shows the real instagram.com inside Mozilla's GeckoView browser " +
                "engine, bundled with the app. The page, your login and your feed all come " +
                "from Instagram itself.",
        )
        Point(
            "No servers of ours",
            "Intendgram has no backend, no analytics and no account. Nothing is sent " +
                "anywhere except to Instagram.",
        )
        Point(
            "Trademarks",
            "Instagram and its logo are trademarks of Meta Platforms, Inc., used here " +
                "only to describe what the app displays.",
        )
    }
}

@Composable
private fun Point(title: String, body: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
        Box(Modifier.padding(top = 7.dp).size(6.dp).clip(CircleShape).background(IGPalette.Accent))
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = IGPalette.Text)
            Spacer(Modifier.height(3.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = IGPalette.Muted)
        }
    }
}
