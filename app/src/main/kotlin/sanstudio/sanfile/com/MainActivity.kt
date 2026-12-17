package sanstudio.sanfile.com

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import sanstudio.sanfile.com.ui.*
import sanstudio.sanfile.com.ui.components.*
import sanstudio.sanfile.com.ui.screens.*
import sanstudio.sanfile.com.ui.theme.SanFileTheme

class MainActivity : ComponentActivity() {
    private var vmRef: SanFileViewModel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val isPicker = intent?.action == Intent.ACTION_GET_CONTENT

        setContent {
            val vm: SanFileViewModel = viewModel()
            vmRef = vm

            LaunchedEffect(isPicker) {
                vm.setPickerMode(isPicker) { picked ->
                    val uri = vm.repo.getFileUri(picked.path)
                    setResult(
                        RESULT_OK,
                        Intent().apply {
                            data = uri
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    )
                    finish()
                }
            }

            val uiState by vm.uiState.collectAsStateWithLifecycle()
            val darkTheme = uiState.darkMode ?: isSystemInDarkTheme()

            SanFileTheme(darkTheme = darkTheme) {
                SanFileRoot(
                    uiState = uiState,
                    vm = vm,
                    onRequestAllFilesPermission = { openAllFilesAccessSettings() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vmRef?.checkPermissionAndRefresh()
    }

    private fun openAllFilesAccessSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            }.onFailure {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        }
    }
}

@Composable
private fun SanFileRoot(
    uiState: SanFileUiState,
    vm: SanFileViewModel,
    onRequestAllFilesPermission: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.statusBanner) {
        val msg = uiState.statusBanner ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        vm.clearBanner()
    }

    BackHandler(enabled = uiState.screenStack.size > 1 || uiState.selectedPaths.isNotEmpty()) {
        vm.navigateBack()
    }

    if (!uiState.hasStoragePermission) {
        StoragePermissionGate(onGrantClick = onRequestAllFilesPermission)
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        when (val screen = uiState.currentScreen) {
            AppScreen.Home -> HomeShell(uiState = uiState, vm = vm)
            is AppScreen.Browser -> DirectoryBrowserScreen(
                currentPath = screen.path,
                storageRoot = vm.repo.storageRoot,
                listing = uiState.listing,
                uiState = uiState,
                vm = vm
            )
            is AppScreen.Category -> CategoryListScreen(
                categoryKey = screen.key,
                title = screen.title,
                uiState = uiState,
                vm = vm
            )
            AppScreen.QuickAccessAll -> QuickAccessAllScreen(uiState = uiState, vm = vm)
            AppScreen.Search -> SearchScreen(uiState = uiState, vm = vm)
            AppScreen.Trash -> TrashScreen(uiState = uiState, vm = vm)
            AppScreen.Tags -> TagsScreen(uiState = uiState, vm = vm)
            AppScreen.CleanUp -> CleanUpScreen(uiState = uiState, vm = vm)
            AppScreen.SafeBox -> SafeBoxScreen(uiState = uiState, vm = vm)
            AppScreen.StorageBreakdown -> StorageBreakdownScreen(uiState = uiState, vm = vm)
            AppScreen.AppsManager -> AppsManagerScreen(uiState = uiState, vm = vm)
            AppScreen.RustLab -> RustLabScreen(
                engineInfo = uiState.engineInfo,
                benchmark = uiState.benchmarkReport,
                isBenchmarking = uiState.isBenchmarking,
                lastOpUs = uiState.lastRustOpUs,
                lastMemoryKb = uiState.lastMemoryKb,
                onBack = { vm.navigateBack() },
                onRunBenchmark = { vm.runBenchmark() }
            )
            AppScreen.Settings -> SettingsScreen(uiState = uiState, vm = vm)
        }

        uiState.audioPlayer?.let { audioState ->
            AudioPlayerMiniBar(
                state = audioState,
                onTogglePlayPause = { vm.toggleAudioPlayPause() },
                onSeek = { vm.seekAudio(it) },
                onClose = { vm.stopAudio() },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 72.dp)
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 76.dp)
        )
    }

    uiState.detailTarget?.let { details ->
        FileDetailsDialog(details = details, onDismiss = { vm.dismissDetails() })
    }

    uiState.zipPreview?.let { zipState ->
        ZipPreviewDialog(
            zipState = zipState,
            onDismiss = { vm.dismissZipPreview() },
            onExtractHere = {
                val destDir = "${zipState.entry.parent}/${zipState.entry.name.removeSuffix(".zip")}"
                vm.extractZip(zipState.entry.path, destDir)
            },
            onOpenExternal = {
                vm.dismissZipPreview()
                vm.openExternally(zipState.entry)
            }
        )
    }

    uiState.textPreview?.let { textState ->
        TextEditorDialog(
            textState = textState,
            onDismiss = { vm.dismissTextPreview() },
            onSave = { newText -> vm.saveTextFile(textState.entry, newText) },
            onOpenExternal = {
                vm.dismissTextPreview()
                vm.openExternally(textState.entry)
            }
        )
    }

    uiState.imagePreview?.let { imgState ->
        ImageLightboxDialog(
            state = imgState,
            onDismiss = { vm.dismissImagePreview() },
            onIndexChange = { vm.setImagePreviewIndex(it) },
            onShare = { vm.shareEntries(listOf(it)) },
            onDetails = { vm.showDetails(it.path) }
        )
    }

    uiState.pendingDeleteConfirm?.let { req ->
        ConfirmDeleteDialog(
            request = req,
            moveToTrashDefault = uiState.moveToTrashOnDelete,
            onDismiss = { vm.dismissDeleteConfirm() },
            onConfirm = { permanent -> vm.confirmPendingDelete(permanent) }
        )
    }
}

@Composable
private fun HomeShell(uiState: SanFileUiState, vm: SanFileViewModel) {
    var menuExpanded by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                if (uiState.isPickerMode) {
                    Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "Select a file to attach",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (uiState.isPickerMode) Modifier else Modifier.statusBarsPadding())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .clickable { vm.navigateTo(AppScreen.Search) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.Search,
                                contentDescription = "Search",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Search",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    IconButton(onClick = { vm.navigateTo(AppScreen.CleanUp) }) {
                        VivoSpaceCleanupIcon(tint = MaterialTheme.colorScheme.onSurface)
                    }
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            VivoTwoCircleMoreIcon(tint = MaterialTheme.colorScheme.onSurface)
                        }
                        MaterialTheme(
                            shapes = MaterialTheme.shapes.copy(extraSmall = RoundedCornerShape(18.dp))
                        ) {
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                                containerColor = MaterialTheme.colorScheme.surface
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Space cleanup") },
                                    leadingIcon = { Icon(Icons.Rounded.CleaningServices, null) },
                                    onClick = { menuExpanded = false; vm.navigateTo(AppScreen.CleanUp) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Safe box") },
                                    leadingIcon = { Icon(Icons.Rounded.EnhancedEncryption, null) },
                                    onClick = { menuExpanded = false; vm.navigateTo(AppScreen.SafeBox) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Storage analysis") },
                                    leadingIcon = { Icon(Icons.Rounded.DonutLarge, null) },
                                    onClick = { menuExpanded = false; vm.navigateTo(AppScreen.StorageBreakdown) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Installed apps") },
                                    leadingIcon = { Icon(Icons.Rounded.Apps, null) },
                                    onClick = { menuExpanded = false; vm.navigateTo(AppScreen.AppsManager) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Rust + GPU lab") },
                                    leadingIcon = { Icon(Icons.Rounded.Speed, null) },
                                    onClick = { menuExpanded = false; vm.navigateTo(AppScreen.RustLab) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Settings") },
                                    leadingIcon = { Icon(Icons.Rounded.Settings, null) },
                                    onClick = { menuExpanded = false; vm.navigateTo(AppScreen.Settings) }
                                )
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 2.dp
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        VivoBottomTabItem(
                            icon = Icons.Rounded.AccessTimeFilled,
                            label = "Recents",
                            selected = uiState.homeTab == HomeTab.RECENTS,
                            modifier = Modifier.weight(1f),
                            onClick = { vm.selectHomeTab(HomeTab.RECENTS) }
                        )
                        VivoBottomTabItem(
                            icon = Icons.Rounded.Folder,
                            label = "Files",
                            selected = uiState.homeTab == HomeTab.FILES,
                            modifier = Modifier.weight(1f),
                            onClick = { vm.selectHomeTab(HomeTab.FILES) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (uiState.isLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            when (uiState.homeTab) {
                HomeTab.RECENTS -> RecentsHomeTab(
                    overview = uiState.overview,
                    expandedKeys = uiState.expandedRecentKeys,
                    isRefreshing = uiState.isRefreshing,
                    onRefresh = { vm.refreshCurrent(isPullRefresh = true) },
                    onToggleExpand = { vm.toggleRecentExpand(it) },
                    onFileClick = { entry, list -> vm.openEntry(entry, list) }
                )
                HomeTab.FILES -> FilesHomeTab(
                    overview = uiState.overview,
                    storageVolumes = uiState.storageVolumes,
                    cleanupReport = uiState.cleanupReport,
                    safeBoxStatus = uiState.safeBoxStatus,
                    lastMemoryKb = uiState.lastMemoryKb,
                    isRefreshing = uiState.isRefreshing,
                    onRefresh = { vm.refreshCurrent(isPullRefresh = true) },
                    onCategoryClick = { key, title -> vm.navigateTo(AppScreen.Category(key, title)) },
                    onQuickAccessAllClick = { vm.navigateTo(AppScreen.QuickAccessAll) },
                    onVolumeClick = { path -> vm.navigateTo(AppScreen.Browser(path)) },
                    onStorageBreakdownClick = { vm.navigateTo(AppScreen.StorageBreakdown) },
                    onCleanUpClick = { vm.navigateTo(AppScreen.CleanUp) },
                    onSafeBoxClick = { vm.navigateTo(AppScreen.SafeBox) },
                    onAppsClick = { vm.navigateTo(AppScreen.AppsManager) },
                    onTrashClick = { vm.navigateTo(AppScreen.Trash) },
                    onTagsClick = { vm.navigateTo(AppScreen.Tags) },
                    onRustLabClick = { vm.navigateTo(AppScreen.RustLab) }
                )
            }
        }
    }
}

@Composable
private fun VivoSpaceCleanupIcon(tint: Color, modifier: Modifier = Modifier.size(22.dp)) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = 1.9.dp.toPx()
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val cLen = w * 0.24f
        // Four corner brackets matching Vivo File Manager's Space Cleanup scan icon
        val tl = Path().apply { moveTo(w * 0.08f, h * 0.08f + cLen); lineTo(w * 0.08f, h * 0.08f); lineTo(w * 0.08f + cLen, h * 0.08f) }
        val tr = Path().apply { moveTo(w * 0.92f - cLen, h * 0.08f); lineTo(w * 0.92f, h * 0.08f); lineTo(w * 0.92f, h * 0.08f + cLen) }
        val bl = Path().apply { moveTo(w * 0.08f, h * 0.92f - cLen); lineTo(w * 0.08f, h * 0.92f); lineTo(w * 0.08f + cLen, h * 0.92f) }
        val br = Path().apply { moveTo(w * 0.92f - cLen, h * 0.92f); lineTo(w * 0.92f, h * 0.92f); lineTo(w * 0.92f, h * 0.92f - cLen) }
        drawPath(tl, tint, style = stroke)
        drawPath(tr, tint, style = stroke)
        drawPath(bl, tint, style = stroke)
        drawPath(br, tint, style = stroke)

        // Stacked diamond layers inside
        val topDia = Path().apply {
            moveTo(w * 0.50f, h * 0.24f)
            lineTo(w * 0.76f, h * 0.42f)
            lineTo(w * 0.50f, h * 0.58f)
            lineTo(w * 0.24f, h * 0.42f)
            close()
        }
        val botV = Path().apply {
            moveTo(w * 0.26f, h * 0.58f)
            lineTo(w * 0.50f, h * 0.74f)
            lineTo(w * 0.74f, h * 0.58f)
        }
        drawPath(topDia, tint, style = stroke)
        drawPath(botV, tint, style = stroke)
    }
}

@Composable
private fun VivoTwoCircleMoreIcon(tint: Color, modifier: Modifier = Modifier.size(22.dp)) {
    Canvas(modifier = modifier) {
        val sw = 1.9.dp.toPx()
        val r = 2.6.dp.toPx()
        val cx = size.width / 2f
        drawCircle(color = tint, radius = r, center = Offset(cx, size.height * 0.30f), style = Stroke(sw))
        drawCircle(color = tint, radius = r, center = Offset(cx, size.height * 0.70f), style = Stroke(sw))
    }
}

@Composable
private fun VivoBottomTabItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val inactiveColor = Color(0xFF9CA3AF)
    val tint = if (selected) activeColor else inactiveColor

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            color = tint
        )
    }
}

@Composable
private fun StoragePermissionGate(onGrantClick: () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                Icons.Rounded.FolderCopy,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(64.dp)
            )
            Spacer(Modifier.height(16.dp))
            Text("SanFile Storage Access", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold))
            Spacer(Modifier.height(8.dp))
            Text(
                "SanFile uses a native Rust filesystem engine to index, search, compress, encrypt, and manage files directly. Grant \"All files access\" to browse internal storage.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = onGrantClick, modifier = Modifier.fillMaxWidth()) {
                Text("Grant All Files Access")
            }
        }
    }
}
