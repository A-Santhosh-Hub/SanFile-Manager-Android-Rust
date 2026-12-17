package sanstudio.sanfile.com.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ThumbnailUtils
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import java.io.File

object ThumbnailLoader {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val decodeDispatcher = Dispatchers.IO.limitedParallelism(3)

    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    suspend fun loadThumbnail(context: Context, entry: FileEntry): Bitmap? {
        if (entry.isDir) return null
        val key = "${entry.path}:${entry.modifiedMs}"
        cache.get(key)?.let { return it }

        val bmp = withContext(decodeDispatcher) {
            runCatching {
                when (entry.category) {
                    "image" -> decodeSampledImage(entry.path, 220, 220)
                    "video" -> createVideoThumb(entry.path)
                    "apk" -> loadApkIcon(context, entry.path)
                    else -> null
                }
            }.getOrNull()
        }
        if (bmp != null) {
            cache.put(key, bmp)
        }
        return bmp
    }

    private fun decodeSampledImage(path: String, reqWidth: Int, reqHeight: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null

        var inSample = 1
        while (opts.outHeight / inSample > reqHeight * 2 || opts.outWidth / inSample > reqWidth * 2) {
            inSample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = inSample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeFile(path, decodeOpts)
    }

    @Suppress("DEPRECATION")
    private fun createVideoThumb(path: String): Bitmap? {
        val file = File(path)
        if (!file.exists()) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ThumbnailUtils.createVideoThumbnail(file, Size(240, 240), null)
        } else {
            ThumbnailUtils.createVideoThumbnail(
                path,
                android.provider.MediaStore.Video.Thumbnails.MINI_KIND
            )
        }
    }

    private fun loadApkIcon(context: Context, path: String): Bitmap? {
        val pm = context.packageManager
        val pkgInfo = pm.getPackageArchiveInfo(path, 0) ?: return null
        pkgInfo.applicationInfo?.apply {
            sourceDir = path
            publicSourceDir = path
            return loadIcon(pm).toBitmap(128, 128)
        }
        return null
    }
}
