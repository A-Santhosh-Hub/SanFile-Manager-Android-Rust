package sanstudio.sanfile.com.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.automirrored.rounded.LabelOff
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sanstudio.sanfile.com.data.*
import sanstudio.sanfile.com.ui.*
import sanstudio.sanfile.com.ui.components.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DirectoryBrowserScreen(
    currentPath: String,
    storageRoot: String,
    listing: DirectoryListing?,
    uiState: SanFileUiState,
    vm: SanFileViewModel
) {
    val rawEntries = listing?.entries.orEmpty()
    val entries = remember(rawEntries, uiState.browseFilterMode) {
        when (uiState.browseFilterMode) {
            "folders" -> rawEntries.filter { it.isDir }
            "files" -> rawEntries.filter { !it.isDir }
            else -> rawEntries
        }
    }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showNewFileDialog by remember { mutableStateOf(false) }
    var createMenuOpen by remember { mutableStateOf(false) }

    SharedFileActionsHost(entries = entries, uiState = uiState, vm = vm) { onEntryClick, onEntryLongClick ->
        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                if (uiState.selectedPaths.isNotEmpty()) {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                        title = { Text("${uiState.selectedPaths.size} selected") },
                        navigationIcon = {
                            IconButton(onClick = { vm.clearSelection() }) {
                                Icon(Icons.Rounded.Close, "Cancel")
                            }
                        },
                        actions = {
                            IconButton(onClick = { vm.selectAllVisible(entries.map { it.path }) }) {
                                Icon(Icons.Rounded.SelectAll, "Select all")
                            }
                        }
                    )
                } else {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                        title = {
                            Text(
                                if (currentPath == storageRoot) "Phone storage"
                                else currentPath.substringAfterLast('/'),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = { vm.navigateBack() }) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                            }
                        },
                        actions = {
                            IconButton(onClick = { vm.navigateTo(AppScreen.Search) }) {
                                Icon(Icons.Rounded.Search, "Search")
                            }
                            IconButton(onClick = { vm.navigateTo(AppScreen.CleanUp) }) {
                                Icon(Icons.Rounded.CleaningServices, "Clean up")
                            }
                            IconButton(onClick = {
                                if (entries.isNotEmpty()) vm.toggleSelection(entries.first().path)
                            }) {
                                Icon(Icons.Rounded.CheckBoxOutlineBlank, "Select")
                            }
                        }
                    )
                }
            },
            bottomBar = {
                val selectedEntries = entries.filter { it.path in uiState.selectedPaths }
                when {
                    selectedEntries.isNotEmpty() -> {
                        MultiSelectBarWrapper(selectedEntries, currentPath, vm)
                    }
                    uiState.clipboard != null -> {
                        PasteBannerBar(
                            clipboard = uiState.clipboard,
                            onPasteHere = { vm.pasteInto(currentPath) },
                            onCancel = { vm.clearClipboard() }
                        )
                    }
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                SortAndViewToolbar(
                    sortBy = uiState.sortBy,
                    ascending = uiState.sortAscending,
                    isGrid = uiState.isGridView,
                    filterMode = uiState.browseFilterMode,
                    showFilterMode = true,
                    showNewFolder = true,
                    onFilterModeChange = { vm.setBrowseFilterMode(it) },
                    onSortChange = { sb, asc -> vm.updateSort(sb, asc) },
                    onToggleGrid = { vm.toggleGridView() },
                    onNewFolder = { createMenuOpen = true }
                )
                Box(modifier = Modifier.fillMaxWidth()) {
                    DropdownMenu(expanded = createMenuOpen, onDismissRequest = { createMenuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("New folder") },
                            leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, null) },
                            onClick = { createMenuOpen = false; showNewFolderDialog = true }
                        )
                        DropdownMenuItem(
                            text = { Text("New text file") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.NoteAdd, null) },
                            onClick = { createMenuOpen = false; showNewFileDialog = true }
                        )
                    }
                }

                BreadcrumbBar(
                    currentPath = currentPath,
                    storageRoot = storageRoot,
                    onNavigatePath = { vm.popToBrowserOrReplace(it) },
                    onInfoClick = { vm.showDetails(currentPath) }
                )

                if (uiState.isLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                PullToRefreshBox(
                    isRefreshing = uiState.isRefreshing,
                    onRefresh = { vm.refreshCurrent(isPullRefresh = true) },
                    modifier = Modifier.weight(1f)
                ) {
                    if (entries.isEmpty() && !uiState.isLoading) {
                        EmptyStateBox(Icons.Rounded.FolderOpen, "This folder is empty")
                    } else {
                        FileCollectionView(
                            entries = entries,
                            isGrid = uiState.isGridView,
                            selectedPaths = uiState.selectedPaths,
                            onEntryClick = onEntryClick,
                            onEntryLongClick = onEntryLongClick
                        )
                    }
                }
            }
        }
    }

    if (showNewFolderDialog) {
        InputTextDialog(
            title = "New Folder",
            initialValue = "New folder",
            confirmLabel = "Create",
            onDismiss = { showNewFolderDialog = false },
            onConfirm = { name ->
                showNewFolderDialog = false
                vm.createFolder(currentPath, name)
            }
        )
    }

    if (showNewFileDialog) {
        InputTextDialog(
            title = "New Text File",
            initialValue = "notes.txt",
            confirmLabel = "Create",
            onDismiss = { showNewFileDialog = false },
            onConfirm = { name ->
                showNewFileDialog = false
                vm.createTextFile(currentPath, name)
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryListScreen(
    categoryKey: String,
    title: String,
    uiState: SanFileUiState,
    vm: SanFileViewModel
) {
    val rawEntries = uiState.categoryItems
    val entries = remember(rawEntries, categoryKey, uiState.documentSubFilter) {
        if (categoryKey != "documents" || uiState.documentSubFilter == "all") {
            rawEntries
        } else {
            rawEntries.filter { e ->
                when (uiState.documentSubFilter) {
                    "pdf" -> e.extension == "pdf"
                    "word" -> e.extension in setOf("doc", "docx", "rtf", "odt")
                    "excel" -> e.extension in setOf("xls", "xlsx", "csv", "ods")
                    "ppt" -> e.extension in setOf("ppt", "pptx", "odp")
                    "txt" -> e.extension in setOf("txt", "md", "json", "xml", "log")
                    else -> true
                }
            }
        }
    }
    val defaultZipDir = "${vm.repo.storageRoot}/Download"

    SharedFileActionsHost(entries = entries, uiState = uiState, vm = vm) { onEntryClick, onEntryLongClick ->
        Scaffold(
            topBar = {
                if (uiState.selectedPaths.isNotEmpty()) {
                    TopAppBar(
                        title = { Text("${uiState.selectedPaths.size} selected") },
                        navigationIcon = {
                            IconButton(onClick = { vm.clearSelection() }) {
                                Icon(Icons.Rounded.Close, "Cancel")
                            }
                        },
                        actions = {
                            IconButton(onClick = { vm.selectAllVisible(entries.map { it.path }) }) {
                                Icon(Icons.Rounded.SelectAll, "Select all")
                            }
                        }
                    )
                } else {
                    TopAppBar(
                        title = { Text("$title (${entries.size})") },
                        navigationIcon = {
                            IconButton(onClick = { vm.navigateBack() }) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                            }
                        },
                        actions = {
                            IconButton(onClick = { vm.navigateTo(AppScreen.Search) }) {
                                Icon(Icons.Rounded.Search, "Search")
                            }
                        }
                    )
                }
            },
            bottomBar = {
                val selectedEntries = entries.filter { it.path in uiState.selectedPaths }
                if (selectedEntries.isNotEmpty()) {
                    MultiSelectBarWrapper(selectedEntries, defaultZipDir, vm)
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (categoryKey == "documents") {
                    val docTabs = listOf("all" to "All", "pdf" to "PDF", "word" to "Word", "excel" to "Excel", "ppt" to "PPT", "txt" to "TXT")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        docTabs.forEach { (key, lbl) ->
                            FilterChip(
                                selected = uiState.documentSubFilter == key,
                                onClick = { vm.setDocumentSubFilter(key) },
                                label = { Text(lbl) }
                            )
                        }
                    }
                }

                SortAndViewToolbar(
                    sortBy = uiState.sortBy,
                    ascending = uiState.sortAscending,
                    isGrid = uiState.isGridView,
                    filterMode = "all",
                    showFilterMode = false,
                    showNewFolder = false,
                    onFilterModeChange = {},
                    onSortChange = { sb, asc -> vm.updateSort(sb, asc) },
                    onToggleGrid = { vm.toggleGridView() },
                    onNewFolder = {}
                )

                if (uiState.isLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                if (entries.isEmpty() && !uiState.isLoading) {
                    EmptyStateBox(Icons.Rounded.Inventory2, "No files in $title")
                } else {
                    FileCollectionView(
                        entries = entries,
                        isGrid = uiState.isGridView,
                        selectedPaths = uiState.selectedPaths,
                        onEntryClick = onEntryClick,
                        onEntryLongClick = onEntryLongClick
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickAccessAllScreen(uiState: SanFileUiState, vm: SanFileViewModel) {
    val qa = uiState.overview?.quickAccess ?: QuickAccessCounts()
    val cats = uiState.overview?.categories ?: CategoryCounts()
    val rows = listOf(
        Triple("whatsapp", "WhatsApp", qa.whatsapp),
        Triple("telegram", "Telegram", qa.telegram),
        Triple("messenger", "Messenger", qa.messenger),
        Triple("screenshots", "Screenshots", qa.screenshots),
        Triple("downloads", "Downloads", qa.downloads),
        Triple("apks", "APK Installers", cats.apks),
        Triple("archives", "Archives (ZIP)", cats.archives),
        Triple("large", "Large Files (> 20 MB)", 0L),
        Triple("recents", "All Files", uiState.overview?.totalFilesScanned ?: 0L)
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Quick access") },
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(rows) { (key, title, count) ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.clickable { vm.navigateTo(AppScreen.Category(key, title)) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.FolderSpecial, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Text(title, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        if (count > 0) {
                            Text(count.toString(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(uiState: SanFileUiState, vm: SanFileViewModel) {
    val entries = uiState.searchResults
    val defaultZipDir = "${vm.repo.storageRoot}/Download"
    val chips = listOf("all" to "All", "images" to "Images", "videos" to "Videos", "audio" to "Audio", "documents" to "Docs", "apks" to "APKs", "archives" to "ZIP")

    SharedFileActionsHost(entries = entries, uiState = uiState, vm = vm) { onEntryClick, onEntryLongClick ->
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        OutlinedTextField(
                            value = uiState.searchQuery,
                            onValueChange = { vm.runSearch(it, uiState.searchCategory) },
                            placeholder = { Text("Search files in Rust...") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { vm.navigateBack() }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                        }
                    },
                    actions = {
                        if (uiState.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { vm.runSearch("", uiState.searchCategory) }) {
                                Icon(Icons.Rounded.Close, "Clear")
                            }
                        }
                    }
                )
            },
            bottomBar = {
                val selectedEntries = entries.filter { it.path in uiState.selectedPaths }
                if (selectedEntries.isNotEmpty()) {
                    MultiSelectBarWrapper(selectedEntries, defaultZipDir, vm)
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    chips.forEach { (key, label) ->
                        FilterChip(
                            selected = uiState.searchCategory == key,
                            onClick = { vm.runSearch(uiState.searchQuery, key) },
                            label = { Text(label) }
                        )
                    }
                }
                if (uiState.isLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                if (uiState.searchQuery.isBlank()) {
                    EmptyStateBox(Icons.Rounded.Search, "Type a filename or extension to search across storage")
                } else if (entries.isEmpty() && !uiState.isLoading) {
                    EmptyStateBox(Icons.Rounded.SearchOff, "No matches for \"${uiState.searchQuery}\"")
                } else {
                    FileCollectionView(
                        entries = entries,
                        isGrid = false,
                        selectedPaths = uiState.selectedPaths,
                        onEntryClick = onEntryClick,
                        onEntryLongClick = onEntryLongClick
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(uiState: SanFileUiState, vm: SanFileViewModel) {
    val items = uiState.trashItems
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Recently deleted (${items.size})") },
                navigationIcon = {
                    IconButton(onClick = { vm.navigateBack() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                    }
                },
                actions = {
                    if (items.isNotEmpty()) {
                        TextButton(onClick = { vm.emptyTrash() }) {
                            Text("Empty", color = Color(0xFFDC2626))
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(innerPadding)) {
                EmptyStateBox(Icons.Rounded.DeleteOutline, "Recycle bin is empty")
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(items, key = { it.id }) { t ->
                    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (t.isDir) Icons.Rounded.Folder else Icons.Rounded.Description,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(t.originalName, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${formatBytes(t.size)} • ${formatDateTime(t.deletedAtMs)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { vm.restoreTrash(listOf(t.id)) }) { Text("Restore") }
                            IconButton(onClick = { vm.emptyTrash(listOf(t.id)) }) {
                                Icon(Icons.Rounded.DeleteForever, "Delete permanently", tint = Color(0xFFDC2626))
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
fun TagsScreen(uiState: SanFileUiState, vm: SanFileViewModel) {
    val tags = uiState.tagItems
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Tags (${tags.size})") },
                navigationIcon = {
                    IconButton(onClick = { vm.navigateBack() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        if (tags.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(innerPadding)) {
                EmptyStateBox(Icons.AutoMirrored.Rounded.LabelOff, "No tagged files yet.\nLong-press any file -> More -> Toggle Tag.")
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(tags, key = { it.path }) { item ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.clickable {
                            if (item.exists) {
                                if (item.isDir) {
                                    vm.popToBrowserOrReplace(item.path)
                                } else {
                                    vm.openEntry(
                                        FileEntry(
                                            name = item.name,
                                            path = item.path,
                                            parent = "",
                                            isDir = false,
                                            isHidden = false,
                                            size = item.size,
                                            modifiedMs = 0L,
                                            childCount = null,
                                            extension = item.name.substringAfterLast('.', ""),
                                            mimeType = "*/*",
                                            category = "other",
                                            sourceLabel = "Tags"
                                        )
                                    )
                                }
                            }
                        }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Label, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.name, fontWeight = FontWeight.Medium)
                                Text(item.path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { vm.toggleTag(item.path) }) {
                                Icon(Icons.Rounded.Close, "Remove tag")
                            }
                        }
                    }
                }
            }
        }
    }
}

private enum class CleanupFilter(val label: String) {
    ALL("All"),
    HIGH_GB("High-GB 100MB+"),
    VIDEOS("Videos"),
    AUDIO("Audio"),
    DOCUMENTS("Documents"),
    ARCHIVES("ZIP / Archives"),
    APKS("APKs"),
    DUPLICATES("Duplicates"),
    UNWANTED("Unwanted / Temp"),
    EMPTY_FOLDERS("Empty Folders"),
    DEV_CONFIG("Dev / Config (XML)")
}

private enum class CleanupSort(val label: String) {
    SIZE_DESC("Highest"),
    SIZE_ASC("Lowest"),
    NEWEST("Newest"),
    OLDEST("Oldest")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CleanUpScreen(uiState: SanFileUiState, vm: SanFileViewModel) {
    val report = uiState.cleanupReport
    var developerMode by remember { mutableStateOf(false) }
    var activeFilter by remember { mutableStateOf(CleanupFilter.ALL) }
    var activeSort by remember { mutableStateOf(CleanupSort.SIZE_DESC) }
    var cleanupQuery by remember { mutableStateOf("") }
    var expandDuplicates by remember { mutableStateOf(false) }

    val baseFiles = remember(report, activeFilter, developerMode) {
        if (report == null) emptyList() else when (activeFilter) {
            CleanupFilter.ALL -> if (developerMode) report.allFiles else report.userVisibleFiles
            CleanupFilter.HIGH_GB -> report.highGbFiles
            CleanupFilter.VIDEOS -> report.videoFiles
            CleanupFilter.AUDIO -> report.audioFiles
            CleanupFilter.DOCUMENTS -> report.documentFiles
            CleanupFilter.ARCHIVES -> report.archiveFiles
            CleanupFilter.APKS -> report.apkInstallers
            CleanupFilter.DUPLICATES -> report.duplicateGroups.flatMap { it.files }
            CleanupFilter.UNWANTED -> report.tempFiles
            CleanupFilter.EMPTY_FOLDERS -> report.emptyFolders
            CleanupFilter.DEV_CONFIG -> report.devConfigFiles
        }
    }

    val filteredFiles = remember(baseFiles, cleanupQuery, activeSort) {
        val q = cleanupQuery.trim().lowercase()
        val matched = if (q.isEmpty()) baseFiles else baseFiles.filter {
            it.name.lowercase().contains(q) || it.path.lowercase().contains(q)
        }
        when (activeSort) {
            CleanupSort.SIZE_DESC -> matched.sortedWith(compareByDescending<FileEntry> { it.size }.thenBy { it.name.lowercase() })
            CleanupSort.SIZE_ASC -> matched.sortedWith(compareBy<FileEntry> { it.size }.thenBy { it.name.lowercase() })
            CleanupSort.NEWEST -> matched.sortedWith(compareByDescending<FileEntry> { it.modifiedMs }.thenByDescending { it.size })
            CleanupSort.OLDEST -> matched.sortedWith(compareBy<FileEntry> { it.modifiedMs }.thenByDescending { it.size })
        }
    }

    val filteredDuplicates = remember(report, cleanupQuery, activeSort, developerMode) {
        if (report == null) emptyList() else {
            val baseGroups = if (developerMode) {
                report.duplicateGroups
            } else {
                report.duplicateGroups.filterNot { g -> g.files.all { CleanupReport.isDevConfigFile(it) } }
            }
            val q = cleanupQuery.trim().lowercase()
            val matched = if (q.isEmpty()) baseGroups else baseGroups.filter { g ->
                g.files.any { it.name.lowercase().contains(q) || it.path.lowercase().contains(q) }
            }
            when (activeSort) {
                CleanupSort.SIZE_DESC -> matched.sortedByDescending { it.wastedBytes }
                CleanupSort.SIZE_ASC -> matched.sortedBy { it.wastedBytes }
                CleanupSort.NEWEST -> matched.sortedByDescending { g -> g.files.maxOfOrNull { it.modifiedMs } ?: 0L }
                CleanupSort.OLDEST -> matched.sortedBy { g -> g.files.minOfOrNull { it.modifiedMs } ?: Long.MAX_VALUE }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Storage Cleaner") },
                navigationIcon = {
                    IconButton(onClick = { vm.navigateBack() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.analyzeCleanup(force = true) }, enabled = !uiState.isScanningCleanup) {
                        Icon(Icons.Rounded.Refresh, "Rescan")
                    }
                }
            )
        }
    ) { innerPadding ->
        if (report == null) {
            Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text("Deep-scanning all cores with Rust + Rayon + GPU...", fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Discovering Videos, Audio, Documents, High-GB, ZIPs, APKs & SHA-256 duplicates",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                if (uiState.isScanningCleanup) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "hero_card") {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Potential Reclaimable Space", style = MaterialTheme.typography.labelMedium)
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                    ) {
                                        Text(
                                            "${report.gpu.shortName()} • ${report.threadsUsed}c Rust",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    formatBytes(report.reclaimableBytes),
                                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold)
                                )
                                Text(
                                    "Junk/dups: ${formatBytes(report.junkReclaimableBytes)} • Large (>20MB): ${formatBytes(report.largeFilesBytes)}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Spacer(Modifier.height(10.dp))
                                val waveRatio = (report.reclaimableBytes.toFloat() / (16f * 1024f * 1024f * 1024f)).coerceIn(0.15f, 0.95f)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(22.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                ) {
                                    GpuComputeHeatmapBanner(gpu = report.gpu, fillRatio = waveRatio, modifier = Modifier.fillMaxSize())
                                }
                                Spacer(Modifier.height(8.dp))
                                val scanSec = String.format(java.util.Locale.US, "%.2fs", report.scanElapsedMs / 1000.0)
                                val gpuNote = if (report.gpu.gpuActive) {
                                    String.format(java.util.Locale.US, "GLES3.1 %.2fms (%dwg) • ", report.gpu.gpuElapsedMs, report.gpu.gpuWorkgroups)
                                } else ""
                                Text(
                                    "$gpuNote${report.totalFilesScanned} files in $scanSec • ${report.duplicateGroups.size} dup sets • ${report.emptyFolders.size} empty",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    item(key = "search_box") {
                        OutlinedTextField(
                            value = cleanupQuery,
                            onValueChange = { cleanupQuery = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            placeholder = { Text("Search discovered videos, docs, APKs, ZIPs...") },
                            leadingIcon = { Icon(Icons.Rounded.Search, "Search cleaner") },
                            trailingIcon = {
                                if (cleanupQuery.isNotEmpty()) {
                                    IconButton(onClick = { cleanupQuery = "" }) {
                                        Icon(Icons.Rounded.Clear, "Clear search")
                                    }
                                }
                            }
                        )
                    }

                    item(key = "mode_chips") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Mode:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FilterChip(
                                selected = !developerMode,
                                onClick = {
                                    developerMode = false
                                    if (activeFilter == CleanupFilter.DEV_CONFIG) {
                                        activeFilter = CleanupFilter.ALL
                                    }
                                },
                                label = { Text("Normal (Safe)") }
                            )
                            FilterChip(
                                selected = developerMode,
                                onClick = { developerMode = true },
                                label = { Text("Developer (${report.devConfigFiles.size})") }
                            )
                        }
                    }

                    item(key = "category_chips") {
                        val visibleFilters = remember(developerMode) {
                            if (developerMode) CleanupFilter.entries
                            else CleanupFilter.entries.filter { it != CleanupFilter.DEV_CONFIG }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            visibleFilters.forEach { filter ->
                                val count = when (filter) {
                                    CleanupFilter.ALL -> if (developerMode) report.allFiles.size else report.userVisibleFiles.size
                                    CleanupFilter.HIGH_GB -> report.highGbFiles.size
                                    CleanupFilter.VIDEOS -> report.videoFiles.size
                                    CleanupFilter.AUDIO -> report.audioFiles.size
                                    CleanupFilter.DOCUMENTS -> report.documentFiles.size
                                    CleanupFilter.ARCHIVES -> report.archiveFiles.size
                                    CleanupFilter.APKS -> report.apkInstallers.size
                                    CleanupFilter.DUPLICATES -> filteredDuplicates.size
                                    CleanupFilter.UNWANTED -> report.tempFiles.size
                                    CleanupFilter.EMPTY_FOLDERS -> report.emptyFolders.size
                                    CleanupFilter.DEV_CONFIG -> report.devConfigFiles.size
                                }
                                FilterChip(
                                    selected = activeFilter == filter,
                                    onClick = { activeFilter = filter },
                                    label = { Text("${filter.label} ($count)") }
                                )
                            }
                        }
                    }

                    if (activeFilter == CleanupFilter.DEV_CONFIG) {
                        item(key = "dev_warning") {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = Color(0xFFF59E0B).copy(alpha = 0.14f)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = Color(0xFFD97706))
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        "Developer & Config Filter (.xml, .json, .html, code). Deleting app config files can affect backups or app settings—review before removing.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    item(key = "sort_chips") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Sort:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            CleanupSort.entries.forEach { sort ->
                                FilterChip(
                                    selected = activeSort == sort,
                                    onClick = { activeSort = sort },
                                    label = { Text(sort.label) }
                                )
                            }
                        }
                    }

                    if (activeFilter == CleanupFilter.ALL || activeFilter == CleanupFilter.DUPLICATES) {
                        if (filteredDuplicates.isNotEmpty()) {
                            item(key = "duplicates_card") {
                                val showGroups = activeFilter == CleanupFilter.DUPLICATES || expandDuplicates
                                Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
                                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clickable { expandDuplicates = !expandDuplicates }
                                            ) {
                                                Text("Duplicate Files (${filteredDuplicates.size} sets)", fontWeight = FontWeight.SemiBold)
                                                Text(
                                                    "${formatBytes(filteredDuplicates.sumOf { it.wastedBytes })} wasted • Tap to ${if (showGroups) "hide" else "inspect"}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Spacer(Modifier.width(8.dp))
                                            FilledTonalButton(onClick = {
                                                val extras = filteredDuplicates.flatMap { it.files.drop(1) }
                                                vm.requestDelete(
                                                    paths = extras.map { it.path },
                                                    label = "${extras.size} extra duplicate copies",
                                                    totalBytes = extras.sumOf { it.size }
                                                )
                                            }) { Text("Trash Extras") }
                                        }

                                        if (showGroups) {
                                            Spacer(Modifier.height(10.dp))
                                            HorizontalDivider()
                                            filteredDuplicates.forEach { group ->
                                                Column(modifier = Modifier.padding(vertical = 8.dp)) {
                                                    Text(
                                                        "${group.files.size} copies • ${formatBytes(group.fileSize)} each",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                    group.files.forEachIndexed { idx, dupFile ->
                                                        Row(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .clickable { vm.openEntry(dupFile) }
                                                                .padding(top = 4.dp),
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            Text(
                                                                dupFile.path.removePrefix(vm.repo.storageRoot),
                                                                style = MaterialTheme.typography.bodySmall,
                                                                color = if (idx == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.weight(1f)
                                                            )
                                                            IconButton(
                                                                onClick = {
                                                                    vm.requestDelete(
                                                                        paths = listOf(dupFile.path),
                                                                        label = "\"${dupFile.name}\"",
                                                                        totalBytes = dupFile.size
                                                                    )
                                                                },
                                                                modifier = Modifier.size(32.dp)
                                                            ) {
                                                                Icon(Icons.Rounded.DeleteOutline, "Delete copy", tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                                                            }
                                                        }
                                                    }
                                                }
                                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (activeFilter == CleanupFilter.ALL) {
                        if (report.apkInstallers.isNotEmpty()) {
                            item(key = "summary_apks") {
                                CleanupSectionCard(
                                    title = "APK Installers (${report.apkInstallers.size})",
                                    subtitle = formatBytes(report.apkInstallers.sumOf { it.size }),
                                    actionLabel = "Trash APKs",
                                    onAction = {
                                        vm.requestDelete(
                                            paths = report.apkInstallers.map { it.path },
                                            label = "${report.apkInstallers.size} APK installer(s)",
                                            totalBytes = report.apkInstallers.sumOf { it.size }
                                        )
                                    }
                                )
                            }
                        }
                        if (report.emptyFolders.isNotEmpty()) {
                            item(key = "summary_empty") {
                                CleanupSectionCard(
                                    title = "Empty Folders (${report.emptyFolders.size})",
                                    subtitle = "Folders containing 0 files.",
                                    actionLabel = "Delete Empty",
                                    onAction = {
                                        vm.requestDelete(
                                            paths = report.emptyFolders.map { it.path },
                                            label = "${report.emptyFolders.size} empty folder(s)",
                                            totalBytes = 0L,
                                            forcePermanent = true
                                        )
                                    }
                                )
                            }
                        }
                        if (report.tempFiles.isNotEmpty()) {
                            item(key = "summary_temp") {
                                CleanupSectionCard(
                                    title = "Temp & Log Files (${report.tempFiles.size})",
                                    subtitle = formatBytes(report.tempFiles.sumOf { it.size }),
                                    actionLabel = "Clean Temp",
                                    onAction = {
                                        vm.requestDelete(
                                            paths = report.tempFiles.map { it.path },
                                            label = "${report.tempFiles.size} unwanted/temp file(s)",
                                            totalBytes = report.tempFiles.sumOf { it.size }
                                        )
                                    }
                                )
                            }
                        }
                    }

                    if (activeFilter != CleanupFilter.DUPLICATES) {
                        item(key = "files_header") {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${activeFilter.label} (${filteredFiles.size})",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        "Total: ${formatBytes(filteredFiles.sumOf { it.size })}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (activeFilter != CleanupFilter.ALL && filteredFiles.isNotEmpty()) {
                                    val isEmptyDirFilter = activeFilter == CleanupFilter.EMPTY_FOLDERS
                                    FilledTonalButton(onClick = {
                                        vm.requestDelete(
                                            paths = filteredFiles.map { it.path },
                                            label = "${filteredFiles.size} ${activeFilter.label} item(s)",
                                            totalBytes = filteredFiles.sumOf { it.size },
                                            forcePermanent = isEmptyDirFilter
                                        )
                                    }) {
                                        Text(if (isEmptyDirFilter) "Delete All" else "Trash All")
                                    }
                                }
                            }
                        }

                        if (filteredFiles.isEmpty()) {
                            item(key = "empty_filtered") {
                                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
                                    Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                        Text("No matching files in this category.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        } else {
                            items(filteredFiles, key = { "file_${it.path}" }) { f ->
                                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                if (f.isDir) vm.popToBrowserOrReplace(f.path)
                                                else vm.openEntry(f, filteredFiles)
                                            }
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        FileThumbnailOrIcon(f, size = 40.dp)
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(f.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            val relParent = f.parent.removePrefix(vm.repo.storageRoot).ifEmpty { "/" }
                                            Text(
                                                "${formatBytes(f.size)} • ${formatDateTime(f.modifiedMs)} • $relParent",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        IconButton(onClick = {
                                            vm.requestDelete(
                                                paths = listOf(f.path),
                                                label = "\"${f.name}\"",
                                                totalBytes = f.size,
                                                forcePermanent = f.isDir && activeFilter == CleanupFilter.EMPTY_FOLDERS
                                            )
                                        }) {
                                            Icon(Icons.Rounded.DeleteOutline, "Delete ${f.name}", tint = Color(0xFFDC2626))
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
}

@Composable
private fun CleanupSectionCard(title: String, subtitle: String, actionLabel: String, onAction: () -> Unit) {
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(uiState: SanFileUiState, vm: SanFileViewModel) {
    val context = LocalContext.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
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
                Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Show hidden files", fontWeight = FontWeight.Medium)
                                Text("Display files and folders starting with '.'", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = uiState.showHidden, onCheckedChange = { vm.setShowHidden(it) })
                        }
                        HorizontalDivider()
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Move deleted files to Recycle Bin", fontWeight = FontWeight.Medium)
                                Text("Keep deleted files in Recently deleted for safe recovery", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = uiState.moveToTrashOnDelete, onCheckedChange = { vm.setMoveToTrash(it) })
                        }
                        HorizontalDivider()
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Dark Theme", fontWeight = FontWeight.Medium)
                                Text("Toggle dark surface palette", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = uiState.darkMode == true, onCheckedChange = { vm.setDarkMode(it) })
                        }
                    }
                }
            }
            item {
                Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    runCatching {
                                        val intent = Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse("https://sanstudio-hub.github.io/in/")
                                        )
                                        context.startActivity(intent)
                                    }
                                }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.Public,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Developed by SanStudio", fontWeight = FontWeight.SemiBold)
                                Text(
                                    "https://sanstudio-hub.github.io/in/",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Icon(
                                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = "Open website",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        HorizontalDivider()
                        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                            Text("SanFile — Rust + GPU File Manager", fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(4.dp))
                            Text("Version: 1.0.0 • Package: sanstudio.sanfile.com", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Core Engine: libsanfile_core.so (Rust 2021 + Rayon + GLES 3.1 GPU + AGSL + SHA-256)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SharedFileActionsHost(
    entries: List<FileEntry>,
    uiState: SanFileUiState,
    vm: SanFileViewModel,
    content: @Composable (onClick: (FileEntry) -> Unit, onLongClick: (FileEntry) -> Unit) -> Unit
) {
    val onEntryClick: (FileEntry) -> Unit = { entry ->
        if (uiState.selectedPaths.isNotEmpty()) {
            vm.toggleSelection(entry.path)
        } else {
            vm.openEntry(entry, entries)
        }
    }
    val onEntryLongClick: (FileEntry) -> Unit = { entry ->
        vm.toggleSelection(entry.path)
    }
    content(onEntryClick, onEntryLongClick)
}

@Composable
private fun MultiSelectBarWrapper(
    selectedEntries: List<FileEntry>,
    archiveDestDir: String,
    vm: SanFileViewModel
) {
    var renameTarget by remember { mutableStateOf<FileEntry?>(null) }
    var compressPaths by remember { mutableStateOf<List<String>?>(null) }

    MultiSelectBottomBar(
        selectedEntries = selectedEntries,
        onShare = { vm.shareEntries(selectedEntries) },
        onCopy = { vm.stageClipboard(ClipboardMode.COPY, selectedEntries.map { it.path }) },
        onMove = { vm.stageClipboard(ClipboardMode.MOVE, selectedEntries.map { it.path }) },
        onDelete = {
            val label = if (selectedEntries.size == 1) {
                "\"${selectedEntries.first().name}\""
            } else {
                "${selectedEntries.size} selected item(s)"
            }
            vm.requestDelete(
                paths = selectedEntries.map { it.path },
                label = label,
                totalBytes = selectedEntries.sumOf { it.size }
            )
        },
        onRename = { renameTarget = selectedEntries.singleOrNull() },
        onCompress = { compressPaths = selectedEntries.map { it.path } },
        onExtract = {
            selectedEntries.singleOrNull()?.let { zipEntry ->
                val outFolder = "$archiveDestDir/${zipEntry.name.removeSuffix(".zip")}"
                vm.extractZip(zipEntry.path, outFolder)
            }
        },
        onConvertToPdf = { vm.convertImagesToPdf(selectedEntries, archiveDestDir) },
        onMoveToSafeBox = {
            val filesOnly = selectedEntries.filter { !it.isDir }.map { it.path }
            if (filesOnly.isNotEmpty()) vm.requestLockInSafeBox(filesOnly)
        },
        onTag = { selectedEntries.singleOrNull()?.let { vm.toggleTag(it.path) } },
        onDetails = { selectedEntries.singleOrNull()?.let { vm.showDetails(it.path) } }
    )

    renameTarget?.let { target ->
        InputTextDialog(
            title = "Rename",
            initialValue = target.name,
            confirmLabel = "Rename",
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                renameTarget = null
                vm.renameItem(target.path, newName)
            }
        )
    }

    compressPaths?.let { paths ->
        InputTextDialog(
            title = "Compress to ZIP",
            initialValue = "SanArchive_${System.currentTimeMillis() % 10000}.zip",
            confirmLabel = "Compress",
            onDismiss = { compressPaths = null },
            onConfirm = { zipName ->
                compressPaths = null
                val finalName = if (zipName.endsWith(".zip", ignoreCase = true)) zipName else "$zipName.zip"
                vm.compressSelected(paths, "$archiveDestDir/$finalName")
            }
        )
    }
}

@Composable
private fun SortAndViewToolbar(
    sortBy: String,
    ascending: Boolean,
    isGrid: Boolean,
    filterMode: String,
    showFilterMode: Boolean,
    showNewFolder: Boolean,
    onFilterModeChange: (String) -> Unit,
    onSortChange: (String, Boolean) -> Unit,
    onToggleGrid: () -> Unit,
    onNewFolder: () -> Unit
) {
    var sortMenu by remember { mutableStateOf(false) }
    var modeMenu by remember { mutableStateOf(false) }
    val sortLabel = when (sortBy) {
        "date" -> "By time"
        "size" -> "By size"
        "type" -> "By type"
        else -> "By name"
    }
    val modeLabel = when (filterMode) {
        "folders" -> "Folders"
        "files" -> "Files"
        else -> "System mode"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showFilterMode) {
            Box {
                TextButton(onClick = { modeMenu = true }) {
                    Text(modeLabel, color = MaterialTheme.colorScheme.onSurface)
                    Icon(Icons.Rounded.UnfoldMore, null, modifier = Modifier.size(16.dp).padding(start = 2.dp))
                }
                DropdownMenu(expanded = modeMenu, onDismissRequest = { modeMenu = false }) {
                    listOf("all" to "System mode", "folders" to "Folders only", "files" to "Files only").forEach { (k, l) ->
                        DropdownMenuItem(text = { Text(l) }, onClick = { modeMenu = false; onFilterModeChange(k) })
                    }
                }
            }
        }
        Box {
            TextButton(onClick = { sortMenu = true }) {
                Text(sortLabel, color = MaterialTheme.colorScheme.onSurface)
                Icon(Icons.Rounded.UnfoldMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp).padding(start = 2.dp))
            }
            DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                listOf("name" to "By name", "date" to "By time", "size" to "By size", "type" to "By type").forEach { (key, lbl) ->
                    DropdownMenuItem(
                        text = { Text(lbl) },
                        onClick = {
                            sortMenu = false
                            val nextAsc = if (sortBy == key) !ascending else (key == "name")
                            onSortChange(key, nextAsc)
                        }
                    )
                }
            }
        }
        Spacer(Modifier.weight(1f))
        if (showNewFolder) {
            IconButton(onClick = onNewFolder) {
                Icon(Icons.Rounded.CreateNewFolder, "New")
            }
        }
        IconButton(onClick = onToggleGrid) {
            Icon(if (isGrid) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView, "Toggle view")
        }
    }
}

@Composable
private fun BreadcrumbBar(
    currentPath: String,
    storageRoot: String,
    onNavigatePath: (String) -> Unit,
    onInfoClick: () -> Unit
) {
    val rel = currentPath.removePrefix(storageRoot).trimStart('/')
    val segments = if (rel.isEmpty()) emptyList() else rel.split('/')

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Phone storage",
            style = MaterialTheme.typography.labelLarge,
            color = if (segments.isEmpty()) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable { onNavigatePath(storageRoot) }
                .padding(horizontal = 4.dp, vertical = 2.dp)
        )
        var acc = storageRoot
        segments.forEachIndexed { idx, seg ->
            acc = "$acc/$seg"
            val targetPath = acc
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text = seg,
                style = MaterialTheme.typography.labelLarge,
                color = if (idx == segments.lastIndex) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onNavigatePath(targetPath) }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
        Spacer(Modifier.width(6.dp))
        Icon(
            Icons.Rounded.Info,
            contentDescription = "Folder info",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .size(16.dp)
                .clickable(onClick = onInfoClick)
        )
    }
}

@Composable
private fun FileCollectionView(
    entries: List<FileEntry>,
    isGrid: Boolean,
    selectedPaths: Set<String>,
    onEntryClick: (FileEntry) -> Unit,
    onEntryLongClick: (FileEntry) -> Unit
) {
    val inSel = selectedPaths.isNotEmpty()
    if (isGrid) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(entries, key = { it.path }) { entry ->
                FileGridItem(
                    entry = entry,
                    isSelected = entry.path in selectedPaths,
                    inSelectionMode = inSel,
                    onClick = { onEntryClick(entry) },
                    onLongClick = { onEntryLongClick(entry) }
                )
            }
        }
    } else {
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(entries, key = { it.path }) { entry ->
                FileRowItem(
                    entry = entry,
                    isSelected = entry.path in selectedPaths,
                    inSelectionMode = inSel,
                    onClick = { onEntryClick(entry) },
                    onLongClick = { onEntryLongClick(entry) }
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                    modifier = Modifier.padding(start = 74.dp)
                )
            }
        }
    }
}

@Composable
private fun EmptyStateBox(icon: androidx.compose.ui.graphics.vector.ImageVector, message: String) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
            Icon(icon, null, modifier = Modifier.size(52.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
            Spacer(Modifier.height(10.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
