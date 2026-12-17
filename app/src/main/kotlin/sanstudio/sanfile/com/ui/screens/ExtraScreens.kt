package sanstudio.sanfile.com.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sanstudio.sanfile.com.data.*
import sanstudio.sanfile.com.ui.*
import sanstudio.sanfile.com.ui.components.GpuComputeHeatmapBanner
import sanstudio.sanfile.com.ui.theme.*
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SafeBoxScreen(uiState: SanFileUiState, vm: SanFileViewModel) {
    val status = uiState.safeBoxStatus
    var pinInput by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Safe Box") },
                navigationIcon = {
                    IconButton(onClick = { vm.navigateBack() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                    }
                },
                actions = {
                    if (uiState.safeBoxPin != null) {
                        IconButton(onClick = { vm.lockSafeBoxSession() }) {
                            Icon(Icons.Rounded.Lock, "Lock Safe Box")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (uiState.safeBoxPin == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(28.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    Icons.Rounded.EnhancedEncryption,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(64.dp)
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    if (status?.hasPin == true) "Unlock Safe Box" else "Set Safe Box PIN",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (status?.hasPin == true) {
                        "${status.itemCount} encrypted file(s) (${formatBytes(status.totalBytes)}). Enter PIN to unlock."
                    } else {
                        "Files moved to Safe Box are encrypted natively by Rust into app-private storage."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(18.dp))
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { pinInput = it },
                    label = { Text("PIN (4+ characters)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = {
                        if (status?.hasPin == true) vm.unlockSafeBox(pinInput)
                        else vm.setupSafeBoxPin(pinInput)
                    },
                    enabled = pinInput.trim().length >= 4,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (status?.hasPin == true) "Unlock" else "Create PIN & Open")
                }
            }
        } else {
            val items = uiState.safeBoxItems
            if (items.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(innerPadding),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
                        Icon(Icons.Rounded.LockOpen, null, modifier = Modifier.size(52.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Safe Box is empty.\nSelect any file in Browser -> More -> Move to Safe Box.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(innerPadding),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(items, key = { it.id }) { item ->
                        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Lock, null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.originalName, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${formatBytes(item.size)} • ${formatDateTime(item.lockedAtMs)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                TextButton(onClick = { vm.unlockSafeItems(listOf(item.id)) }) {
                                    Text("Restore")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageBreakdownScreen(uiState: SanFileUiState, vm: SanFileViewModel) {
    val ov = uiState.overview
    val cats = ov?.categories ?: CategoryCounts()
    val storage = ov?.storage
    val total = (storage?.totalBytes ?: 1L).coerceAtLeast(1L)
    val avail = storage?.availableBytes ?: 0L
    val used = storage?.usedBytes ?: 0L
    val categorizedSum = cats.imagesBytes + cats.videosBytes + cats.audioBytes +
            cats.documentsBytes + cats.apksBytes + cats.archivesBytes
    val otherSystemBytes = (used - categorizedSum).coerceAtLeast(0L)

    val segments = listOf(
        Triple("Images", cats.imagesBytes, SanBlue) to "images",
        Triple("Videos", cats.videosBytes, SanPink) to "videos",
        Triple("Audio", cats.audioBytes, SanDarkCharcoal) to "audio",
        Triple("Documents", cats.documentsBytes, SanAmber) to "documents",
        Triple("APKs", cats.apksBytes, SanGreen) to "apks",
        Triple("Archives", cats.archivesBytes, SanOrange) to "archives",
        Triple("System & Other", otherSystemBytes, Color(0xFF94A3B8)) to ""
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Storage Analysis") },
                navigationIcon = {
                    IconButton(onClick = { vm.navigateBack() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Column {
                                Text("Used", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(formatBytes(used), style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold))
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("Available", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("${formatBytes(avail)} / ${formatBytes(total)}", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                            }
                        }

                        // GPU-rendered animated storage wave + GLES 3.1 compute spectrum
                        val usedRatio = (used.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(26.dp)
                                .clip(RoundedCornerShape(10.dp))
                        ) {
                            GpuComputeHeatmapBanner(gpu = ov?.gpu ?: GpuTelemetry(), fillRatio = usedRatio, modifier = Modifier.fillMaxSize())
                        }
                        if (ov?.gpu?.gpuActive == true) {
                            Text(
                                String.format(
                                    Locale.US,
                                    "GPU: %s • Compute: %.2f ms (%d workgroups)",
                                    ov.gpu.shortName(),
                                    ov.gpu.gpuElapsedMs,
                                    ov.gpu.gpuWorkgroups
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(12.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            segments.forEach { (triple, _) ->
                                val frac = (triple.second.toFloat() / total.toFloat()).coerceAtLeast(0f)
                                if (frac > 0.005f) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .weight(frac)
                                            .background(triple.third)
                                    )
                                }
                            }
                            val freeFrac = (avail.toFloat() / total.toFloat()).coerceAtLeast(0.01f)
                            Spacer(modifier = Modifier.weight(freeFrac))
                        }
                    }
                }
            }

            items(segments) { (triple, catKey) ->
                val (label, bytes, color) = triple
                val pct = String.format(Locale.US, "%.1f%%", (bytes * 100.0) / total.toDouble())
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.clickable(enabled = catKey.isNotEmpty()) {
                        vm.navigateTo(AppScreen.Category(catKey, label))
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(color)
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(label, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        Text("${formatBytes(bytes)} ($pct)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (catKey.isNotEmpty()) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppsManagerScreen(uiState: SanFileUiState, vm: SanFileViewModel) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var includeSystem by remember { mutableStateOf(false) }

    val filtered = remember(uiState.installedApps, query) {
        if (query.isBlank()) uiState.installedApps
        else uiState.installedApps.filter {
            it.appName.contains(query, ignoreCase = true) ||
                    it.packageName.contains(query, ignoreCase = true)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Apps (${filtered.size})") },
                navigationIcon = {
                    IconButton(onClick = { vm.navigateBack() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                    }
                },
                actions = {
                    TextButton(onClick = {
                        includeSystem = !includeSystem
                        vm.loadInstalledApps(includeSystem)
                    }) {
                        Text(if (includeSystem) "User only" else "All apps")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Filter installed apps...") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
            if (uiState.isLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it.packageName }) { app ->
                    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                                data = Uri.parse("package:${app.packageName}")
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            }
                                        )
                                    }
                                }
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Android, null, tint = SanGreen, modifier = Modifier.size(32.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(app.appName, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "v${app.versionName} • ${formatBytes(app.apkSize)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            FilledTonalButton(onClick = { vm.backupAppApk(app) }) {
                                Text("Backup")
                            }
                        }
                    }
                }
            }
        }
    }
}
