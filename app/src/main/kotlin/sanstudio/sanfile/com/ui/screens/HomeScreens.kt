package sanstudio.sanfile.com.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sanstudio.sanfile.com.data.*
import sanstudio.sanfile.com.ui.components.FileThumbnailOrIcon
import sanstudio.sanfile.com.ui.components.GpuComputeHeatmapBanner
import sanstudio.sanfile.com.ui.components.GpuStorageWaveBanner
import sanstudio.sanfile.com.ui.theme.*
import java.text.NumberFormat
import java.util.Locale

private fun fmtCount(n: Long): String = NumberFormat.getIntegerInstance(Locale.US).format(n)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilesHomeTab(
    overview: ScanOverview?,
    storageVolumes: List<StorageVolumeInfo>,
    cleanupReport: CleanupReport?,
    safeBoxStatus: SafeBoxStatus?,
    lastMemoryKb: Long,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onCategoryClick: (String, String) -> Unit,
    onQuickAccessAllClick: () -> Unit,
    onVolumeClick: (String) -> Unit,
    onStorageBreakdownClick: () -> Unit,
    onCleanUpClick: () -> Unit,
    onSafeBoxClick: () -> Unit,
    onAppsClick: () -> Unit,
    onTrashClick: () -> Unit,
    onTagsClick: () -> Unit,
    onRustLabClick: () -> Unit
) {
    val cats = overview?.categories ?: CategoryCounts()
    val qa = overview?.quickAccess ?: QuickAccessCounts()
    val storage = overview?.storage

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Categories Card (matches Vivo File Manager grid)
            item {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Column(modifier = Modifier.padding(vertical = 18.dp, horizontal = 10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            CategoryTile("Images", fmtCount(cats.images), Icons.Rounded.Landscape, SanBlue, Modifier.weight(1f)) {
                                onCategoryClick("images", "Images")
                            }
                            CategoryTile("Videos", fmtCount(cats.videos), Icons.Rounded.PlayArrow, SanPink, Modifier.weight(1f)) {
                                onCategoryClick("videos", "Videos")
                            }
                            CategoryTile("Audio", fmtCount(cats.audio), Icons.Rounded.GraphicEq, SanDarkCharcoal, Modifier.weight(1f)) {
                                onCategoryClick("audio", "Audio")
                            }
                            CategoryTile("Documents", fmtCount(cats.documents), Icons.Rounded.Subject, SanAmber, Modifier.weight(1f)) {
                                onCategoryClick("documents", "Documents")
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(modifier = Modifier.fillMaxWidth()) {
                            CategoryTile("APKs", fmtCount(cats.apks), Icons.Rounded.Android, SanGreen, Modifier.weight(1f)) {
                                onCategoryClick("apks", "APKs")
                            }
                            VivoArchiveCategoryTile(
                                count = fmtCount(cats.archives),
                                modifier = Modifier.weight(1f),
                                onClick = { onCategoryClick("archives", "Archives") }
                            )
                            CategoryTile("Tags", fmtCount(overview?.tagCount ?: 0L), Icons.AutoMirrored.Rounded.Label, SanBlue, Modifier.weight(1f)) {
                                onTagsClick()
                            }
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }

            // Quick access Card (WhatsApp, Telegram, Messenger, Screenshots — clean direct icons like Vivo)
            item {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Quick access",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(onClick = onQuickAccessAllClick)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text("All", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(modifier = Modifier.fillMaxWidth()) {
                            QuickAccessTile("WhatsApp", fmtCount(qa.whatsapp), Icons.Rounded.Call, Color(0xFF25D366), isCircleBadge = false, modifier = Modifier.weight(1f)) {
                                onCategoryClick("whatsapp", "WhatsApp")
                            }
                            QuickAccessTile("Telegram", fmtCount(qa.telegram), Icons.AutoMirrored.Rounded.Send, Color(0xFF2AABEE), isCircleBadge = true, modifier = Modifier.weight(1f)) {
                                onCategoryClick("telegram", "Telegram")
                            }
                            QuickAccessTile("Messenger", fmtCount(qa.messenger), Icons.Rounded.Bolt, Color(0xFF0084FF), isCircleBadge = true, modifier = Modifier.weight(1f)) {
                                onCategoryClick("messenger", "Messenger")
                            }
                            QuickAccessTile("Screenshots", fmtCount(qa.screenshots), Icons.Rounded.Crop, SanBlue, isCircleBadge = false, solidTintOnly = true, modifier = Modifier.weight(1f)) {
                                onCategoryClick("screenshots", "Screenshots")
                            }
                        }
                    }
                }
            }

            // Storage and services Card
            item {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Column(modifier = Modifier.padding(vertical = 14.dp)) {
                        Text(
                            "Storage and services",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp)
                        )
                        Spacer(Modifier.height(4.dp))

                        val volumes = if (storageVolumes.isNotEmpty()) storageVolumes else listOf(
                            StorageVolumeInfo(
                                label = "Phone storage",
                                path = storage?.rootPath ?: "/storage/emulated/0",
                                isPrimary = true,
                                isRemovable = false,
                                stats = storage ?: StorageStats("/storage/emulated/0", 0, 0, 0)
                            )
                        )
                        volumes.forEach { vol ->
                            val availText = if (vol.stats.totalBytes > 0) {
                                "Available: ${formatBytes(vol.stats.availableBytes)}/${formatBytes(vol.stats.totalBytes)}"
                            } else {
                                "Browse storage"
                            }
                            StorageServiceRow(
                                icon = if (vol.isRemovable) Icons.Rounded.SdCard else Icons.Rounded.PieChartOutline,
                                title = vol.label,
                                trailing = availText,
                                onClick = { onVolumeClick(vol.path) }
                            )
                            if (vol.stats.totalBytes > 0) {
                                val ratio = (vol.stats.usedBytes.toFloat() / vol.stats.totalBytes.toFloat()).coerceIn(0f, 1f)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 52.dp, end = 18.dp, bottom = 10.dp)
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .clickable(onClick = onStorageBreakdownClick)
                                ) {
                                    val gpuInfo = overview?.gpu
                                    if (gpuInfo != null && vol.isPrimary) {
                                        GpuComputeHeatmapBanner(gpu = gpuInfo, fillRatio = ratio, modifier = Modifier.fillMaxSize())
                                    } else {
                                        GpuStorageWaveBanner(fillRatio = ratio, modifier = Modifier.fillMaxSize())
                                    }
                                }
                            }
                        }

                        VivoRowDivider()
                        StorageServiceRow(
                            icon = Icons.Rounded.DonutLarge,
                            title = "Storage analysis",
                            trailing = "Category breakdown",
                            onClick = onStorageBreakdownClick
                        )

                        VivoRowDivider()
                        val cleanerTrailing = if (cleanupReport != null) {
                            "${formatBytes(cleanupReport.reclaimableBytes)} reclaimable"
                        } else {
                            "Duplicates & large files"
                        }
                        StorageServiceRow(
                            icon = Icons.Rounded.CleaningServices,
                            title = "Storage cleaner",
                            trailing = cleanerTrailing,
                            onClick = onCleanUpClick
                        )

                        VivoRowDivider()
                        val safeTrailing = if (safeBoxStatus?.hasPin == true) {
                            "${safeBoxStatus.itemCount} encrypted"
                        } else {
                            "PIN vault"
                        }
                        StorageServiceRow(
                            icon = Icons.Rounded.EnhancedEncryption,
                            title = "Safe box",
                            trailing = safeTrailing,
                            onClick = onSafeBoxClick
                        )

                        VivoRowDivider()
                        StorageServiceRow(
                            icon = Icons.Rounded.Apps,
                            title = "Installed apps",
                            trailing = "Backup APKs",
                            onClick = onAppsClick
                        )

                        VivoRowDivider()
                        StorageServiceRow(
                            icon = Icons.Rounded.DeleteOutline,
                            title = "Recently deleted",
                            trailing = fmtCount(overview?.trashCount ?: 0L),
                            onClick = onTrashClick
                        )

                        VivoRowDivider()
                        val rustTrailing = if (overview != null) {
                            val gTag = if (overview.gpu.gpuActive) "${overview.gpu.shortName()} • " else ""
                            String.format(Locale.US, "%s%.0f ms • %.1f MB RAM", gTag, overview.scanElapsedMs, lastMemoryKb / 1024.0)
                        } else {
                            "GPU + Rust benchmark"
                        }
                        StorageServiceRow(
                            icon = Icons.Rounded.Speed,
                            title = "Rust + GPU performance lab",
                            trailing = rustTrailing,
                            onClick = onRustLabClick
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VivoRowDivider() {
    HorizontalDivider(
        thickness = 0.6.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        modifier = Modifier.padding(start = 52.dp, end = 18.dp)
    )
}

@Composable
private fun CategoryTile(
    label: String,
    count: String,
    icon: ImageVector,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(color),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.height(7.dp))
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(count, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun VivoArchiveCategoryTile(
    count: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(SanAmber),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width / 2f
                val toothW = 5.dp.toPx()
                val toothH = 3.dp.toPx()
                for (i in 0..4) {
                    val y = 4.dp.toPx() + i * 5.dp.toPx()
                    val x = if (i % 2 == 0) cx - toothW - 0.5.dp.toPx() else cx + 0.5.dp.toPx()
                    drawRect(Color.White, topLeft = Offset(x, y), size = Size(toothW, toothH))
                }
                // Zipper slider pull tab
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(cx - 4.5.dp.toPx(), 28.dp.toPx()),
                    size = Size(9.dp.toPx(), 10.dp.toPx()),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                )
            }
        }
        Spacer(Modifier.height(7.dp))
        Text("Archives", fontSize = 13.sp, fontWeight = FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(count, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun QuickAccessTile(
    label: String,
    count: String,
    icon: ImageVector,
    color: Color,
    isCircleBadge: Boolean,
    solidTintOnly: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (solidTintOnly) {
            Box(modifier = Modifier.size(30.dp), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(25.dp))
            }
        } else {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(if (isCircleBadge) CircleShape else RoundedCornerShape(8.dp))
                    .background(color),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(count, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StorageServiceRow(
    icon: ImageVector,
    title: String,
    trailing: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Text(
            title,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(end = 8.dp)
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = trailing,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.width(4.dp))
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecentsHomeTab(
    overview: ScanOverview?,
    expandedKeys: Set<String>,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onToggleExpand: (String) -> Unit,
    onFileClick: (FileEntry, List<FileEntry>) -> Unit
) {
    val groups = overview?.recentGroups.orEmpty()
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize()
    ) {
        if (groups.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No recent files found yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                var lastDay = ""
                groups.forEach { group ->
                    val showHeader = group.dayKey != lastDay
                    lastDay = group.dayKey

                    if (showHeader) {
                        item(key = "hdr_${group.dayKey}_${group.sourceLabel}") {
                            Text(
                                text = group.dayKey,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp, start = 4.dp)
                            )
                        }
                    }

                    item(key = "grp_${group.dayKey}_${group.sourceLabel}") {
                        val expandKey = "${group.dayKey}_${group.sourceLabel}"
                        val expanded = expandKey in expandedKeys
                        val visibleItems = if (expanded) group.items else group.items.take(4)

                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    val srcIcon = when (group.sourceLabel) {
                                        "WhatsApp" -> Icons.Rounded.Call to Color(0xFF25D366)
                                        "Screenshots" -> Icons.Rounded.Crop to SanBlue
                                        "Telegram" -> Icons.AutoMirrored.Rounded.Send to Color(0xFF2AABEE)
                                        else -> Icons.Rounded.GridView to SanGreen
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(srcIcon.second),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(srcIcon.first, null, tint = Color.White, modifier = Modifier.size(14.dp))
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = group.sourceLabel,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.Normal,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        ),
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Spacer(Modifier.height(12.dp))

                                val chunked = visibleItems.chunked(4)
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    chunked.forEach { rowItems ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            rowItems.forEach { entry ->
                                                val isVisualMedia = entry.category in setOf("image", "video")
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .aspectRatio(1f)
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .clickable { onFileClick(entry, group.items) },
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    FileThumbnailOrIcon(entry, size = 86.dp)
                                                    if (!isVisualMedia) {
                                                        Box(
                                                            modifier = Modifier
                                                                .align(Alignment.BottomCenter)
                                                                .fillMaxWidth()
                                                                .background(Color.Black.copy(alpha = 0.52f))
                                                                .padding(horizontal = 3.dp, vertical = 2.dp)
                                                        ) {
                                                            Text(
                                                                text = entry.name,
                                                                fontSize = 9.sp,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                color = Color.White
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                            repeat(4 - rowItems.size) {
                                                Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }
                                }

                                if (group.totalInGroup > 4) {
                                    Spacer(Modifier.height(8.dp))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { onToggleExpand(expandKey) }
                                            .padding(vertical = 6.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (expanded) "Show less" else "More (+${group.totalInGroup - 4})",
                                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium)
                                        )
                                        Icon(
                                            imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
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
fun RustLabScreen(
    engineInfo: EngineInfo?,
    benchmark: BenchmarkReport?,
    isBenchmarking: Boolean,
    lastOpUs: Long,
    lastMemoryKb: Long,
    onBack: () -> Unit,
    onRunBenchmark: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Rust + GPU Performance Lab") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Memory, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Text("Hybrid Rust + GPU Architecture", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                        ) {
                            val g = benchmark?.gpu ?: engineInfo?.gpu ?: GpuTelemetry()
                            GpuComputeHeatmapBanner(gpu = g, fillRatio = 0.72f, modifier = Modifier.fillMaxSize())
                            Text(
                                "${g.shortName()} (ES 3.1 Compute + AGSL) • ${engineInfo?.cpuCores ?: 8}c Rust",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White,
                                modifier = Modifier.align(Alignment.Center)
                            )
                        }
                        Text(
                            text = "• Rust (Fat LTO + Rayon): Parallel directory crawling, sorting, ZIP, and parallel multi-core delete.\n" +
                                    "• Native GPU Compute (OpenGL ES 3.1 SSBO) + AGSL: Rust dispatches GLES 3.1 compute workgroups directly to your Adreno/Mali GPU alongside AGSL shaders.\n" +
                                    "• Hot RAM Index Arena: Instant cached overview & search with zero-scan post-delete sync.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (engineInfo != null) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            Text(
                                "Engine: ${engineInfo.engineName} | GPU: ${engineInfo.gpu.gpuRenderer.ifEmpty { "Probe" }} (max ${engineInfo.gpu.maxComputeInvocations} inv) | Arch: ${engineInfo.targetArch} | Cores: ${engineInfo.cpuCores} | Last JNI Op: ${String.format(Locale.US, "%.2f", lastOpUs / 1000.0)} ms | RAM: ${String.format(Locale.US, "%.1f", (if (lastMemoryKb > 0) lastMemoryKb else engineInfo.rssKb) / 1024.0)} MB",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            item {
                Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Live Device Benchmark", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                        Text(
                            "Runs single-threaded vs parallel Rayon directory traversal, unstable sort, and 16 MB SHA-256 hashing directly on your phone's storage.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = onRunBenchmark,
                            enabled = !isBenchmarking,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (isBenchmarking) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Benchmarking...")
                            } else {
                                Icon(Icons.Rounded.Speed, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Run Live Rust Benchmark")
                            }
                        }

                        if (benchmark != null) {
                            HorizontalDivider()
                            BenchMetricRow("Files / Folders Indexed", "${benchmark.filesScanned} files / ${benchmark.dirsScanned} dirs (${formatBytes(benchmark.totalBytesIndexed)})")
                            BenchMetricRow("Single-Thread Rust Scan", String.format(Locale.US, "%.2f ms", benchmark.singleThreadScanMs))
                            BenchMetricRow("Parallel Rayon Scan (${benchmark.threadsUsed} threads)", String.format(Locale.US, "%.2f ms (%.2fx faster)", benchmark.parallelScanMs, benchmark.speedupRatio))
                            BenchMetricRow("Parallel Unstable Sort", String.format(Locale.US, "%.2f ms", benchmark.sortMs))
                            BenchMetricRow("GPU Compute (${benchmark.gpu.shortName()})", String.format(Locale.US, "%.2f ms (%d workgroups)", benchmark.gpu.gpuElapsedMs, benchmark.gpu.gpuWorkgroups))
                            BenchMetricRow("SHA-256 Memory Throughput", String.format(Locale.US, "%.1f MB/s", benchmark.sha256ThroughputMbS))
                            BenchMetricRow("Process Peak RSS Memory", String.format(Locale.US, "%.1f MB", benchmark.peakRssKb / 1024.0))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BenchMetricRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold))
    }
}
