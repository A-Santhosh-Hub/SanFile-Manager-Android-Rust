package sanstudio.sanfile.com.ui

import android.app.Application
import android.media.MediaPlayer
import android.os.Build
import android.os.Environment
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import sanstudio.sanfile.com.data.*
import java.io.File

enum class HomeTab { RECENTS, FILES }

sealed interface AppScreen {
    data object Home : AppScreen
    data class Browser(val path: String) : AppScreen
    data class Category(val key: String, val title: String) : AppScreen
    data object QuickAccessAll : AppScreen
    data object Search : AppScreen
    data object Trash : AppScreen
    data object Tags : AppScreen
    data object CleanUp : AppScreen
    data object SafeBox : AppScreen
    data object StorageBreakdown : AppScreen
    data object AppsManager : AppScreen
    data object RustLab : AppScreen
    data object Settings : AppScreen
}

data class ClipboardOp(
    val mode: ClipboardMode,
    val paths: List<String>
)

enum class ClipboardMode { COPY, MOVE }

@Immutable
data class ZipPreviewState(
    val entry: FileEntry,
    val contents: List<ZipEntryInfo>
)

@Immutable
data class TextPreviewState(
    val entry: FileEntry,
    val text: String
)

@Immutable
data class ImagePreviewState(
    val items: List<FileEntry>,
    val index: Int
)

@Immutable
data class AudioPlayerState(
    val entry: FileEntry,
    val isPlaying: Boolean,
    val positionMs: Int,
    val durationMs: Int
)

@Immutable
data class DeleteConfirmRequest(
    val paths: List<String>,
    val label: String,
    val totalBytes: Long,
    val forcePermanent: Boolean = false
)

data class SanFileUiState(
    val hasStoragePermission: Boolean = false,
    val isPickerMode: Boolean = false,
    val homeTab: HomeTab = HomeTab.RECENTS,
    val screenStack: List<AppScreen> = listOf(AppScreen.Home),
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val isScanningCleanup: Boolean = false,
    val statusBanner: String? = null,
    val lastRustOpUs: Long = 0L,
    val lastMemoryKb: Long = 0L,

    // Home / Overview / Volumes
    val overview: ScanOverview? = null,
    val storageVolumes: List<StorageVolumeInfo> = emptyList(),
    val engineInfo: EngineInfo? = null,
    val expandedRecentKeys: Set<String> = emptySet(),

    // Directory browser
    val listing: DirectoryListing? = null,
    val sortBy: String = "name",
    val sortAscending: Boolean = true,
    val browseFilterMode: String = "all", // all | folders | files
    val isGridView: Boolean = false,
    val selectedPaths: Set<String> = emptySet(),
    val clipboard: ClipboardOp? = null,

    // Category / Document subfilter / Search / Trash / Tags / CleanUp / SafeBox / Apps / Benchmark
    val categoryItems: List<FileEntry> = emptyList(),
    val documentSubFilter: String = "all",
    val searchQuery: String = "",
    val searchCategory: String = "all",
    val searchResults: List<FileEntry> = emptyList(),
    val trashItems: List<TrashItem> = emptyList(),
    val tagItems: List<TaggedItem> = emptyList(),
    val cleanupReport: CleanupReport? = null,
    val safeBoxStatus: SafeBoxStatus? = null,
    val safeBoxPin: String? = null,
    val safeBoxItems: List<SafeBoxItem> = emptyList(),
    val pendingSafeLockPaths: List<String>? = null,
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val benchmarkReport: BenchmarkReport? = null,
    val isBenchmarking: Boolean = false,

    // Settings
    val showHidden: Boolean = false,
    val moveToTrashOnDelete: Boolean = true,
    val darkMode: Boolean? = null,

    // Modals / Media Viewers
    val detailTarget: FileDetails? = null,
    val zipPreview: ZipPreviewState? = null,
    val textPreview: TextPreviewState? = null,
    val imagePreview: ImagePreviewState? = null,
    val audioPlayer: AudioPlayerState? = null,
    val pendingDeleteConfirm: DeleteConfirmRequest? = null
) {
    val currentScreen: AppScreen
        get() = screenStack.lastOrNull() ?: AppScreen.Home
}

class SanFileViewModel(application: Application) : AndroidViewModel(application) {
    val repo = SanFileRepository(application.applicationContext)

    private val _uiState = MutableStateFlow(SanFileUiState())
    val uiState: StateFlow<SanFileUiState> = _uiState.asStateFlow()
    private val recentlyDeletedPaths = mutableSetOf<String>()
    private var isScanningOverview = false

    private var mediaPlayer: MediaPlayer? = null
    private var audioTickJob: Job? = null
    private var pickerCallback: ((FileEntry) -> Unit)? = null

    init {
        checkPermissionAndRefresh()
    }

    fun setPickerMode(enabled: Boolean, onPicked: (FileEntry) -> Unit) {
        pickerCallback = if (enabled) onPicked else null
        _uiState.update { it.copy(isPickerMode = enabled) }
    }

    fun checkPermissionAndRefresh() {
        val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }
        _uiState.update { it.copy(hasStoragePermission = granted) }
        if (granted) {
            if (_uiState.value.overview == null) {
                loadCachedThenRefresh()
            } else {
                refreshOverview(showSpinner = false)
            }
            loadVolumesAndSafeStatus()
        }
    }

    private fun loadVolumesAndSafeStatus() {
        viewModelScope.launch {
            val vols = repo.listStorageVolumes()
            val safe = repo.safeBoxStatus().data
            _uiState.update { it.copy(storageVolumes = vols, safeBoxStatus = safe ?: it.safeBoxStatus) }
        }
    }

    private fun loadCachedThenRefresh() {
        viewModelScope.launch {
            val cached = repo.getCachedOverview(_uiState.value.showHidden)
            if (cached.ok && cached.data != null) {
                _uiState.update {
                    it.copy(
                        overview = cached.data,
                        lastRustOpUs = cached.elapsedUs,
                        lastMemoryKb = cached.memoryKb
                    )
                }
                refreshOverview(showSpinner = false)
            } else {
                refreshOverview(showSpinner = true)
            }
        }
    }

    private fun loadEngineInfo() {
        viewModelScope.launch {
            val res = repo.getEngineInfo()
            if (res.ok && res.data != null) {
                _uiState.update {
                    it.copy(
                        engineInfo = res.data,
                        lastRustOpUs = res.elapsedUs,
                        lastMemoryKb = res.memoryKb
                    )
                }
            }
        }
    }

    fun selectHomeTab(tab: HomeTab) {
        _uiState.update { it.copy(homeTab = tab, selectedPaths = emptySet()) }
    }

    fun toggleRecentExpand(key: String) {
        _uiState.update { s ->
            val next = if (key in s.expandedRecentKeys) s.expandedRecentKeys - key else s.expandedRecentKeys + key
            s.copy(expandedRecentKeys = next)
        }
    }

    fun navigateTo(screen: AppScreen) {
        _uiState.update {
            val docFilter = if (screen is AppScreen.Category) "all" else it.documentSubFilter
            it.copy(
                screenStack = it.screenStack + screen,
                selectedPaths = emptySet(),
                documentSubFilter = docFilter
            )
        }
        loadScreenData(screen)
    }

    fun navigateBack(): Boolean {
        val s = _uiState.value
        if (s.selectedPaths.isNotEmpty()) {
            _uiState.update { it.copy(selectedPaths = emptySet()) }
            return true
        }
        if (s.screenStack.size <= 1) return false
        val newStack = s.screenStack.dropLast(1)
        _uiState.update { it.copy(screenStack = newStack, selectedPaths = emptySet()) }
        loadScreenData(newStack.last())
        return true
    }

    fun popToBrowserOrReplace(path: String) {
        _uiState.update { s ->
            val top = s.currentScreen
            val nextStack = if (top is AppScreen.Browser) {
                s.screenStack.dropLast(1) + AppScreen.Browser(path)
            } else {
                s.screenStack + AppScreen.Browser(path)
            }
            s.copy(screenStack = nextStack, selectedPaths = emptySet())
        }
        loadScreenData(AppScreen.Browser(path))
    }

    fun refreshCurrent(isPullRefresh: Boolean = false) {
        if (isPullRefresh) _uiState.update { it.copy(isRefreshing = true) }
        loadScreenData(_uiState.value.currentScreen, forceRefresh = true)
    }

    private fun loadScreenData(screen: AppScreen, forceRefresh: Boolean = false) {
        when (screen) {
            AppScreen.Home -> {
                refreshOverview(showSpinner = forceRefresh || _uiState.value.overview == null)
                loadVolumesAndSafeStatus()
            }
            is AppScreen.Browser -> loadDirectory(screen.path)
            is AppScreen.Category -> loadCategory(screen.key)
            AppScreen.QuickAccessAll -> refreshOverview(showSpinner = false)
            AppScreen.Search -> runSearch(_uiState.value.searchQuery, _uiState.value.searchCategory)
            AppScreen.Trash -> loadTrash()
            AppScreen.Tags -> loadTags()
            AppScreen.CleanUp -> analyzeCleanup(force = forceRefresh)
            AppScreen.SafeBox -> refreshSafeBox()
            AppScreen.StorageBreakdown -> refreshOverview(showSpinner = false)
            AppScreen.AppsManager -> loadInstalledApps(false)
            AppScreen.RustLab -> loadEngineInfo()
            AppScreen.Settings -> {}
        }
    }

    fun refreshOverview(showSpinner: Boolean = true) {
        if (isScanningOverview) {
            _uiState.update { it.copy(isRefreshing = false) }
            return
        }
        isScanningOverview = true
        viewModelScope.launch {
            try {
                if (showSpinner) _uiState.update { it.copy(isLoading = true) }
                val res = repo.scanOverview(_uiState.value.showHidden)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        overview = res.data ?: it.overview,
                        lastRustOpUs = res.elapsedUs,
                        lastMemoryKb = res.memoryKb,
                        statusBanner = if (!res.ok) res.error else it.statusBanner
                    )
                }
            } finally {
                isScanningOverview = false
            }
        }
    }

    fun loadDirectory(path: String) {
        viewModelScope.launch {
            val s = _uiState.value
            _uiState.update { it.copy(isLoading = true) }
            val res = repo.listDirectory(path, s.showHidden, s.sortBy, s.sortAscending)
            _uiState.update {
                it.copy(
                    isLoading = false,
                    isRefreshing = false,
                    listing = res.data ?: it.listing,
                    lastRustOpUs = res.elapsedUs,
                    lastMemoryKb = res.memoryKb,
                    statusBanner = if (!res.ok) res.error else null
                )
            }
        }
    }

    fun loadCategory(categoryKey: String) {
        viewModelScope.launch {
            val s = _uiState.value
            _uiState.update { it.copy(isLoading = true) }
            val res = repo.listCategory(categoryKey, s.showHidden, s.sortBy, s.sortAscending)
            _uiState.update {
                it.copy(
                    isLoading = false,
                    isRefreshing = false,
                    categoryItems = res.data ?: emptyList(),
                    lastRustOpUs = res.elapsedUs,
                    lastMemoryKb = res.memoryKb
                )
            }
        }
    }

    fun setDocumentSubFilter(filter: String) {
        _uiState.update { it.copy(documentSubFilter = filter, selectedPaths = emptySet()) }
    }

    fun setBrowseFilterMode(mode: String) {
        _uiState.update { it.copy(browseFilterMode = mode, selectedPaths = emptySet()) }
    }

    fun updateSort(sortBy: String, ascending: Boolean) {
        _uiState.update { it.copy(sortBy = sortBy, sortAscending = ascending) }
        refreshCurrent()
    }

    fun toggleGridView() {
        _uiState.update { it.copy(isGridView = !it.isGridView) }
    }

    fun toggleSelection(path: String) {
        _uiState.update { s ->
            val next = if (path in s.selectedPaths) s.selectedPaths - path else s.selectedPaths + path
            s.copy(selectedPaths = next)
        }
    }

    fun selectAllVisible(paths: List<String>) {
        _uiState.update { s ->
            val next = if (s.selectedPaths.size == paths.size && paths.isNotEmpty()) emptySet() else paths.toSet()
            s.copy(selectedPaths = next)
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedPaths = emptySet()) }
    }

    fun stageClipboard(mode: ClipboardMode, paths: List<String>) {
        _uiState.update {
            it.copy(
                clipboard = ClipboardOp(mode, paths),
                selectedPaths = emptySet(),
                statusBanner = "${if (mode == ClipboardMode.COPY) "Copied" else "Cut"} ${paths.size} item(s). Browse to destination and tap Paste."
            )
        }
    }

    fun clearClipboard() {
        _uiState.update { it.copy(clipboard = null) }
    }

    fun pasteInto(destDir: String) {
        val clip = _uiState.value.clipboard ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val res = if (clip.mode == ClipboardMode.COPY) {
                repo.copyFiles(clip.paths, destDir)
            } else {
                repo.moveFiles(clip.paths, destDir)
            }
            val msg = if (res.ok && res.data != null) {
                val d = res.data
                if (d.failedCount == 0) {
                    "${if (clip.mode == ClipboardMode.COPY) "Copied" else "Moved"} ${d.succeeded.size} item(s) (${formatBytes(d.bytesProcessed)}) in ${res.elapsedUs / 1000.0} ms"
                } else {
                    "Done ${d.succeeded.size}, failed ${d.failedCount}: ${d.firstError ?: ""}"
                }
            } else {
                res.error ?: "Paste failed"
            }
            _uiState.update {
                it.copy(
                    isLoading = false,
                    clipboard = null,
                    lastRustOpUs = res.elapsedUs,
                    lastMemoryKb = res.memoryKb,
                    statusBanner = msg
                )
            }
            refreshCurrent()
            refreshOverview(showSpinner = false)
        }
    }

    fun requestDelete(
        paths: List<String>,
        label: String,
        totalBytes: Long,
        forcePermanent: Boolean = false
    ) {
        if (paths.isEmpty()) return
        _uiState.update {
            it.copy(
                pendingDeleteConfirm = DeleteConfirmRequest(
                    paths = paths,
                    label = label,
                    totalBytes = totalBytes,
                    forcePermanent = forcePermanent
                )
            )
        }
    }

    fun dismissDeleteConfirm() {
        _uiState.update { it.copy(pendingDeleteConfirm = null) }
    }

    fun confirmPendingDelete(permanentOverride: Boolean) {
        val req = _uiState.value.pendingDeleteConfirm ?: return
        _uiState.update { it.copy(pendingDeleteConfirm = null) }
        deletePaths(req.paths, forcePermanent = req.forcePermanent || permanentOverride)
    }

    fun deletePaths(paths: List<String>, forcePermanent: Boolean = false) {
        if (paths.isEmpty()) return
        val moveToTrash = !forcePermanent && _uiState.value.moveToTrashOnDelete
        viewModelScope.launch {
            val isOnCleanup = _uiState.value.currentScreen is AppScreen.CleanUp
            _uiState.update {
                it.copy(
                    isLoading = !isOnCleanup,
                    selectedPaths = emptySet()
                )
            }
            val res = repo.deleteFiles(paths, moveToTrash)
            val deletedSet = res.data?.succeeded?.toSet().orEmpty()
            synchronized(recentlyDeletedPaths) {
                recentlyDeletedPaths.addAll(deletedSet)
            }
            val msg = if (res.ok && res.data != null) {
                val verb = if (moveToTrash) "Moved to Recently deleted" else "Permanently deleted"
                val gpuTag = if (res.data.gpu.gpuActive) {
                    String.format(java.util.Locale.US, " • %dc + GPU %.2fms", res.data.threadsUsed, res.data.gpu.gpuElapsedMs)
                } else {
                    ""
                }
                "$verb: ${deletedSet.size} item(s) (${formatBytes(res.data.bytesProcessed)})$gpuTag"
            } else {
                res.error ?: "Delete failed"
            }

            _uiState.update { s ->
                val updatedCleanup = if (deletedSet.isNotEmpty()) {
                    s.cleanupReport?.withoutDeletedPaths(deletedSet)?.let { nextRep ->
                        val nextGpu = res.data?.gpu
                        if (nextGpu != null && nextGpu.gpuRenderer.isNotEmpty()) nextRep.copy(gpu = nextGpu) else nextRep
                    }
                } else {
                    s.cleanupReport
                }
                val updatedOverview = s.overview?.let { ov ->
                    val nextTrash = if (moveToTrash) ov.trashCount + deletedSet.size else ov.trashCount
                    val nextAvail = ov.storage.availableBytes + if (!moveToTrash) res.data?.bytesProcessed ?: 0L else 0L
                    val nextGpu = res.data?.gpu?.takeIf { it.gpuRenderer.isNotEmpty() } ?: ov.gpu
                    ov.copy(
                        trashCount = nextTrash,
                        storage = ov.storage.copy(availableBytes = nextAvail),
                        gpu = nextGpu
                    )
                }
                s.copy(
                    isLoading = false,
                    cleanupReport = updatedCleanup,
                    overview = updatedOverview,
                    categoryItems = s.categoryItems.filterNot { it.path in deletedSet },
                    searchResults = s.searchResults.filterNot { it.path in deletedSet },
                    listing = s.listing?.let { l ->
                        l.copy(entries = l.entries.filterNot { it.path in deletedSet })
                    },
                    lastRustOpUs = res.elapsedUs,
                    lastMemoryKb = res.memoryKb,
                    statusBanner = msg
                )
            }
            // Fast RAM index refresh (<2ms) instead of slow redundant full disk crawl
            val cached = repo.getCachedOverview(_uiState.value.showHidden)
            if (cached.ok && cached.data != null) {
                _uiState.update { it.copy(overview = cached.data, lastMemoryKb = cached.memoryKb) }
            }
        }
    }

    fun createFolder(parentPath: String, name: String) {
        viewModelScope.launch {
            val res = repo.createFolder(parentPath, name)
            _uiState.update {
                it.copy(
                    lastRustOpUs = res.elapsedUs,
                    statusBanner = if (res.ok) "Created folder '$name'" else res.error
                )
            }
            refreshCurrent()
        }
    }

    fun createTextFile(parentPath: String, name: String) {
        viewModelScope.launch {
            val clean = name.trim().ifEmpty { "note.txt" }
            val fullPath = "$parentPath/$clean"
            val res = repo.writeTextFile(fullPath, "")
            _uiState.update {
                it.copy(
                    statusBanner = if (res.ok) "Created '$clean'" else res.error
                )
            }
            refreshCurrent()
            if (res.ok) {
                val entry = FileEntry(
                    name = clean,
                    path = fullPath,
                    parent = parentPath,
                    isDir = false,
                    isHidden = clean.startsWith('.'),
                    size = 0L,
                    modifiedMs = System.currentTimeMillis(),
                    childCount = null,
                    extension = clean.substringAfterLast('.', ""),
                    mimeType = "text/plain",
                    category = "document",
                    sourceLabel = "Phone storage"
                )
                _uiState.update { it.copy(textPreview = TextPreviewState(entry, "")) }
            }
        }
    }

    fun saveTextFile(entry: FileEntry, newContent: String) {
        viewModelScope.launch {
            val res = repo.writeTextFile(entry.path, newContent)
            _uiState.update {
                it.copy(
                    textPreview = if (res.ok) null else it.textPreview,
                    statusBanner = if (res.ok) "Saved ${entry.name} (${formatBytes(res.data ?: 0L)})" else res.error
                )
            }
            refreshCurrent()
        }
    }

    fun renameItem(path: String, newName: String) {
        viewModelScope.launch {
            val res = repo.rename(path, newName)
            _uiState.update {
                it.copy(
                    selectedPaths = emptySet(),
                    lastRustOpUs = res.elapsedUs,
                    statusBanner = if (res.ok) "Renamed to '$newName'" else res.error
                )
            }
            refreshCurrent()
        }
    }

    fun compressSelected(paths: List<String>, destZipPath: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, selectedPaths = emptySet()) }
            val res = repo.compressZip(paths, destZipPath)
            _uiState.update {
                it.copy(
                    isLoading = false,
                    lastRustOpUs = res.elapsedUs,
                    lastMemoryKb = res.memoryKb,
                    statusBanner = if (res.ok) {
                        "Compressed ${formatBytes(res.data ?: 0L)} to ${File(destZipPath).name} in ${res.elapsedUs / 1000.0} ms"
                    } else res.error
                )
            }
            refreshCurrent()
        }
    }

    fun extractZip(zipPath: String, destDir: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, selectedPaths = emptySet(), zipPreview = null) }
            val res = repo.extractZip(zipPath, destDir)
            _uiState.update {
                it.copy(
                    isLoading = false,
                    lastRustOpUs = res.elapsedUs,
                    lastMemoryKb = res.memoryKb,
                    statusBanner = if (res.ok) {
                        "Extracted ${res.data ?: 0L} file(s) into ${File(destDir).name} in ${res.elapsedUs / 1000.0} ms"
                    } else res.error
                )
            }
            refreshCurrent()
        }
    }

    fun convertImagesToPdf(entries: List<FileEntry>, destDir: String) {
        val imgs = entries.filter { !it.isDir && it.category == "image" }.map { it.path }
        if (imgs.isEmpty()) {
            _uiState.update { it.copy(statusBanner = "Select at least one image to build a PDF") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, selectedPaths = emptySet()) }
            val outPath = "$destDir/SanFile_${System.currentTimeMillis() % 100000}.pdf"
            val result = repo.buildPdfFromImages(imgs, outPath)
            _uiState.update {
                it.copy(
                    isLoading = false,
                    statusBanner = result.fold(
                        onSuccess = { pages -> "Created $pages-page PDF at ${File(outPath).name}" },
                        onFailure = { err -> "PDF failed: ${err.message}" }
                    )
                )
            }
            refreshCurrent()
        }
    }

    // --- Safe Box ---

    fun refreshSafeBox() {
        viewModelScope.launch {
            val st = repo.safeBoxStatus().data
            _uiState.update { it.copy(safeBoxStatus = st) }
            val pin = _uiState.value.safeBoxPin
            if (pin != null) {
                val res = repo.safeBoxList(pin)
                if (res.ok && res.data != null) {
                    _uiState.update { it.copy(safeBoxItems = res.data) }
                }
            }
        }
    }

    fun setupSafeBoxPin(pin: String) {
        viewModelScope.launch {
            val res = repo.safeBoxSetupPin(pin)
            if (res.ok) {
                _uiState.update { it.copy(safeBoxPin = pin, statusBanner = "Safe Box PIN configured") }
                refreshSafeBox()
                _uiState.value.pendingSafeLockPaths?.let { paths ->
                    _uiState.update { it.copy(pendingSafeLockPaths = null) }
                    lockFilesInSafeBox(paths, pin)
                }
            } else {
                _uiState.update { it.copy(statusBanner = res.error) }
            }
        }
    }

    fun unlockSafeBox(pin: String) {
        viewModelScope.launch {
            val res = repo.safeBoxList(pin)
            if (res.ok && res.data != null) {
                _uiState.update { it.copy(safeBoxPin = pin, safeBoxItems = res.data) }
                _uiState.value.pendingSafeLockPaths?.let { paths ->
                    _uiState.update { it.copy(pendingSafeLockPaths = null) }
                    lockFilesInSafeBox(paths, pin)
                }
            } else {
                _uiState.update { it.copy(statusBanner = res.error ?: "Incorrect PIN") }
            }
        }
    }

    fun lockSafeBoxSession() {
        _uiState.update { it.copy(safeBoxPin = null, safeBoxItems = emptyList()) }
    }

    fun requestLockInSafeBox(paths: List<String>) {
        val pin = _uiState.value.safeBoxPin
        if (pin != null) {
            lockFilesInSafeBox(paths, pin)
        } else {
            _uiState.update { it.copy(pendingSafeLockPaths = paths, selectedPaths = emptySet()) }
            navigateTo(AppScreen.SafeBox)
        }
    }

    private fun lockFilesInSafeBox(paths: List<String>, pin: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, selectedPaths = emptySet()) }
            val res = repo.safeBoxLock(pin, paths)
            val lockedSet = res.data?.succeeded?.toSet().orEmpty()
            _uiState.update { s ->
                s.copy(
                    isLoading = false,
                    categoryItems = s.categoryItems.filterNot { it.path in lockedSet },
                    listing = s.listing?.let { l -> l.copy(entries = l.entries.filterNot { it.path in lockedSet }) },
                    statusBanner = if (res.ok) "Encrypted ${lockedSet.size} file(s) into Safe Box" else res.error
                )
            }
            refreshSafeBox()
            refreshOverview(showSpinner = false)
        }
    }

    fun unlockSafeItems(ids: List<String>) {
        val pin = _uiState.value.safeBoxPin ?: return
        viewModelScope.launch {
            val res = repo.safeBoxUnlock(pin, ids)
            _uiState.update {
                it.copy(statusBanner = if (res.ok) "Restored ${res.data?.succeeded?.size ?: 0} file(s) from Safe Box" else res.error)
            }
            refreshSafeBox()
            refreshOverview(showSpinner = false)
        }
    }

    // --- Installed Apps ---

    fun loadInstalledApps(includeSystem: Boolean) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val apps = repo.listInstalledApps(includeSystem)
            _uiState.update { it.copy(isLoading = false, installedApps = apps) }
        }
    }

    fun backupAppApk(app: InstalledAppInfo) {
        viewModelScope.launch {
            val res = repo.backupAppApk(app)
            _uiState.update {
                it.copy(
                    statusBanner = res.fold(
                        onSuccess = { path -> "Backed up APK to ${File(path).name} in Download/SanFile_AppBackups" },
                        onFailure = { err -> "Backup failed: ${err.message}" }
                    )
                )
            }
        }
    }

    fun showDetails(path: String) {
        viewModelScope.launch {
            val res = repo.fileDetails(path, computeHash = true)
            _uiState.update {
                it.copy(
                    detailTarget = res.data,
                    lastRustOpUs = res.elapsedUs,
                    lastMemoryKb = res.memoryKb,
                    statusBanner = if (!res.ok) res.error else it.statusBanner
                )
            }
        }
    }

    fun dismissDetails() = _uiState.update { it.copy(detailTarget = null) }
    fun dismissZipPreview() = _uiState.update { it.copy(zipPreview = null) }
    fun dismissTextPreview() = _uiState.update { it.copy(textPreview = null) }
    fun dismissImagePreview() = _uiState.update { it.copy(imagePreview = null) }
    fun setImagePreviewIndex(idx: Int) = _uiState.update { s ->
        s.copy(imagePreview = s.imagePreview?.copy(index = idx))
    }

    // --- Built-in Audio Player ---

    fun playAudio(entry: FileEntry) {
        stopAudio()
        runCatching {
            val mp = MediaPlayer().apply {
                setDataSource(entry.path)
                prepare()
                start()
            }
            mediaPlayer = mp
            _uiState.update {
                it.copy(
                    audioPlayer = AudioPlayerState(
                        entry = entry,
                        isPlaying = true,
                        positionMs = 0,
                        durationMs = mp.duration.coerceAtLeast(0)
                    )
                )
            }
            audioTickJob = viewModelScope.launch {
                while (mediaPlayer != null) {
                    val player = mediaPlayer ?: break
                    _uiState.update { s ->
                        s.audioPlayer?.copy(
                            isPlaying = player.isPlaying,
                            positionMs = player.currentPosition.coerceAtLeast(0)
                        )?.let { st -> s.copy(audioPlayer = st) } ?: s
                    }
                    if (!player.isPlaying && player.currentPosition >= player.duration - 200) {
                        break
                    }
                    delay(350)
                }
            }
        }.onFailure {
            openExternally(entry)
        }
    }

    fun toggleAudioPlayPause() {
        val player = mediaPlayer ?: return
        if (player.isPlaying) player.pause() else player.start()
        _uiState.update { s ->
            s.audioPlayer?.let { s.copy(audioPlayer = it.copy(isPlaying = player.isPlaying)) } ?: s
        }
    }

    fun seekAudio(posMs: Int) {
        mediaPlayer?.seekTo(posMs)
        _uiState.update { s ->
            s.audioPlayer?.let { s.copy(audioPlayer = it.copy(positionMs = posMs)) } ?: s
        }
    }

    fun stopAudio() {
        audioTickJob?.cancel()
        audioTickJob = null
        mediaPlayer?.runCatching {
            if (isPlaying) stop()
            release()
        }
        mediaPlayer = null
        _uiState.update { it.copy(audioPlayer = null) }
    }

    override fun onCleared() {
        stopAudio()
        super.onCleared()
    }

    fun toggleTag(path: String, tag: String = "Starred") {
        viewModelScope.launch {
            val res = repo.toggleTag(path, tag)
            val added = res.data == true
            _uiState.update {
                it.copy(
                    selectedPaths = emptySet(),
                    statusBanner = if (res.ok) {
                        if (added) "Added to Tags" else "Removed from Tags"
                    } else res.error
                )
            }
            refreshOverview(showSpinner = false)
            if (_uiState.value.currentScreen is AppScreen.Tags) loadTags()
        }
    }

    fun loadTags() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val res = repo.listTags()
            _uiState.update {
                it.copy(
                    isLoading = false,
                    tagItems = res.data ?: emptyList(),
                    lastRustOpUs = res.elapsedUs
                )
            }
        }
    }

    fun loadTrash() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val res = repo.listTrash()
            _uiState.update {
                it.copy(
                    isLoading = false,
                    trashItems = res.data ?: emptyList(),
                    lastRustOpUs = res.elapsedUs
                )
            }
        }
    }

    fun restoreTrash(ids: List<String>) {
        viewModelScope.launch {
            val res = repo.restoreTrash(ids)
            _uiState.update {
                it.copy(
                    cleanupReport = null,
                    statusBanner = if (res.ok) "Restored ${res.data?.succeeded?.size ?: 0} item(s)" else res.error
                )
            }
            loadTrash()
            refreshOverview(showSpinner = false)
        }
    }

    fun emptyTrash(ids: List<String> = emptyList()) {
        viewModelScope.launch {
            val res = repo.emptyTrash(ids)
            _uiState.update {
                it.copy(
                    statusBanner = if (res.ok) "Deleted ${res.data?.succeeded?.size ?: 0} item(s) permanently" else res.error
                )
            }
            loadTrash()
            refreshOverview(showSpinner = false)
        }
    }

    fun runSearch(query: String, category: String) {
        _uiState.update { it.copy(searchQuery = query, searchCategory = category) }
        if (query.isBlank()) {
            _uiState.update { it.copy(searchResults = emptyList()) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val res = repo.search(query, category, _uiState.value.showHidden)
            _uiState.update {
                it.copy(
                    isLoading = false,
                    searchResults = res.data ?: emptyList(),
                    lastRustOpUs = res.elapsedUs,
                    lastMemoryKb = res.memoryKb
                )
            }
        }
    }

    fun analyzeCleanup(force: Boolean = false) {
        if (!force && _uiState.value.cleanupReport != null) {
            return
        }
        if (_uiState.value.isScanningCleanup) return
        synchronized(recentlyDeletedPaths) {
            recentlyDeletedPaths.clear()
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isScanningCleanup = true) }
            val res = repo.analyzeCleanup(_uiState.value.showHidden)
            val deletedSnapshot = synchronized(recentlyDeletedPaths) { recentlyDeletedPaths.toSet() }
            val filteredReport = res.data?.let { r ->
                if (deletedSnapshot.isEmpty()) r else r.withoutDeletedPaths(deletedSnapshot)
            }
            _uiState.update {
                it.copy(
                    isScanningCleanup = false,
                    cleanupReport = filteredReport ?: it.cleanupReport,
                    lastRustOpUs = res.elapsedUs,
                    lastMemoryKb = res.memoryKb,
                    statusBanner = if (!res.ok) res.error else it.statusBanner
                )
            }
        }
    }

    fun runBenchmark() {
        viewModelScope.launch {
            _uiState.update { it.copy(isBenchmarking = true) }
            val res = repo.runBenchmark()
            _uiState.update {
                it.copy(
                    isBenchmarking = false,
                    benchmarkReport = res.data,
                    lastRustOpUs = res.elapsedUs,
                    lastMemoryKb = res.memoryKb,
                    statusBanner = if (!res.ok) res.error else null
                )
            }
        }
    }

    fun setShowHidden(value: Boolean) {
        _uiState.update { it.copy(showHidden = value, cleanupReport = null) }
        refreshOverview(showSpinner = true)
    }

    fun setMoveToTrash(value: Boolean) {
        _uiState.update { it.copy(moveToTrashOnDelete = value) }
    }

    fun setDarkMode(value: Boolean?) {
        _uiState.update { it.copy(darkMode = value) }
    }

    fun clearBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }

    fun openEntry(entry: FileEntry, contextList: List<FileEntry> = emptyList()) {
        if (entry.isDir) {
            popToBrowserOrReplace(entry.path)
            return
        }
        if (_uiState.value.isPickerMode) {
            pickerCallback?.invoke(entry)
            return
        }
        if (entry.category == "image") {
            val imgs = contextList.filter { !it.isDir && it.category == "image" }
            val list = if (imgs.any { it.path == entry.path }) imgs else listOf(entry)
            val idx = list.indexOfFirst { it.path == entry.path }.coerceAtLeast(0)
            _uiState.update { it.copy(imagePreview = ImagePreviewState(list, idx)) }
            return
        }
        if (entry.category == "audio") {
            playAudio(entry)
            return
        }
        if (entry.extension == "zip") {
            viewModelScope.launch {
                val res = repo.listZipContents(entry.path)
                if (res.ok && res.data != null) {
                    _uiState.update { it.copy(zipPreview = ZipPreviewState(entry, res.data)) }
                } else {
                    openExternally(entry)
                }
            }
            return
        }
        if (entry.extension in setOf(
                "txt", "md", "json", "xml", "log", "csv", "rs", "kt", "java", "py",
                "yaml", "yml", "toml", "hlsl", "hlsli", "fx", "glsl", "vert", "frag",
                "comp", "wgsl", "agsl", "c", "cpp", "h"
            )
        ) {
            viewModelScope.launch {
                repo.readTextPreview(entry.path).onSuccess { text ->
                    _uiState.update { it.copy(textPreview = TextPreviewState(entry, text)) }
                }.onFailure {
                    openExternally(entry)
                }
            }
            return
        }
        openExternally(entry)
    }

    fun openExternally(entry: FileEntry) {
        repo.openFile(entry).onFailure { err ->
            _uiState.update { it.copy(statusBanner = "Cannot open file: ${err.message}") }
        }
    }

    fun shareEntries(entries: List<FileEntry>) {
        repo.shareFiles(entries).onFailure { err ->
            _uiState.update { it.copy(statusBanner = err.message ?: "Share failed") }
        }
    }
}
