package sanstudio.sanfile.com.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import sanstudio.sanfile.com.data.FileEntry
import sanstudio.sanfile.com.data.formatBytes
import sanstudio.sanfile.com.ui.AudioPlayerState
import sanstudio.sanfile.com.ui.ImagePreviewState
import sanstudio.sanfile.com.ui.TextPreviewState

@Composable
fun ImageLightboxDialog(
    state: ImagePreviewState,
    onDismiss: () -> Unit,
    onIndexChange: (Int) -> Unit,
    onShare: (FileEntry) -> Unit,
    onDetails: (FileEntry) -> Unit
) {
    val current = state.items.getOrNull(state.index) ?: return
    var bitmap by remember(current.path) { mutableStateOf<Bitmap?>(null) }
    var scale by remember(current.path) { mutableFloatStateOf(1f) }
    var offsetX by remember(current.path) { mutableFloatStateOf(0f) }
    var offsetY by remember(current.path) { mutableFloatStateOf(0f) }
    var activeFilter by remember { mutableStateOf(PhotoFilterMode.ORIGINAL) }

    LaunchedEffect(current.path) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(current.path, opts)
                var sample = 1
                while (opts.outWidth / sample > 1800 || opts.outHeight / sample > 1800) {
                    sample *= 2
                }
                BitmapFactory.decodeFile(
                    current.path,
                    BitmapFactory.Options().apply { inSampleSize = sample }
                )
            }.getOrNull()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap!!.asImageBitmap(),
                    contentDescription = current.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(current.path) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (scale * zoom).coerceIn(1f, 4f)
                                scale = nextScale
                                if (nextScale > 1f) {
                                    offsetX += pan.x
                                    offsetY += pan.y
                                } else {
                                    offsetX = 0f
                                    offsetY = 0f
                                }
                            }
                        }
                        .gpuPhotoFilter(activeFilter)
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offsetX,
                            translationY = offsetY
                        )
                )
            } else {
                CircularProgressIndicator(
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .align(Alignment.TopCenter),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, "Close", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        current.name,
                        color = Color.White,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "${state.index + 1} / ${state.items.size} • ${formatBytes(current.size)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.75f)
                    )
                }
                IconButton(onClick = { onDetails(current) }) {
                    Icon(Icons.Rounded.Info, "Details", tint = Color.White)
                }
                IconButton(onClick = { onShare(current) }) {
                    Icon(Icons.Rounded.Share, "Share", tint = Color.White)
                }
            }

            // Bottom GPU filters + prev/next controls
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .align(Alignment.BottomCenter)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    PhotoFilterMode.entries.forEach { mode ->
                        FilterChip(
                            selected = activeFilter == mode,
                            onClick = { activeFilter = mode },
                            label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                if (state.items.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalIconButton(
                            onClick = { if (state.index > 0) onIndexChange(state.index - 1) },
                            enabled = state.index > 0
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous")
                        }
                        TextButton(onClick = { scale = 1f; offsetX = 0f; offsetY = 0f }) {
                            Text("Reset zoom", color = Color.White)
                        }
                        FilledTonalIconButton(
                            onClick = { if (state.index < state.items.lastIndex) onIndexChange(state.index + 1) },
                            enabled = state.index < state.items.lastIndex
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AudioPlayerMiniBar(
    state: AudioPlayerState,
    onTogglePlayPause: () -> Unit,
    onSeek: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 8.dp,
        shadowElevation = 8.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.GraphicEq, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        state.entry.name,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "${formatDuration(state.positionMs)} / ${formatDuration(state.durationMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onTogglePlayPause) {
                    Icon(
                        if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (state.isPlaying) "Pause" else "Play"
                    )
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.Close, "Close player")
                }
            }
            if (state.durationMs > 0) {
                Slider(
                    value = state.positionMs.toFloat().coerceIn(0f, state.durationMs.toFloat()),
                    onValueChange = { onSeek(it.toInt()) },
                    valueRange = 0f..state.durationMs.toFloat(),
                    modifier = Modifier.height(24.dp)
                )
            }
        }
    }
}

private fun formatDuration(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val m = totalSec / 60
    val s = totalSec % 60
    return "%d:%02d".format(m, s)
}

@Composable
fun TextEditorDialog(
    textState: TextPreviewState,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onOpenExternal: () -> Unit
) {
    var editedText by remember(textState.entry.path) { mutableStateOf(textState.text) }
    var isEditing by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(textState.entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            if (isEditing) {
                OutlinedTextField(
                    value = editedText,
                    onValueChange = { editedText = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 340.dp),
                    textStyle = MaterialTheme.typography.bodySmall
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 140.dp, max = 320.dp)
                ) {
                    androidx.compose.foundation.lazy.LazyColumn(modifier = Modifier.padding(10.dp)) {
                        item {
                            Text(
                                editedText.ifBlank { "(Empty file)" },
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (isEditing) {
                Button(onClick = { onSave(editedText) }) { Text("Save") }
            } else {
                Button(onClick = { isEditing = true }) { Text("Edit") }
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onOpenExternal) { Text("Open with") }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    )
}
