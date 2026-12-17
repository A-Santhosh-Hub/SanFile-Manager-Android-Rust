package sanstudio.sanfile.com.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import sanstudio.sanfile.com.rust.RustEngine
import java.io.File
import java.io.FileOutputStream
import java.util.TimeZone

class SanFileRepository(private val context: Context) {
    val storageRoot: String
        get() = Environment.getExternalStorageDirectory().absolutePath

    val trashRoot: String
        get() = "$storageRoot/.SanFileTrash"

    val metaDir: String
        get() = File(context.filesDir, "sanfile_meta").absolutePath

    val safeRoot: String
        get() = File(context.filesDir, "sanfile_safe").absolutePath

    suspend fun getEngineInfo(): RustResult<EngineInfo> = withContext(Dispatchers.IO) {
        JsonParsers.parseEnvelope(RustEngine.nativeGetEngineInfo()) { root ->
            JsonParsers.parseEngineInfo(root.getJSONObject("data"))
        }
    }

    suspend fun getCachedOverview(showHidden: Boolean): RustResult<ScanOverview?> =
        withContext(Dispatchers.IO) {
            val tzOffsetSecs = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000
            JsonParsers.parseEnvelope(
                RustEngine.nativeGetCachedOverview(storageRoot, trashRoot, metaDir, showHidden, tzOffsetSecs)
            ) { root ->
                if (root.isNull("data")) null else JsonParsers.parseOverview(root.getJSONObject("data"))
            }
        }

    suspend fun scanOverview(showHidden: Boolean): RustResult<ScanOverview> =
        withContext(Dispatchers.IO) {
            val tzOffsetSecs = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000
            JsonParsers.parseEnvelope(
                RustEngine.nativeScanOverview(storageRoot, trashRoot, metaDir, showHidden, tzOffsetSecs)
            ) { root ->
                JsonParsers.parseOverview(root.getJSONObject("data"))
            }
        }

    suspend fun listDirectory(
        path: String,
        showHidden: Boolean,
        sortBy: String,
        ascending: Boolean
    ): RustResult<DirectoryListing> = withContext(Dispatchers.IO) {
        JsonParsers.parseEnvelope(
            RustEngine.nativeListDirectory(path, showHidden, sortBy, ascending)
        ) { root ->
            JsonParsers.parseDirectoryListing(root.getJSONObject("data"))
        }
    }

    suspend fun listCategory(
        category: String,
        showHidden: Boolean,
        sortBy: String,
        ascending: Boolean
    ): RustResult<List<FileEntry>> = withContext(Dispatchers.IO) {
        JsonParsers.parseEnvelope(
            RustEngine.nativeListCategory(storageRoot, category, showHidden, sortBy, ascending)
        ) { root ->
            JsonParsers.parseFileList(root.getJSONArray("data"))
        }
    }

    suspend fun search(
        query: String,
        category: String,
        showHidden: Boolean,
        maxResults: Int = 250
    ): RustResult<List<FileEntry>> = withContext(Dispatchers.IO) {
        JsonParsers.parseEnvelope(
            RustEngine.nativeSearch(storageRoot, query, category, showHidden, maxResults)
        ) { root ->
            JsonParsers.parseFileList(root.getJSONObject("data").optJSONArray("items"))
        }
    }

    suspend fun analyzeCleanup(showHidden: Boolean): RustResult<CleanupReport> =
        withContext(Dispatchers.IO) {
            JsonParsers.parseEnvelope(
                RustEngine.nativeAnalyzeCleanup(storageRoot, showHidden)
            ) { root ->
                JsonParsers.parseCleanup(root.getJSONObject("data"))
            }
        }

    suspend fun runBenchmark(): RustResult<BenchmarkReport> = withContext(Dispatchers.IO) {
        JsonParsers.parseEnvelope(RustEngine.nativeRunBenchmark(storageRoot)) { root ->
            JsonParsers.parseBenchmark(root.getJSONObject("data"))
        }
    }

    suspend fun copyFiles(sources: List<String>, destDir: String): RustResult<BatchOpResult> =
        withContext(Dispatchers.IO) {
            val json = JSONArray(sources).toString()
            JsonParsers.parseEnvelope(RustEngine.nativeCopyFiles(json, destDir)) { root ->
                JsonParsers.parseBatchResult(root.getJSONObject("data"))
            }
        }

    suspend fun moveFiles(sources: List<String>, destDir: String): RustResult<BatchOpResult> =
        withContext(Dispatchers.IO) {
            val json = JSONArray(sources).toString()
            JsonParsers.parseEnvelope(RustEngine.nativeMoveFiles(json, destDir)) { root ->
                JsonParsers.parseBatchResult(root.getJSONObject("data"))
            }
        }

    suspend fun deleteFiles(
        sources: List<String>,
        moveToTrash: Boolean
    ): RustResult<BatchOpResult> = withContext(Dispatchers.IO) {
        val json = JSONArray(sources).toString()
        JsonParsers.parseEnvelope(
            RustEngine.nativeDeleteFiles(json, moveToTrash, trashRoot)
        ) { root ->
            JsonParsers.parseBatchResult(root.getJSONObject("data"))
        }
    }

    suspend fun listTrash(): RustResult<List<TrashItem>> = withContext(Dispatchers.IO) {
        JsonParsers.parseEnvelope(RustEngine.nativeListTrash(trashRoot)) { root ->
            JsonParsers.parseTrashList(root.getJSONArray("data"))
        }
    }

    suspend fun restoreTrash(ids: List<String>): RustResult<BatchOpResult> =
        withContext(Dispatchers.IO) {
            val json = JSONArray(ids).toString()
            JsonParsers.parseEnvelope(RustEngine.nativeRestoreTrash(json, trashRoot)) { root ->
                JsonParsers.parseBatchResult(root.getJSONObject("data"))
            }
        }

    suspend fun emptyTrash(ids: List<String> = emptyList()): RustResult<BatchOpResult> =
        withContext(Dispatchers.IO) {
            val json = JSONArray(ids).toString()
            JsonParsers.parseEnvelope(RustEngine.nativeEmptyTrash(json, trashRoot)) { root ->
                JsonParsers.parseBatchResult(root.getJSONObject("data"))
            }
        }

    suspend fun rename(path: String, newName: String): RustResult<String> =
        withContext(Dispatchers.IO) {
            JsonParsers.parseEnvelope(RustEngine.nativeRename(path, newName)) { root ->
                root.optString("data")
            }
        }

    suspend fun createFolder(parentPath: String, name: String): RustResult<String> =
        withContext(Dispatchers.IO) {
            JsonParsers.parseEnvelope(RustEngine.nativeCreateFolder(parentPath, name)) { root ->
                root.optString("data")
            }
        }

    suspend fun compressZip(sources: List<String>, destZipPath: String): RustResult<Long> =
        withContext(Dispatchers.IO) {
            val json = JSONArray(sources).toString()
            JsonParsers.parseEnvelope(RustEngine.nativeCompressZip(json, destZipPath)) { root ->
                root.optLong("data")
            }
        }

    suspend fun extractZip(zipPath: String, destDir: String): RustResult<Long> =
        withContext(Dispatchers.IO) {
            JsonParsers.parseEnvelope(RustEngine.nativeExtractZip(zipPath, destDir)) { root ->
                root.optLong("data")
            }
        }

    suspend fun listZipContents(zipPath: String): RustResult<List<ZipEntryInfo>> =
        withContext(Dispatchers.IO) {
            JsonParsers.parseEnvelope(RustEngine.nativeListZipContents(zipPath)) { root ->
                JsonParsers.parseZipEntries(root.getJSONArray("data"))
            }
        }

    suspend fun readTextPreview(path: String, maxBytes: Int = 128 * 1024): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val file = File(path)
                file.inputStream().use { input ->
                    val buf = ByteArray(maxBytes)
                    val read = input.read(buf)
                    if (read <= 0) "" else String(buf, 0, read, Charsets.UTF_8)
                }
            }
        }

    suspend fun fileDetails(path: String, computeHash: Boolean = true): RustResult<FileDetails> =
        withContext(Dispatchers.IO) {
            JsonParsers.parseEnvelope(RustEngine.nativeFileDetails(path, computeHash)) { root ->
                JsonParsers.parseFileDetails(root.getJSONObject("data"))
            }
        }

    suspend fun listTags(): RustResult<List<TaggedItem>> = withContext(Dispatchers.IO) {
        JsonParsers.parseEnvelope(RustEngine.nativeListTags(metaDir)) { root ->
            JsonParsers.parseTagList(root.getJSONArray("data"))
        }
    }

    suspend fun toggleTag(path: String, tag: String = "Starred"): RustResult<Boolean> =
        withContext(Dispatchers.IO) {
            JsonParsers.parseEnvelope(RustEngine.nativeToggleTag(metaDir, path, tag)) { root ->
                root.optBoolean("data")
            }
        }

    suspend fun writeTextFile(path: String, content: String): RustResult<Long> =
        withContext(Dispatchers.IO) {
            JsonParsers.parseEnvelope(RustEngine.nativeWriteTextFile(path, content)) { root ->
                root.optLong("data")
            }
        }

    suspend fun safeBoxStatus(): RustResult<SafeBoxStatus> = withContext(Dispatchers.IO) {
        JsonParsers.parseEnvelope(RustEngine.nativeSafeBoxStatus(safeRoot)) { root ->
            JsonParsers.parseSafeBoxStatus(root.getJSONObject("data"))
        }
    }

    suspend fun safeBoxSetupPin(pin: String): RustResult<Boolean> = withContext(Dispatchers.IO) {
        JsonParsers.parseEnvelope(RustEngine.nativeSafeBoxSetupPin(safeRoot, pin)) { root ->
            root.optBoolean("data")
        }
    }

    suspend fun safeBoxList(pin: String): RustResult<List<SafeBoxItem>> =
        withContext(Dispatchers.IO) {
            JsonParsers.parseEnvelope(RustEngine.nativeSafeBoxList(safeRoot, pin)) { root ->
                JsonParsers.parseSafeBoxList(root.getJSONArray("data"))
            }
        }

    suspend fun safeBoxLock(pin: String, paths: List<String>): RustResult<BatchOpResult> =
        withContext(Dispatchers.IO) {
            val json = JSONArray(paths).toString()
            JsonParsers.parseEnvelope(RustEngine.nativeSafeBoxLock(safeRoot, pin, json)) { root ->
                JsonParsers.parseBatchResult(root.getJSONObject("data"))
            }
        }

    suspend fun safeBoxUnlock(pin: String, ids: List<String>): RustResult<BatchOpResult> =
        withContext(Dispatchers.IO) {
            val json = JSONArray(ids).toString()
            JsonParsers.parseEnvelope(RustEngine.nativeSafeBoxUnlock(safeRoot, pin, json)) { root ->
                JsonParsers.parseBatchResult(root.getJSONObject("data"))
            }
        }

    suspend fun listStorageVolumes(): List<StorageVolumeInfo> = withContext(Dispatchers.IO) {
        val result = mutableListOf<StorageVolumeInfo>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            sm?.storageVolumes?.forEach { vol ->
                val dir = vol.directory ?: return@forEach
                val statsRes = JsonParsers.parseEnvelope(
                    RustEngine.nativeGetStorageStats(dir.absolutePath)
                ) { root -> JsonParsers.parseStorageStats(root.getJSONObject("data")) }
                val stats = statsRes.data ?: StorageStats(dir.absolutePath, 0, 0, 0)
                val label = if (vol.isPrimary) "Phone storage" else (vol.getDescription(context) ?: "External storage")
                result.add(
                    StorageVolumeInfo(
                        label = label,
                        path = dir.absolutePath,
                        isPrimary = vol.isPrimary,
                        isRemovable = vol.isRemovable,
                        stats = stats
                    )
                )
            }
        }
        if (result.isEmpty()) {
            val statsRes = JsonParsers.parseEnvelope(
                RustEngine.nativeGetStorageStats(storageRoot)
            ) { root -> JsonParsers.parseStorageStats(root.getJSONObject("data")) }
            result.add(
                StorageVolumeInfo(
                    label = "Phone storage",
                    path = storageRoot,
                    isPrimary = true,
                    isRemovable = false,
                    stats = statsRes.data ?: StorageStats(storageRoot, 0, 0, 0)
                )
            )
        }
        result
    }

    suspend fun listInstalledApps(includeSystem: Boolean = false): List<InstalledAppInfo> =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val apps = pm.getInstalledApplications(0)
            apps.mapNotNull { ai ->
                val isSystem = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                if (!includeSystem && isSystem) return@mapNotNull null
                val src = ai.sourceDir ?: return@mapNotNull null
                val file = File(src)
                val pkgInfo = runCatching { pm.getPackageInfo(ai.packageName, 0) }.getOrNull()
                InstalledAppInfo(
                    appName = pm.getApplicationLabel(ai).toString(),
                    packageName = ai.packageName,
                    versionName = pkgInfo?.versionName ?: "1.0",
                    apkPath = src,
                    apkSize = if (file.exists()) file.length() else 0L
                )
            }.sortedBy { it.appName.lowercase() }
        }

    suspend fun backupAppApk(app: InstalledAppInfo): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val destDir = "$storageRoot/Download/SanFile_AppBackups"
            val srcFile = File(app.apkPath)
            val safeName = "${app.appName.replace(Regex("[^A-Za-z0-9._-]"), "_")}_${app.versionName}.apk"
            val destFile = File(destDir, safeName)
            File(destDir).mkdirs()
            srcFile.inputStream().use { input ->
                destFile.outputStream().use { output ->
                    input.copyTo(output, bufferSize = 65536)
                }
            }
            destFile.absolutePath
        }
    }

    suspend fun buildPdfFromImages(imagePaths: List<String>, destPdfPath: String): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatching {
                val doc = PdfDocument()
                var pageNum = 0
                try {
                    for (imgPath in imagePaths) {
                        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(imgPath, opts)
                        if (opts.outWidth <= 0 || opts.outHeight <= 0) continue

                        var sample = 1
                        while (opts.outWidth / sample > 1600 || opts.outHeight / sample > 1600) {
                            sample *= 2
                        }
                        val bmp = BitmapFactory.decodeFile(
                            imgPath,
                            BitmapFactory.Options().apply { inSampleSize = sample }
                        ) ?: continue

                        pageNum++
                        val pageInfo = PdfDocument.PageInfo.Builder(bmp.width, bmp.height, pageNum).create()
                        val page = doc.startPage(pageInfo)
                        page.canvas.drawBitmap(bmp, 0f, 0f, null)
                        doc.finishPage(page)
                        bmp.recycle()
                    }
                    require(pageNum > 0) { "No valid images selected" }
                    File(destPdfPath).parentFile?.mkdirs()
                    FileOutputStream(destPdfPath).use { out -> doc.writeTo(out) }
                } finally {
                    doc.close()
                }
                pageNum
            }
        }

    fun getFileUri(path: String) =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(path))

    fun openFile(entry: FileEntry): Result<Unit> = runCatching {
        val file = File(entry.path)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, entry.mimeType.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Open ${entry.name}").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    fun shareFiles(entries: List<FileEntry>): Result<Unit> = runCatching {
        val files = entries.filter { !it.isDir }
        require(files.isNotEmpty()) { "Select at least one file to share" }
        val uris = ArrayList(files.map {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(it.path))
        })
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = files.first().mimeType.ifBlank { "*/*" }
                putExtra(Intent.EXTRA_STREAM, uris.first())
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            }
        }.apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Share via SanFile").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }
}
