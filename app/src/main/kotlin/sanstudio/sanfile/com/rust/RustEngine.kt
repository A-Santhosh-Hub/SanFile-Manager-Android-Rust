package sanstudio.sanfile.com.rust

/**
 * Direct JNI bridge to `libsanfile_core.so` compiled from Rust.
 * All heavy filesystem scanning, sorting, deduplication, hashing, ZIP,
 * and batch I/O operations execute natively in compiled Rust threads.
 */
object RustEngine {
    init {
        System.loadLibrary("sanfile_core")
    }

    external fun nativeGetEngineInfo(): String

    external fun nativeListDirectory(
        path: String,
        showHidden: Boolean,
        sortBy: String,
        ascending: Boolean
    ): String

    external fun nativeGetStorageStats(rootPath: String): String

    external fun nativeGetCachedOverview(
        rootPath: String,
        trashRoot: String,
        metaDir: String,
        showHidden: Boolean,
        tzOffsetSecs: Int
    ): String

    external fun nativeScanOverview(
        rootPath: String,
        trashRoot: String,
        metaDir: String,
        showHidden: Boolean,
        tzOffsetSecs: Int
    ): String

    external fun nativeListCategory(
        rootPath: String,
        category: String,
        showHidden: Boolean,
        sortBy: String,
        ascending: Boolean
    ): String

    external fun nativeSearch(
        rootPath: String,
        query: String,
        category: String,
        showHidden: Boolean,
        maxResults: Int
    ): String

    external fun nativeAnalyzeCleanup(rootPath: String, showHidden: Boolean): String

    external fun nativeRunBenchmark(rootPath: String): String

    external fun nativeCopyFiles(sourcesJson: String, destDir: String): String

    external fun nativeMoveFiles(sourcesJson: String, destDir: String): String

    external fun nativeDeleteFiles(
        sourcesJson: String,
        moveToTrash: Boolean,
        trashRoot: String
    ): String

    external fun nativeListTrash(trashRoot: String): String

    external fun nativeRestoreTrash(idsJson: String, trashRoot: String): String

    external fun nativeEmptyTrash(idsJson: String, trashRoot: String): String

    external fun nativeRename(path: String, newName: String): String

    external fun nativeCreateFolder(parentPath: String, name: String): String

    external fun nativeCompressZip(sourcesJson: String, destZip: String): String

    external fun nativeExtractZip(zipPath: String, destDir: String): String

    external fun nativeListZipContents(zipPath: String): String

    external fun nativeFileDetails(path: String, computeHash: Boolean): String

    external fun nativeListTags(metaDir: String): String

    external fun nativeToggleTag(metaDir: String, path: String, tag: String): String

    external fun nativeWriteTextFile(path: String, content: String): String

    external fun nativeSafeBoxStatus(safeRoot: String): String

    external fun nativeSafeBoxSetupPin(safeRoot: String, pin: String): String

    external fun nativeSafeBoxList(safeRoot: String, pin: String): String

    external fun nativeSafeBoxLock(safeRoot: String, pin: String, sourcesJson: String): String

    external fun nativeSafeBoxUnlock(safeRoot: String, pin: String, idsJson: String): String
}
