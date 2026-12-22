package dev.intendgram.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.intendgram.ui.theme.IGPalette
import dev.intendgram.web.ContextTarget

/**
 * Long-press sheet for links and images: share, open, copy, save. Replaces the
 * browser context menu Instagram's web app never provides on touch.
 */
@Composable
fun ContextMenuSheet(
    target: ContextTarget,
    onCopy: (String) -> Unit,
    onOpen: (String) -> Unit,
    onShare: (String) -> Unit,
    onSaveImage: (String) -> Unit,
    onShareImage: (String) -> Unit,
    onSaveVideo: (String) -> Unit,
    onShareVideo: (String) -> Unit,
    onDownloadPhoto: ((Int, Int) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        ) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(IGPalette.Elevated)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .padding(bottom = 22.dp),
            ) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    IGSheetHandle()
                }
                val preview = target.image ?: target.video ?: target.link
                if (!preview.isNullOrBlank()) {
                    Text(
                        preview,
                        style = MaterialTheme.typography.bodyMedium,
                        color = IGPalette.Muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    )
                }
                Spacer(Modifier.height(6.dp))

                val link = target.link?.takeIf { it.isNotBlank() }
                val image = target.image?.takeIf { it.isNotBlank() }
                val video = target.video?.takeIf { it.isNotBlank() }
                val hasPhotoCoords = target.x != 0 || target.y != 0

                if (link != null && image == null && video == null) {
                    SheetAction(Icons.Rounded.OpenInBrowser, "Open link") { onOpen(link) }
                    SheetAction(Icons.Rounded.Share, "Share link") { onShare(link) }
                    SheetAction(Icons.Rounded.ContentCopy, "Copy link") { onCopy(link) }
                }
                if (image != null) {
                    SheetAction(Icons.Rounded.Share, "Share image") { onShareImage(image) }
                    SheetAction(Icons.Rounded.Download, "Save image") { onSaveImage(image) }
                    SheetAction(Icons.Rounded.ContentCopy, "Copy image link") { onCopy(image) }
                    if (link != null) {
                        SheetAction(Icons.Rounded.OpenInBrowser, "Open link") { onOpen(link) }
                    }
                }
                if (video != null) {
                    SheetAction(Icons.Rounded.Share, "Share video") { onShareVideo(video) }
                    SheetAction(Icons.Rounded.Download, "Save video") { onSaveVideo(video) }
                    SheetAction(Icons.Rounded.ContentCopy, "Copy video link") { onCopy(video) }
                    if (link != null) {
                        SheetAction(Icons.Rounded.OpenInBrowser, "Open link") { onOpen(link) }
                    }
                }
                // Best-quality photo download: use the long-press point when
                // known, otherwise let the page pick the largest visible photo.
                if (onDownloadPhoto != null && (hasPhotoCoords || image != null)) {
                    SheetAction(Icons.Rounded.Download, "Download photo") {
                        onDownloadPhoto(target.x, target.y)
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = IGPalette.Text, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
            color = IGPalette.Text,
        )
    }
}
