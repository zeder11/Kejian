package com.zeder11.kejian.data

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

object BackgroundImageStorage {
    private const val FILE_PREFIX = "custom_bg_"
    private const val FILE_SUFFIX = ".jpg"
    private const val MAX_DIMENSION_PX = 1600

    suspend fun importBackgroundImage(
        context: Context, uri: Uri, commit: suspend (String) -> Unit = {}
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = decodeScaledBitmap(context.contentResolver, uri, MAX_DIMENSION_PX)
                ?: error("无法读取所选图片，请换一张图片重试")
            val dest = try {
                val temp = File.createTempFile(FILE_PREFIX, ".tmp", context.filesDir)
                try {
                    FileOutputStream(temp).use { out ->
                        check(bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)) { "保存背景图失败" }
                    }
                    val target = File(context.filesDir, temp.nameWithoutExtension + FILE_SUFFIX)
                    check(temp.renameTo(target)) { "保存背景图失败" }
                    target
                } finally {
                    temp.delete()
                }
            } finally {
                bitmap.recycle()
            }

            // Keep the previous photo until its replacement is safely referenced by DataStore.
            try {
                commit(dest.absolutePath)
            } catch (failure: Throwable) {
                dest.delete()
                throw failure
            }
            context.filesDir.listFiles()?.forEach { f ->
                if (f.name.startsWith(FILE_PREFIX) && f.name.endsWith(FILE_SUFFIX) && f.absolutePath != dest.absolutePath) {
                    runCatching { f.delete() }
                }
            }
            dest.absolutePath
        }
    }

    fun clearBackgroundImages(context: Context) {
        context.filesDir.listFiles()?.forEach { f ->
            if (f.name.startsWith(FILE_PREFIX) && f.name.endsWith(FILE_SUFFIX)) {
                runCatching { f.delete() }
            }
        }
    }

    fun loadBackgroundBitmap(path: String, maxDim: Int = 0): Bitmap? {
        if (path.isBlank()) return null
        val file = File(path)
        if (!file.exists() || !file.isFile) return null
        return runCatching {
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.RGB_565
                if (maxDim > 0) {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.absolutePath, bounds)
                    if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                        inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
                    }
                }
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        }.getOrNull()
    }

    private fun decodeScaledBitmap(resolver: ContentResolver, uri: Uri, maxDim: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val decoded = runCatching {
                val source = if (uri.scheme == ContentResolver.SCHEME_FILE) {
                    val path = uri.path
                    if (!path.isNullOrBlank()) {
                        ImageDecoder.createSource(File(path))
                    } else {
                        ImageDecoder.createSource(resolver, uri)
                    }
                } else {
                    ImageDecoder.createSource(resolver, uri)
                }
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    val maxSide = maxOf(w, h)
                    if (maxSide > maxDim && w > 0 && h > 0) {
                        val scale = maxDim.toFloat() / maxSide.toFloat()
                        decoder.setTargetSize(
                            (w * scale).roundToInt().coerceAtLeast(1),
                            (h * scale).roundToInt().coerceAtLeast(1)
                        )
                    }
                }
            }.getOrNull()
            if (decoded != null) return decoded
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsStream = openImageStream(resolver, uri) ?: return null
        boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return openImageStream(resolver, uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
    }

    private fun openImageStream(resolver: ContentResolver, uri: Uri) =
        runCatching { resolver.openInputStream(uri) }.getOrNull()
            ?: resolver.openFileDescriptor(uri, "r")?.let { ParcelFileDescriptor.AutoCloseInputStream(it) }

    private fun computeInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var inSampleSize = 1
        var w = width
        var h = height
        while (w > maxDim || h > maxDim) {
            w /= 2
            h /= 2
            inSampleSize *= 2
        }
        return inSampleSize.coerceAtLeast(1)
    }
}
