package dev.intendgram.ui.activities

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Accessibility
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Comment
import androidx.compose.material.icons.rounded.DynamicFeed
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PersonOff
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.SupervisorAccount
import androidx.compose.material.icons.rounded.Tablet
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.intendgram.ui.IconButtonBox
import dev.intendgram.ui.theme.IGPalette

private data class HubRow(
    val icon: ImageVector,
    val title: String,
    val subtitle: String? = null,
    val trailing: String? = null,
    val labels: List<String>,
    val fallback: String = "",
    val accent: Boolean = false,
)

private data class HubSection(val title: String, val rows: List<HubRow>)

private val SECTIONS = listOf(
    HubSection(
        "Your account",
        listOf(
            HubRow(
                icon = Icons.Rounded.AllInclusive,
                title = "Meta Account",
                subtitle = "Password, security, personal details, cross-profile experiences, ad preferences",
                labels = listOf("Meta Account"),
                fallback = "https://accountscenter.instagram.com/",
            ),
            HubRow(
                icon = Icons.Rounded.Edit,
                title = "Edit profile",
                labels = listOf("Edit profile"),
                fallback = "https://www.instagram.com/accounts/edit/",
            ),
        ),
    ),
    HubSection(
        "How you use Instagram",
        listOf(
            HubRow(
                icon = Icons.Rounded.BookmarkBorder,
                title = "Saved",
                labels = listOf("Saved"),
                fallback = "https://www.instagram.com/saved/",
            ),
            HubRow(
                icon = Icons.Rounded.History,
                title = "Archive",
                labels = listOf("Archiving and downloading", "Archive"),
                fallback = "https://www.instagram.com/your_activity/archive/",
            ),
            HubRow(
                icon = Icons.Rounded.ShowChart,
                title = "Your activity",
                labels = listOf("Your activity"),
                fallback = "https://www.instagram.com/your_activity/",
            ),
            HubRow(
                icon = Icons.Rounded.NotificationsNone,
                title = "Notifications",
                labels = listOf("Notifications"),
            ),
            HubRow(
                icon = Icons.Rounded.Schedule,
                title = "Time management",
                labels = listOf("Time management"),
            ),
            HubRow(
                icon = Icons.Rounded.Tablet,
                title = "Instagram for tablets",
                labels = listOf("Instagram for tablets"),
            ),
        ),
    ),
    HubSection(
        "Who can see your content",
        listOf(
            HubRow(
                icon = Icons.Rounded.Lock,
                title = "Account privacy",
                trailing = "Public",
                labels = listOf("Profile privacy", "Account privacy"),
            ),
            HubRow(
                icon = Icons.Rounded.StarBorder,
                title = "Close Friends",
                trailing = "0",
                labels = listOf("Close Friends"),
            ),
            HubRow(
                icon = Icons.Rounded.DynamicFeed,
                title = "Crossposting",
                labels = listOf("Crossposting"),
            ),
            HubRow(
                icon = Icons.Rounded.Block,
                title = "Blocked",
                labels = listOf("Blocked"),
            ),
            HubRow(
                icon = Icons.Rounded.VisibilityOff,
                title = "Story, live and location",
                labels = listOf("Story, live and location", "Hide story and live"),
            ),
            HubRow(
                icon = Icons.Rounded.PersonOff,
                title = "Restricted",
                labels = listOf("Restricted"),
            ),
            HubRow(
                icon = Icons.Rounded.FilterAlt,
                title = "Hidden Words",
                labels = listOf("Hidden Words"),
            ),
        ),
    ),
    HubSection(
        "How others can interact with you",
        listOf(
            HubRow(
                icon = Icons.Rounded.MailOutline,
                title = "Messages and story replies",
                labels = listOf("Messages and story replies"),
            ),
            HubRow(
                icon = Icons.Rounded.AlternateEmail,
                title = "Tags and mentions",
                labels = listOf("Tags and mentions"),
            ),
            HubRow(
                icon = Icons.Rounded.Comment,
                title = "Comments",
                labels = listOf("Comments"),
            ),
            HubRow(
                icon = Icons.Rounded.Repeat,
                title = "Sharing and reuse",
                labels = listOf("Sharing and reuse"),
            ),
            HubRow(
                icon = Icons.Rounded.VolumeOff,
                title = "Muted",
                labels = listOf("Muted"),
            ),
        ),
    ),
    HubSection(
        "What you see",
        listOf(
            HubRow(
                icon = Icons.Rounded.Tune,
                title = "Content preferences",
                labels = listOf("Content preferences"),
            ),
            HubRow(
                icon = Icons.Rounded.FavoriteBorder,
                title = "Like and share counts",
                labels = listOf("Like and share counts"),
            ),
        ),
    ),
    HubSection(
        "Your app and media",
        listOf(
            HubRow(
                icon = Icons.Rounded.Accessibility,
                title = "Accessibility",
                labels = listOf("Accessibility"),
            ),
            HubRow(
                icon = Icons.Rounded.Language,
                title = "Language",
                labels = listOf("Language"),
            ),
            HubRow(
                icon = Icons.Rounded.Apps,
                title = "App website permissions",
                labels = listOf("App website permissions"),
            ),
            HubRow(
                icon = Icons.Rounded.Groups,
                title = "Family Center",
                labels = listOf("Family Center"),
            ),
            HubRow(
                icon = Icons.Rounded.SupervisorAccount,
                title = "Supervision for Teen Accounts",
                labels = listOf("Supervision for Teen Accounts"),
            ),
            HubRow(
                icon = Icons.Rounded.Badge,
                title = "Profile type and tools",
                labels = listOf("Profile type and tools"),
            ),
            HubRow(
                icon = Icons.Rounded.Verified,
                title = "Meta Verified",
                labels = listOf("Meta Verified"),
            ),
            HubRow(
                icon = Icons.Rounded.QrCode2,
                title = "QR code",
                labels = listOf("QR code"),
            ),
        ),
    ),
    HubSection(
        "Support and more",
        listOf(
            HubRow(
                icon = Icons.Rounded.HelpOutline,
                title = "Help",
                labels = listOf("Help"),
            ),
            HubRow(
                icon = Icons.Rounded.Flag,
                title = "Report a problem",
                labels = listOf("Report a problem"),
            ),
            HubRow(
                icon = Icons.Rounded.MoreHoriz,
                title = "More",
                labels = listOf("More"),
            ),
            HubRow(
                icon = Icons.Rounded.Logout,
                title = "Log Out",
                labels = listOf("Log Out"),
                accent = true,
            ),
        ),
    ),
)

/**
 * A native "Settings and activity" hub in Instagram's own layout. Each row asks
 * the live page to open the real Instagram settings screen for that item, so
 * nothing is reimplemented — this is a fast, familiar launcher over the web app.
 */
@Composable
fun SettingsActivityScreen(
    onBack: () -> Unit,
    onOpen: (labels: List<String>, fallback: String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val q = query.trim().lowercase()

    Column(
        Modifier
            .fillMaxSize()
            .background(IGPalette.Canvas),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButtonBox(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = IGPalette.Text,
                    modifier = Modifier.size(24.dp),
                )
            }
            Text(
                "Settings and activity",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 21.sp,
                ),
                color = IGPalette.Text,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButtonBox(onClick = {
                onOpen(listOf("Meta Account"), "https://accountscenter.instagram.com/")
            }) {
                Icon(
                    Icons.Rounded.AllInclusive,
                    contentDescription = "Meta Account",
                    tint = IGPalette.Text,
                    modifier = Modifier.size(24.dp),
                )
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .height(46.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(IGPalette.Raised)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Rounded.Search,
                contentDescription = null,
                tint = IGPalette.Muted,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(
                        "Search",
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
                        color = IGPalette.Muted,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 16.sp,
                        color = IGPalette.Text,
                    ),
                    cursorBrush = SolidColor(IGPalette.Accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "Clear search",
                    tint = IGPalette.Muted,
                    modifier = Modifier
                        .size(20.dp)
                        .clickable { query = "" },
                )
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp),
        ) {
            SECTIONS.forEachIndexed { index, section ->
                val rows = if (q.isEmpty()) {
                    section.rows
                } else {
                    section.rows.filter {
                        it.title.lowercase().contains(q) ||
                            (it.subtitle?.lowercase()?.contains(q) == true)
                    }
                }
                if (rows.isEmpty()) return@forEachIndexed
                if (index > 0) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .height(8.dp)
                            .background(IGPalette.Elevated),
                    )
                }
                Text(
                    section.title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = IGPalette.Muted,
                    modifier = Modifier.padding(start = 18.dp, top = 16.dp, bottom = 4.dp),
                )
                rows.forEach { row ->
                    HubRowView(row) { onOpen(row.labels, row.fallback) }
                }
            }
        }
    }
}

@Composable
private fun HubRowView(row: HubRow, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            row.icon,
            contentDescription = null,
            tint = if (row.accent) IGPalette.Accent else IGPalette.Text,
            modifier = Modifier.size(26.dp),
        )
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text(
                row.title,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 16.sp,
                    color = if (row.accent) IGPalette.Accent else IGPalette.Text,
                ),
            )
            if (row.subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    row.subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = IGPalette.Muted,
                )
            }
        }
        if (row.trailing != null) {
            Spacer(Modifier.width(10.dp))
            Text(
                row.trailing,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                color = IGPalette.Muted,
            )
        }
        Spacer(Modifier.width(6.dp))
        Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = IGPalette.Muted,
            modifier = Modifier.size(24.dp),
        )
    }
}
