package dev.intendgram.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.intendgram.ui.theme.IGPalette

/** The five destinations Instagram's own bottom bar carries. */
enum class Tab(val label: String) {
    Home("Home"),
    Explore("Explore"),
    Reels("Reels"),
    Create("Create"),
    Profile("Profile"),
}

/**
 * Instagram-shaped bottom navigation. It does not own navigation state: the
 * engine's URL decides which tab is lit, so a link tapped inside the page still
 * lands on the right tab. Tapping an already-lit tab routes home for that tab.
 */
@Composable
fun BottomNavBar(
    active: Tab?,
    onCreate: () -> Unit,
    onSelect: (Tab) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(IGPalette.Elevated)
            .navigationBarsPadding(),
    ) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(IGPalette.Outline))
        Row(
            Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            TabButton(Tab.Home, active == Tab.Home, onSelect)
            TabButton(Tab.Explore, active == Tab.Explore, onSelect)
            TabButton(Tab.Reels, active == Tab.Reels, onSelect)
            TabButton(Tab.Create, active == Tab.Create, {}, onClick = onCreate)
            TabButton(Tab.Profile, active == Tab.Profile, onSelect)
        }
    }
}

private fun tabIcons(tab: Tab): Pair<ImageVector, ImageVector> = when (tab) {
    Tab.Home -> Icons.Rounded.Home to Icons.Outlined.Home
    Tab.Explore -> Icons.Rounded.Explore to Icons.Outlined.Explore
    Tab.Reels -> Icons.Rounded.PlayCircle to Icons.Outlined.PlayCircleOutline
    Tab.Create -> Icons.Rounded.AddCircle to Icons.Outlined.AddCircleOutline
    Tab.Profile -> Icons.Rounded.Person to Icons.Outlined.Person
}

@Composable
private fun TabButton(
    tab: Tab,
    selected: Boolean,
    onSelect: (Tab) -> Unit,
    onClick: (() -> Unit)? = null,
) {
    val (active, inactive) = tabIcons(tab)
    val tint: Color = if (selected) IGPalette.Text else IGPalette.Muted
    Column(
        Modifier
            .clip(CircleShape)
            .clickable { onClick?.invoke() ?: onSelect(tab) }
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            if (selected) active else inactive,
            contentDescription = tab.label,
            tint = tint,
            modifier = Modifier.size(25.dp),
        )
        if (selected) {
            Box(
                Modifier
                    .padding(top = 3.dp)
                    .size(4.dp)
                    .clip(CircleShape)
                    .background(IGPalette.Accent),
            )
        } else {
            Text(
                tab.label,
                color = IGPalette.Dim,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}