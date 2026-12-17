package sanstudio.sanfile.com.data

import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow

data class RustResult<T>(
    val ok: Boolean,
    val data: T?,
    val error: String?,
    val elapsedUs: Long,
    val memoryKb: Long
)

@Immutable
data class FileEntry(
    val name: String,
    val path: String,
    val parent: String,
    val isDir: Boolean,
    val isHidden: Boolean,
    val size: Long,
    val modifiedMs: Long,
    val childCount: Long?,
    val extension: String,
    val mimeType: String,
    val category: String,
    val sourceLabel: String
)

@Immutable
data class DirectoryListing(
    val path: String,
    val entries: List<FileEntry>,
    val totalDirs: Long,
    val totalFiles: Long,
    val totalSize: Long
)

@Immutable
data class StorageStats(
    val rootPath: String,
    val totalBytes: Long,
    val availableBytes: Long,
    val usedBytes: Long
)

@Immutable
data class CategoryCounts(
    val images: Long = 0,
    val imagesBytes: Long = 0,
    val videos: Long = 0,
    val videosBytes: Long = 0,
    val audio: Long = 0,
    val audioBytes: Long = 0,
    val documents: Long = 0,
    val documentsBytes: Long = 0,
    val apks: Long = 0,
    val apksBytes: Long = 0,
    val archives: Long = 0,
    val archivesBytes: Long = 0
)

@Immutable
data class QuickAccessCounts(
    val whatsapp: Long = 0,
    val telegram: Long = 0,
    val messenger: Long = 0,
    val screenshots: Long = 0,
    val downloads: Long = 0
)

@Immutable
data class RecentGroup(
    val dayKey: String,
    val dayTimestampMs: Long,
    val sourceLabel: String,
    val items: List<FileEntry>,
    val totalInGroup: Int
)

@Immutable
data class GpuTelemetry(
    val gpuActive: Boolean = false,
    val gpuRenderer: String = "",
    val gpuVendor: String = "",
    val gpuVersion: String = "",
    val gpuElapsedMs: Double = 0.0,
    val gpuWorkgroups: Int = 0,
    val maxComputeInvocations: Int = 0,
    val gpuHeatmap: List<Int> = emptyList()
) {
    fun shortName(): String {
        val clean = gpuRenderer.trim()
        if (clean.isEmpty()) return if (gpuActive) "GLES 3.1 GPU" else "CPU+GPU"
        return clean.take(22)
    }
}

@Immutable
data class ScanOverview(
    val storage: StorageStats,
    val categories: CategoryCounts,
    val quickAccess: QuickAccessCounts,
    val trashCount: Long,
    val tagCount: Long,
    val recentGroups: List<RecentGroup>,
    val totalFilesScanned: Long,
    val totalDirsScanned: Long,
    val scanElapsedMs: Double,
    val filesPerSec: Double,
    val threadsUsed: Int,
    val gpu: GpuTelemetry = GpuTelemetry()
)

@Immutable
data class DuplicateGroup(
    val sha256: String,
    val fileSize: Long,
    val wastedBytes: Long,
    val files: List<FileEntry>
)

@Immutable
data class ZipEntryInfo(
    val name: String,
    val size: Long,
    val compressedSize: Long,
    val isDir: Boolean
)

@Immutable
data class SafeBoxItem(
    val id: String,
    val originalName: String,
    val originalPath: String,
    val vaultFile: String,
    val size: Long,
    val lockedAtMs: Long,
    val mimeType: String
)

@Immutable
data class SafeBoxStatus(
    val hasPin: Boolean,
    val itemCount: Long,
    val totalBytes: Long
)

@Immutable
data class StorageVolumeInfo(
    val label: String,
    val path: String,
    val isPrimary: Boolean,
    val isRemovable: Boolean,
    val stats: StorageStats
)

data class InstalledAppInfo(
    val appName: String,
    val packageName: String,
    val versionName: String,
    val apkPath: String,
    val apkSize: Long
)

@Immutable
data class CleanupReport(
    val allFiles: List<FileEntry>,
    val duplicateGroups: List<DuplicateGroup>,
    val emptyFolders: List<FileEntry>,
    val junkReclaimableBytes: Long,
    val largeFilesBytes: Long,
    val reclaimableBytes: Long,
    val totalFilesScanned: Long,
    val scanElapsedMs: Double,
    val threadsUsed: Int,
    val gpu: GpuTelemetry = GpuTelemetry()
) {
    val largeFiles: List<FileEntry>
        get() = allFiles.filter { it.size >= 20L * 1024L * 1024L }

    val highGbFiles: List<FileEntry>
        get() = allFiles.filter { it.size >= 100L * 1024L * 1024L }

    val videoFiles: List<FileEntry>
        get() = allFiles.filter { it.category == "video" }

    val audioFiles: List<FileEntry>
        get() = allFiles.filter { it.category == "audio" }

    val documentFiles: List<FileEntry>
        get() = allFiles.filter { it.category == "document" }

    val archiveFiles: List<FileEntry>
        get() = allFiles.filter { it.category == "archive" }

    val apkInstallers: List<FileEntry>
        get() = allFiles.filter { it.category == "apk" }

    val tempFiles: List<FileEntry>
        get() = allFiles.filter {
            it.extension in setOf("tmp", "temp", "bak", "log", "cache") || it.name.endsWith(".tmp")
        }

    val devConfigFiles: List<FileEntry>
        get() = allFiles.filter { isDevConfigFile(it) }

    val userVisibleFiles: List<FileEntry>
        get() = allFiles.filterNot { isDevConfigFile(it) }

    companion object {
        private val DEV_CONFIG_EXTS = setOf(
            "xml", "json", "html", "htm", "yaml", "yml", "toml", "ini", "cfg", "conf",
            "properties", "prop", "rs", "kt", "java", "py", "hlsl", "hlsli", "fx",
            "glsl", "vert", "frag", "comp", "wgsl", "agsl", "c", "cpp", "h", "sh", "bat", "ps1"
        )

        fun isDevConfigFile(entry: FileEntry): Boolean = entry.extension in DEV_CONFIG_EXTS
    }

    /**
     * Recomputes all counts and deduplicated reclaimable byte totals immediately in memory
     * after deleting items, avoiding redundant full-storage SHA-256 re-scans.
     */
    fun withoutDeletedPaths(deleted: Set<String>): CleanupReport {
        val nextFiles = allFiles.filterNot { it.path in deleted }
        val nextEmpty = emptyFolders.filterNot { it.path in deleted }
        val nextDups = duplicateGroups.mapNotNull { g ->
            val remaining = g.files.filterNot { it.path in deleted }
            if (remaining.size > 1) {
                g.copy(
                    files = remaining,
                    wastedBytes = g.fileSize * (remaining.size - 1)
                )
            } else {
                null
            }
        }

        val counted = HashSet<String>()
        var junkBytes = 0L
        for (g in nextDups) {
            for (dup in g.files.drop(1)) {
                if (counted.add(dup.path)) junkBytes += dup.size
            }
        }
        for (f in nextFiles) {
            val isTemp = f.extension in setOf("tmp", "temp", "bak", "log", "cache") || f.name.endsWith(".tmp")
            if ((f.category == "apk" || isTemp) && counted.add(f.path)) {
                junkBytes += f.size
            }
        }
        var largeTotal = 0L
        var extraLarge = 0L
        for (f in nextFiles) {
            if (f.size >= 20L * 1024L * 1024L) {
                largeTotal += f.size
                if (counted.add(f.path)) extraLarge += f.size
            }
        }

        return copy(
            allFiles = nextFiles,
            duplicateGroups = nextDups,
            emptyFolders = nextEmpty,
            junkReclaimableBytes = junkBytes,
            largeFilesBytes = largeTotal,
            reclaimableBytes = junkBytes + extraLarge
        )
    }
}

data class TrashItem(
    val id: String,
    val originalPath: String,
    val originalName: String,
    val storedPath: String,
    val isDir: Boolean,
    val size: Long,
    val deletedAtMs: Long
)

data class FileDetails(
    val entry: FileEntry,
    val recursiveFiles: Long,
    val recursiveDirs: Long,
    val recursiveBytes: Long,
    val readable: Boolean,
    val writable: Boolean,
    val sha256: String?
)

data class TaggedItem(
    val path: String,
    val tag: String,
    val addedAtMs: Long,
    val exists: Boolean,
    val isDir: Boolean,
    val size: Long,
    val name: String
)

data class BatchOpResult(
    val succeeded: List<String>,
    val failedCount: Int,
    val firstError: String?,
    val bytesProcessed: Long,
    val threadsUsed: Int = 1,
    val gpu: GpuTelemetry = GpuTelemetry()
)

data class EngineInfo(
    val engineName: String,
    val rustEdition: String,
    val targetArch: String,
    val cpuCores: Int,
    val allocator: String,
    val rssKb: Long,
    val features: List<String>,
    val gpu: GpuTelemetry = GpuTelemetry()
)

data class BenchmarkReport(
    val filesScanned: Long,
    val dirsScanned: Long,
    val totalBytesIndexed: Long,
    val parallelScanMs: Double,
    val singleThreadScanMs: Double,
    val speedupRatio: Double,
    val sortMs: Double,
    val sha256ThroughputMbS: Double,
    val peakRssKb: Long,
    val threadsUsed: Int,
    val gpu: GpuTelemetry = GpuTelemetry()
)

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    val idx = (ln(bytes.toDouble()) / ln(1024.0)).toInt().coerceIn(0, units.lastIndex)
    val value = bytes / 1024.0.pow(idx.toDouble())
    return if (idx == 0) "$bytes B" else String.format(Locale.US, "%.2f %s", value, units[idx])
}

fun formatDateTime(ms: Long): String {
    if (ms <= 0L) return "Unknown"
    val sdf = SimpleDateFormat("MM/dd/yyyy, HH:mm", Locale.US)
    return sdf.format(Date(ms))
}

internal object JsonParsers {
    fun <T> parseEnvelope(raw: String, mapper: (JSONObject) -> T): RustResult<T> {
        val root = JSONObject(raw)
        val ok = root.optBoolean("ok", false)
        val elapsed = root.optLong("elapsed_us", 0L)
        val mem = root.optLong("memory_kb", 0L)
        return if (ok) {
            RustResult(true, mapper(root), null, elapsed, mem)
        } else {
            RustResult(false, null, root.optString("error", "Unknown error"), elapsed, mem)
        }
    }

    fun parseFileEntry(obj: JSONObject): FileEntry = FileEntry(
        name = obj.optString("name"),
        path = obj.optString("path"),
        parent = obj.optString("parent"),
        isDir = obj.optBoolean("is_dir"),
        isHidden = obj.optBoolean("is_hidden"),
        size = obj.optLong("size"),
        modifiedMs = obj.optLong("modified_ms"),
        childCount = if (obj.isNull("child_count")) null else obj.optLong("child_count"),
        extension = obj.optString("extension"),
        mimeType = obj.optString("mime_type"),
        category = obj.optString("category"),
        sourceLabel = obj.optString("source_label")
    )

    fun parseFileList(arr: JSONArray?): List<FileEntry> {
        if (arr == null) return emptyList()
        return List(arr.length()) { i -> parseFileEntry(arr.getJSONObject(i)) }
    }

    fun parseStorageStats(obj: JSONObject): StorageStats = StorageStats(
        rootPath = obj.optString("root_path"),
        totalBytes = obj.optLong("total_bytes"),
        availableBytes = obj.optLong("available_bytes"),
        usedBytes = obj.optLong("used_bytes")
    )

    fun parseDirectoryListing(obj: JSONObject): DirectoryListing = DirectoryListing(
        path = obj.optString("path"),
        entries = parseFileList(obj.optJSONArray("entries")),
        totalDirs = obj.optLong("total_dirs"),
        totalFiles = obj.optLong("total_files"),
        totalSize = obj.optLong("total_size")
    )

    fun parseGpuTelemetry(obj: JSONObject?): GpuTelemetry {
        if (obj == null) return GpuTelemetry()
        val hm = obj.optJSONArray("gpu_heatmap")
        val bins = if (hm == null) emptyList() else List(hm.length()) { i -> hm.optInt(i) }
        return GpuTelemetry(
            gpuActive = obj.optBoolean("gpu_active"),
            gpuRenderer = obj.optString("gpu_renderer"),
            gpuVendor = obj.optString("gpu_vendor"),
            gpuVersion = obj.optString("gpu_version"),
            gpuElapsedMs = obj.optDouble("gpu_elapsed_ms"),
            gpuWorkgroups = obj.optInt("gpu_workgroups"),
            maxComputeInvocations = obj.optInt("max_compute_invocations"),
            gpuHeatmap = bins
        )
    }

    fun parseOverview(obj: JSONObject): ScanOverview {
        val cat = obj.getJSONObject("categories")
        val qa = obj.getJSONObject("quick_access")
        val rgArr = obj.optJSONArray("recent_groups") ?: JSONArray()
        val recentGroups = List(rgArr.length()) { i ->
            val g = rgArr.getJSONObject(i)
            RecentGroup(
                dayKey = g.optString("day_key"),
                dayTimestampMs = g.optLong("day_timestamp_ms"),
                sourceLabel = g.optString("source_label"),
                items = parseFileList(g.optJSONArray("items")),
                totalInGroup = g.optInt("total_in_group")
            )
        }
        return ScanOverview(
            storage = parseStorageStats(obj.getJSONObject("storage")),
            categories = CategoryCounts(
                images = cat.optLong("images"),
                imagesBytes = cat.optLong("images_bytes"),
                videos = cat.optLong("videos"),
                videosBytes = cat.optLong("videos_bytes"),
                audio = cat.optLong("audio"),
                audioBytes = cat.optLong("audio_bytes"),
                documents = cat.optLong("documents"),
                documentsBytes = cat.optLong("documents_bytes"),
                apks = cat.optLong("apks"),
                apksBytes = cat.optLong("apks_bytes"),
                archives = cat.optLong("archives"),
                archivesBytes = cat.optLong("archives_bytes")
            ),
            quickAccess = QuickAccessCounts(
                whatsapp = qa.optLong("whatsapp"),
                telegram = qa.optLong("telegram"),
                messenger = qa.optLong("messenger"),
                screenshots = qa.optLong("screenshots"),
                downloads = qa.optLong("downloads")
            ),
            trashCount = obj.optLong("trash_count"),
            tagCount = obj.optLong("tag_count"),
            recentGroups = recentGroups,
            totalFilesScanned = obj.optLong("total_files_scanned"),
            totalDirsScanned = obj.optLong("total_dirs_scanned"),
            scanElapsedMs = obj.optDouble("scan_elapsed_ms"),
            filesPerSec = obj.optDouble("files_per_sec"),
            threadsUsed = obj.optInt("threads_used"),
            gpu = parseGpuTelemetry(obj.optJSONObject("gpu"))
        )
    }

    fun parseCleanup(obj: JSONObject): CleanupReport {
        val dupArr = obj.optJSONArray("duplicate_groups") ?: JSONArray()
        val dups = List(dupArr.length()) { i ->
            val d = dupArr.getJSONObject(i)
            DuplicateGroup(
                sha256 = d.optString("sha256"),
                fileSize = d.optLong("file_size"),
                wastedBytes = d.optLong("wasted_bytes"),
                files = parseFileList(d.optJSONArray("files"))
            )
        }
        return CleanupReport(
            allFiles = parseFileList(obj.optJSONArray("all_files")),
            duplicateGroups = dups,
            emptyFolders = parseFileList(obj.optJSONArray("empty_folders")),
            junkReclaimableBytes = obj.optLong("junk_reclaimable_bytes"),
            largeFilesBytes = obj.optLong("large_files_bytes"),
            reclaimableBytes = obj.optLong("reclaimable_bytes"),
            totalFilesScanned = obj.optLong("total_files_scanned"),
            scanElapsedMs = obj.optDouble("scan_elapsed_ms"),
            threadsUsed = obj.optInt("threads_used"),
            gpu = parseGpuTelemetry(obj.optJSONObject("gpu"))
        )
    }

    fun parseZipEntries(arr: JSONArray): List<ZipEntryInfo> = List(arr.length()) { i ->
        val z = arr.getJSONObject(i)
        ZipEntryInfo(
            name = z.optString("name"),
            size = z.optLong("size"),
            compressedSize = z.optLong("compressed_size"),
            isDir = z.optBoolean("is_dir")
        )
    }

    fun parseSafeBoxStatus(obj: JSONObject): SafeBoxStatus = SafeBoxStatus(
        hasPin = obj.optBoolean("has_pin"),
        itemCount = obj.optLong("item_count"),
        totalBytes = obj.optLong("total_bytes")
    )

    fun parseSafeBoxList(arr: JSONArray): List<SafeBoxItem> = List(arr.length()) { i ->
        val s = arr.getJSONObject(i)
        SafeBoxItem(
            id = s.optString("id"),
            originalName = s.optString("original_name"),
            originalPath = s.optString("original_path"),
            vaultFile = s.optString("vault_file"),
            size = s.optLong("size"),
            lockedAtMs = s.optLong("locked_at_ms"),
            mimeType = s.optString("mime_type")
        )
    }

    fun parseTrashList(arr: JSONArray): List<TrashItem> = List(arr.length()) { i ->
        val t = arr.getJSONObject(i)
        TrashItem(
            id = t.optString("id"),
            originalPath = t.optString("original_path"),
            originalName = t.optString("original_name"),
            storedPath = t.optString("stored_path"),
            isDir = t.optBoolean("is_dir"),
            size = t.optLong("size"),
            deletedAtMs = t.optLong("deleted_at_ms")
        )
    }

    fun parseFileDetails(obj: JSONObject): FileDetails = FileDetails(
        entry = parseFileEntry(obj.getJSONObject("entry")),
        recursiveFiles = obj.optLong("recursive_files"),
        recursiveDirs = obj.optLong("recursive_dirs"),
        recursiveBytes = obj.optLong("recursive_bytes"),
        readable = obj.optBoolean("readable"),
        writable = obj.optBoolean("writable"),
        sha256 = if (obj.isNull("sha256")) null else obj.optString("sha256")
    )

    fun parseTagList(arr: JSONArray): List<TaggedItem> = List(arr.length()) { i ->
        val t = arr.getJSONObject(i)
        TaggedItem(
            path = t.optString("path"),
            tag = t.optString("tag"),
            addedAtMs = t.optLong("added_at_ms"),
            exists = t.optBoolean("exists"),
            isDir = t.optBoolean("is_dir"),
            size = t.optLong("size"),
            name = t.optString("name")
        )
    }

    fun parseBatchResult(obj: JSONObject): BatchOpResult {
        val succ = obj.optJSONArray("succeeded") ?: JSONArray()
        val fail = obj.optJSONArray("failed") ?: JSONArray()
        val firstErr = if (fail.length() > 0) fail.getJSONObject(0).optString("reason") else null
        return BatchOpResult(
            succeeded = List(succ.length()) { i -> succ.getString(i) },
            failedCount = fail.length(),
            firstError = firstErr,
            bytesProcessed = obj.optLong("bytes_processed"),
            threadsUsed = obj.optInt("threads_used", 1),
            gpu = parseGpuTelemetry(obj.optJSONObject("gpu"))
        )
    }

    fun parseEngineInfo(obj: JSONObject): EngineInfo {
        val feat = obj.optJSONArray("features") ?: JSONArray()
        return EngineInfo(
            engineName = obj.optString("engine_name"),
            rustEdition = obj.optString("rust_edition"),
            targetArch = obj.optString("target_arch"),
            cpuCores = obj.optInt("cpu_cores"),
            allocator = obj.optString("allocator"),
            rssKb = obj.optLong("rss_kb"),
            features = List(feat.length()) { i -> feat.getString(i) },
            gpu = parseGpuTelemetry(obj.optJSONObject("gpu"))
        )
    }

    fun parseBenchmark(obj: JSONObject): BenchmarkReport = BenchmarkReport(
        filesScanned = obj.optLong("files_scanned"),
        dirsScanned = obj.optLong("dirs_scanned"),
        totalBytesIndexed = obj.optLong("total_bytes_indexed"),
        parallelScanMs = obj.optDouble("parallel_scan_ms"),
        singleThreadScanMs = obj.optDouble("single_thread_scan_ms"),
        speedupRatio = obj.optDouble("speedup_ratio"),
        sortMs = obj.optDouble("sort_ms"),
        sha256ThroughputMbS = obj.optDouble("sha256_throughput_mb_s"),
        peakRssKb = obj.optLong("peak_rss_kb"),
        threadsUsed = obj.optInt("threads_used"),
        gpu = parseGpuTelemetry(obj.optJSONObject("gpu"))
    )
}
