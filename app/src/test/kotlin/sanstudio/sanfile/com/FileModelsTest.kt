package sanstudio.sanfile.com

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import sanstudio.sanfile.com.data.*

class FileModelsTest {
    @Test
    fun formatBytes_scalesUnits() {
        assertEquals("0 B", formatBytes(0))
        assertEquals("512 B", formatBytes(512))
        assertEquals("1.00 KB", formatBytes(1024))
        assertEquals("2.50 MB", formatBytes((2.5 * 1024 * 1024).toLong()))
    }

    @Test
    fun parseEnvelope_decodesStorageStats() {
        val raw = """
            {
              "ok": true,
              "elapsed_us": 420,
              "memory_kb": 18432,
              "data": {
                "root_path": "/storage/emulated/0",
                "total_bytes": 128000000000,
                "available_bytes": 20220000000,
                "used_bytes": 107780000000
              }
            }
        """.trimIndent()
        val parsed = JsonParsers.parseEnvelope(raw) { root ->
            JsonParsers.parseStorageStats(root.getJSONObject("data"))
        }
        assertTrue(parsed.ok)
        assertEquals(420L, parsed.elapsedUs)
        assertEquals(18432L, parsed.memoryKb)
        assertEquals("/storage/emulated/0", parsed.data?.rootPath)
    }

    @Test
    fun cleanupWithoutDeletedPaths_updatesReclaimableDynamically() {
        fun entry(path: String, size: Long) = FileEntry(
            name = path.substringAfterLast('/'),
            path = path,
            parent = "/sdcard",
            isDir = false,
            isHidden = false,
            size = size,
            modifiedMs = 1L,
            childCount = null,
            extension = "bin",
            mimeType = "application/octet-stream",
            category = "other",
            sourceLabel = "Phone storage"
        )
        val large1 = entry("/sdcard/big1.mkv", 5_000_000_000L)
        val dupA = entry("/sdcard/dupA.bin", 100_000L)
        val dupB = entry("/sdcard/dupB.bin", 100_000L)

        val report = CleanupReport(
            allFiles = listOf(large1, dupA, dupB),
            duplicateGroups = listOf(DuplicateGroup("abc", 100_000L, 100_000L, listOf(dupA, dupB))),
            emptyFolders = emptyList(),
            junkReclaimableBytes = 100_000L,
            largeFilesBytes = 5_000_000_000L,
            reclaimableBytes = 5_000_100_000L,
            totalFilesScanned = 3L,
            scanElapsedMs = 12.5,
            threadsUsed = 8
        )

        val afterDeleteLarge = report.withoutDeletedPaths(setOf("/sdcard/big1.mkv"))
        assertEquals(0, afterDeleteLarge.largeFiles.size)
        assertEquals(0L, afterDeleteLarge.largeFilesBytes)
        assertEquals(100_000L, afterDeleteLarge.reclaimableBytes)

        val afterDeleteDup = afterDeleteLarge.withoutDeletedPaths(setOf("/sdcard/dupB.bin"))
        assertEquals(0, afterDeleteDup.duplicateGroups.size)
        assertEquals(0L, afterDeleteDup.reclaimableBytes)
    }

    @Test
    fun cleanupReport_separatesDevConfigsFromNormalDocuments() {
        fun entry(path: String, ext: String, category: String) = FileEntry(
            name = path.substringAfterLast('/'),
            path = path,
            parent = "/sdcard",
            isDir = false,
            isHidden = false,
            size = 1024L,
            modifiedMs = 1L,
            childCount = null,
            extension = ext,
            mimeType = "application/octet-stream",
            category = category,
            sourceLabel = "Phone storage"
        )
        val pdf = entry("/sdcard/invoice.pdf", "pdf", "document")
        val xml = entry("/sdcard/prefs.xml", "xml", "other")
        val json = entry("/sdcard/config.json", "json", "other")

        val report = CleanupReport(
            allFiles = listOf(pdf, xml, json),
            duplicateGroups = emptyList(),
            emptyFolders = emptyList(),
            junkReclaimableBytes = 0L,
            largeFilesBytes = 0L,
            reclaimableBytes = 0L,
            totalFilesScanned = 3L,
            scanElapsedMs = 4.0,
            threadsUsed = 8
        )

        assertEquals(listOf(pdf), report.documentFiles)
        assertEquals(listOf(pdf), report.userVisibleFiles)
        assertEquals(listOf(xml, json), report.devConfigFiles)
    }
}
