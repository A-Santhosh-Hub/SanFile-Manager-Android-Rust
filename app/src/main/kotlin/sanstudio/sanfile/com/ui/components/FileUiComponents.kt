package sanstudio.sanfile.com.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sanstudio.sanfile.com.data.*
import sanstudio.sanfile.com.ui.ClipboardMode
import sanstudio.sanfile.com.ui.ClipboardOp
import sanstudio.sanfile.com.ui.theme.*

@Composable
fun FileThumbnailOrIcon(entry: FileEntry, size: Dp = 44.dp) {
    val context = LocalContext.current
    var bitmap by remember(entry.path, entry.modifiedMs) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(entry.path, entry.modifiedMs) {
        if (!entry.isDir && entry.category in setOf("image", "video", "apk")) {
            bitmap = ThumbnailLoader.loadThumbnail(context, entry)
        }
    }

    val shape = RoundedCornerShape(10.dp)
    if (bitmap != null) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = entry.name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            if (entry.category == "video") {
                Icon(
                    imageVector = Icons.Rounded.PlayCircleFilled,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.88f),
                    modifier = Modifier.size(size * 0.45f)
                )
            }
        }
    } else if (entry.isDir) {
        VivoFolderGraphic(name = entry.name, size = size)
    } else {
        val (icon, tint, bg) = when {
            entry.category == "image" -> Triple(Icons.Rounded.Image, SanBlue, Color(0xFFE8F1FF))
            entry.category == "video" -> Triple(Icons.Rounded.PlayCircle, SanPink, Color(0xFFFFEBEF))
            entry.category == "audio" -> Triple(Icons.Rounded.GraphicEq, SanDarkCharcoal, Color(0xFFECEEF3))
            entry.category == "document" -> Triple(Icons.Rounded.Description, SanAmber, Color(0xFFFFF4DB))
            entry.category == "apk" -> Triple(Icons.Rounded.Android, SanGreen, Color(0xFFE7F8EE))
            entry.category == "archive" -> Triple(Icons.Rounded.FolderZip, SanOrange, Color(0xFFFFF1E6))
            else -> Triple(Icons.AutoMirrored.Rounded.InsertDriveFile, Color(0xFF64748B), Color(0xFFF1F5F9))
        }
        Box(
            modifier = Modifier
                .size(size)
                .clip(shape)
                .background(bg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(size * 0.62f)
            )
        }
    }
}

@Composable
private fun VivoFolderGraphic(name: String, size: Dp) {
    val lower = name.lowercase()
    val badgeIcon = when {
        lower == "dcim" || lower == "pictures" || lower == "screenshots" -> Icons.Rounded.Landscape to Color(0xFF0EA5E9)
        lower == "movies" -> Icons.Rounded.PlayArrow to Color(0xFFF44E61)
        lower == "music" || lower == "recordings" -> Icons.Rounded.MusicNote to Color(0xFF282B36)
        lower == "download" || lower == "downloads" -> Icons.Rounded.Download to Color(0xFF0EA5E9)
        lower.contains("clone") -> Icons.Rounded.ContentCopy to Color(0xFFD97706)
        else -> null
    }
    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height
            val tabPath = Path().apply {
                moveTo(w * 0.08f, h * 0.24f)
                quadraticTo(w * 0.08f, h * 0.14f, w * 0.18f, h * 0.14f)
                lineTo(w * 0.38f, h * 0.14f)
                lineTo(w * 0.47f, h * 0.24f)
                lineTo(w * 0.84f, h * 0.24f)
                quadraticTo(w * 0.92f, h * 0.24f, w * 0.92f, h * 0.32f)
                lineTo(w * 0.92f, h * 0.80f)
                quadraticTo(w * 0.92f, h * 0.88f, w * 0.84f, h * 0.88f)
                lineTo(w * 0.16f, h * 0.88f)
                quadraticTo(w * 0.08f, h * 0.88f, w * 0.08f, h * 0.80f)
                close()
            }
            drawPath(tabPath, color = Color(0xFFE8BC47))
            drawRoundRect(
                color = Color(0xFFF4D066),
                topLeft = Offset(w * 0.08f, h * 0.27f),
                size = Size(w * 0.84f, h * 0.61f),
                cornerRadius = CornerRadius(w * 0.09f, w * 0.09f)
            )
        }
        if (badgeIcon != null) {
            Box(
                modifier = Modifier
                    .padding(top = size * 0.14f)
                    .size(size * 0.36f)
                    .clip(RoundedCornerShape(4.dp))
                    .background(badgeIcon.second.copy(alpha = 0.88f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(badgeIcon.first, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.24f))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileRowItem(
    entry: FileEntry,
    isSelected: Boolean,
    inSelectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val bgColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
    } else {
        Color.Transparent
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bgColor)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (inSelectionMode) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onClick() },
                modifier = Modifier.padding(end = 6.dp)
            )
        }
        FileThumbnailOrIcon(entry, size = 44.dp)
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = FontWeight.Normal,
                    fontSize = 15.5.sp
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            val sub = if (entry.isDir) {
                formatDateTime(entry.modifiedMs)
            } else {
                "${formatDateTime(entry.modifiedMs)}  •  ${formatBytes(entry.size)}"
            }
            Text(
                text = sub,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (entry.isDir) {
            val countText = entry.childCount?.toString() ?: ""
            if (countText.isNotEmpty()) {
                Text(
                    text = countText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 4.dp)
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileGridItem(
    entry: FileEntry,
    isSelected: Boolean,
    inSelectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        else MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Box(modifier = Modifier.padding(10.dp)) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                FileThumbnailOrIcon(entry, size = 64.dp)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (entry.isDir) "${entry.childCount ?: 0} items" else formatBytes(entry.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (inSelectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onClick() },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(24.dp)
                )
            }
        }
    }
}

@Composable
fun MultiSelectBottomBar(
    selectedEntries: List<FileEntry>,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit,
    onCompress: () -> Unit,
    onExtract: () -> Unit,
    onConvertToPdf: () -> Unit,
    onMoveToSafeBox: () -> Unit,
    onTag: () -> Unit,
    onDetails: () -> Unit
) {
    var moreExpanded by remember { mutableStateOf(false) }
    val singleEntry = selectedEntries.singleOrNull()
    val canExtract = singleEntry != null && !singleEntry.isDir && singleEntry.extension == "zip"
    val hasImages = selectedEntries.any { !it.isDir && it.category == "image" }
    val hasFiles = selectedEntries.any { !it.isDir }

    Surface(
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        color = MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ActionBarButton(Icons.Rounded.Share, "Share", enabled = selectedEntries.any { !it.isDir }, onClick = onShare)
            ActionBarButton(Icons.Rounded.ContentCopy, "Copy", onClick = onCopy)
            ActionBarButton(Icons.AutoMirrored.Rounded.DriveFileMove, "Move", onClick = onMove)
            ActionBarButton(Icons.Rounded.DeleteOutline, "Delete", tint = Color(0xFFDC2626), onClick = onDelete)

            Box {
                ActionBarButton(Icons.Rounded.MoreVert, "More", onClick = { moreExpanded = true })
                DropdownMenu(expanded = moreExpanded, onDismissRequest = { moreExpanded = false }) {
                    if (singleEntry != null) {
                        DropdownMenuItem(
                            text = { Text("Rename") },
                            leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                            onClick = { moreExpanded = false; onRename() }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Compress to ZIP") },
                        leadingIcon = { Icon(Icons.Rounded.FolderZip, null) },
                        onClick = { moreExpanded = false; onCompress() }
                    )
                    if (canExtract) {
                        DropdownMenuItem(
                            text = { Text("Extract ZIP here") },
                            leadingIcon = { Icon(Icons.Rounded.Unarchive, null) },
                            onClick = { moreExpanded = false; onExtract() }
                        )
                    }
                    if (hasImages) {
                        DropdownMenuItem(
                            text = { Text("Convert to PDF") },
                            leadingIcon = { Icon(Icons.Rounded.PictureAsPdf, null) },
                            onClick = { moreExpanded = false; onConvertToPdf() }
                        )
                    }
                    if (hasFiles) {
                        DropdownMenuItem(
                            text = { Text("Move to Safe Box") },
                            leadingIcon = { Icon(Icons.Rounded.EnhancedEncryption, null) },
                            onClick = { moreExpanded = false; onMoveToSafeBox() }
                        )
                    }
                    if (singleEntry != null) {
                        DropdownMenuItem(
                            text = { Text("Toggle Tag / Star") },
                            leadingIcon = { Icon(Icons.Rounded.BookmarkAdd, null) },
                            onClick = { moreExpanded = false; onTag() }
                        )
                        DropdownMenuItem(
                            text = { Text("Details & SHA-256") },
                            leadingIcon = { Icon(Icons.Rounded.Info, null) },
                            onClick = { moreExpanded = false; onDetails() }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionBarButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = label, tint = if (enabled) tint else tint.copy(alpha = 0.35f), modifier = Modifier.size(22.dp))
            Spacer(Modifier.height(2.dp))
            Text(label, fontSize = 11.sp, color = if (enabled) tint else tint.copy(alpha = 0.35f))
        }
    }
}

@Composable
fun PasteBannerBar(
    clipboard: ClipboardOp,
    onPasteHere: () -> Unit,
    onCancel: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        tonalElevation = 4.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (clipboard.mode == ClipboardMode.COPY) Icons.Rounded.ContentCopy else Icons.AutoMirrored.Rounded.DriveFileMove,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "${if (clipboard.mode == ClipboardMode.COPY) "Copy" else "Move"} ${clipboard.paths.size} item(s)",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onCancel) { Text("Cancel") }
            Spacer(Modifier.width(4.dp))
            Button(onClick = onPasteHere) { Text("Paste here") }
        }
    }
}

@Composable
fun InputTextDialog(
    title: String,
    initialValue: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var value by remember { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(onClick = { if (value.isNotBlank()) onConfirm(value.trim()) }) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun FileDetailsDialog(details: FileDetails, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(details.entry.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DetailLine("Type", if (details.entry.isDir) "Folder" else details.entry.mimeType)
                DetailLine("Path", details.entry.path)
                DetailLine(
                    "Size",
                    if (details.entry.isDir) {
                        "${formatBytes(details.recursiveBytes)} (${details.recursiveFiles} files, ${details.recursiveDirs} folders)"
                    } else {
                        "${formatBytes(details.entry.size)} (${details.entry.size} bytes)"
                    }
                )
                DetailLine("Modified", formatDateTime(details.entry.modifiedMs))
                DetailLine("Permissions", "${if (details.readable) "Read" else "-"} / ${if (details.writable) "Write" else "Read-Only"}")
                if (details.sha256 != null) {
                    DetailLine("SHA-256 (Rust)", details.sha256)
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun DetailLine(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun ZipPreviewDialog(
    zipState: sanstudio.sanfile.com.ui.ZipPreviewState,
    onDismiss: () -> Unit,
    onExtractHere: () -> Unit,
    onOpenExternal: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(zipState.entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "${zipState.contents.size} item(s) • Archive size ${formatBytes(zipState.entry.size)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider()
                Column(modifier = Modifier.heightIn(max = 260.dp)) {
                    zipState.contents.take(25).forEach { z ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                z.name,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (!z.isDir) {
                                Spacer(Modifier.width(8.dp))
                                Text(formatBytes(z.size), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (zipState.contents.size > 25) {
                        Text("...and ${zipState.contents.size - 25} more", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onExtractHere) { Text("Extract here") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onOpenExternal) { Text("Open with") }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    )
}

@Composable
fun ConfirmDeleteDialog(
    request: sanstudio.sanfile.com.ui.DeleteConfirmRequest,
    moveToTrashDefault: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (permanentOverride: Boolean) -> Unit
) {
    var permanent by remember(request) { mutableStateOf(request.forcePermanent || !moveToTrashDefault) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.WarningAmber, null, tint = Color(0xFFDC2626)) },
        title = { Text("Confirm Delete") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Are you sure you want to delete ${request.label}?",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                if (request.totalBytes > 0L) {
                    Text(
                        "Total size: ${formatBytes(request.totalBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (!request.forcePermanent) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Checkbox(
                            checked = permanent,
                            onCheckedChange = { permanent = it }
                        )
                        Text(
                            if (permanent) "Delete permanently (cannot undo)"
                            else "Move to Recently deleted (recoverable)",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                } else {
                    Text(
                        "These empty folders will be removed permanently.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(permanent) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
            ) {
                Text(if (permanent) "Delete Permanently" else "Move to Trash")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun TextPreviewDialog(
    textState: sanstudio.sanfile.com.ui.TextPreviewState,
    onDismiss: () -> Unit,
    onOpenExternal: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(textState.entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 320.dp)
            ) {
                androidx.compose.foundation.lazy.LazyColumn(modifier = Modifier.padding(10.dp)) {
                    item {
                        Text(
                            textState.text.ifBlank { "(Empty file)" },
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Close") }
        },
        dismissButton = {
            TextButton(onClick = onOpenExternal) { Text("Open with") }
        }
    )
}
