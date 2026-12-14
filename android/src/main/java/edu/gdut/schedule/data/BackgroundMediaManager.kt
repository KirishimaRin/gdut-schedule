package edu.gdut.schedule.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import edu.gdut.schedule.NativeBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * Handles custom app image/video (<=10s) background import and EXIF-aware widget background cropping.
 * All file I/O and Bitmap decoding strictly execute on Dispatchers.IO.
 */
object BackgroundMediaManager {
    private const val MAX_BACKGROUND_BYTES = 80L * 1024L * 1024L
    private const val MAX_BACKGROUND_VIDEO_MS = 10_000L
    private val backgroundLock = Any()
    private val widgetLock = Any()

    data class ImportedBackground(
        val mediaType: String, // "image" | "video"
        val filePath: String,
        val durationMs: Long,
        val displayName: String,
    )

    suspend fun importAppBackground(context: Context, source: Uri): ImportedBackground = withContext(Dispatchers.IO) {
        synchronized(backgroundLock) {
            val cr = context.contentResolver
            val mimeType = cr.getType(source)
            val displayName = queryDisplayName(context, source)
            val lower = displayName.lowercase(Locale.ROOT)
            val mediaType = when {
                mimeType?.startsWith("image/") == true -> "image"
                mimeType?.startsWith("video/") == true -> "video"
                lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp") || lower.endsWith(".gif") -> "image"
                lower.endsWith(".mp4") || lower.endsWith(".webm") || lower.endsWith(".mkv") -> "video"
                else -> throw IllegalArgumentException("请选择图片或视频文件")
            }

            var durationMs = 0L
            if (mediaType == "video") {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, source)
                    durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                } finally {
                    retriever.release()
                }
                if (durationMs <= 0L) throw IllegalArgumentException("无法读取视频时长")
                if (durationMs > MAX_BACKGROUND_VIDEO_MS) throw IllegalArgumentException("视频时长需不超过 10 秒")
            }

            val declaredSize = queryFileSize(context, source)
            if (declaredSize > MAX_BACKGROUND_BYTES) {
                throw IllegalArgumentException("文件过大，请选择 80 MB 以内的媒体")
            }

            val dir = File(context.filesDir, "backgrounds").apply { mkdirs() }
            val ext = extensionFor(mimeType, displayName, mediaType)
            val temp = File.createTempFile("background-", ".part", dir)
            var target: File? = null
            try {
                var copied = 0L
                cr.openInputStream(source)?.use { input ->
                    FileOutputStream(temp).use { output ->
                        val buf = ByteArray(64 * 1024)
                        var read: Int
                        while (input.read(buf).also { read = it } != -1) {
                            copied += read
                            if (copied > MAX_BACKGROUND_BYTES) {
                                throw IllegalArgumentException("文件过大，请选择 80 MB 以内的媒体")
                            }
                            output.write(buf, 0, read)
                        }
                    }
                } ?: throw IllegalStateException("无法读取所选文件")
                if (copied <= 0L) throw IllegalStateException("所选文件为空")

                target = File(dir, "background-${System.currentTimeMillis()}$ext")
                if (!temp.renameTo(target)) throw IllegalStateException("无法保存背景文件")
                dir.listFiles()?.forEach { f ->
                    if (f.absoluteFile != target.absoluteFile) f.delete()
                }
                ImportedBackground(mediaType, target.absolutePath, durationMs, displayName)
            } catch (e: Exception) {
                target?.delete()
                throw e
            } finally {
                if (temp.exists()) temp.delete()
            }
        }
    }

    suspend fun clearAppBackgroundFiles(context: Context) = withContext(Dispatchers.IO) {
        synchronized(backgroundLock) {
            File(context.filesDir, "backgrounds").listFiles()?.forEach { it.delete() }
        }
    }

    suspend fun importWidgetBackground(context: Context, source: Uri): Unit = withContext(Dispatchers.IO) {
        val appearance = NativeBridge.getWidgetAppearance(context)
        synchronized(widgetLock) {
            val cr = context.contentResolver
            val rotation = readExifRotationDegrees(context, source)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                ?: throw IllegalStateException("无法读取所选图片")
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            if (maxDim <= 0) throw IllegalArgumentException("图片格式无效")
            var sample = 1
            while (maxDim / sample > 640) sample *= 2
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = cr.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
                ?: throw IllegalStateException("图片解码失败")
            val upright = if (rotation != 0) {
                val m = Matrix().apply { postRotate(rotation.toFloat()) }
                val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true)
                if (rotated != decoded) decoded.recycle()
                rotated
            } else decoded

            try {
                val sourceFile = NativeBridge.widgetBgSourceFile(context)
                FileOutputStream(sourceFile).use { fos ->
                    upright.compress(Bitmap.CompressFormat.JPEG, 90, fos)
                }
            } finally {
                upright.recycle()
            }

            renderCroppedWidgetBackground(
                NativeBridge.widgetBgSourceFile(context),
                NativeBridge.widgetBgFile(context),
                appearance.scalePercent,
                appearance.offsetX,
                appearance.offsetY,
            )
        }
        NativeBridge.setWidgetBgEnabled(context, true)
    }

    suspend fun updateWidgetAppearance(
        context: Context,
        opacity: Int,
        scrimAlpha: Int,
        scale: Int,
        offsetX: Int,
        offsetY: Int,
    ) = withContext(Dispatchers.IO) {
        synchronized(widgetLock) {
            val src = NativeBridge.widgetBgSourceFile(context)
            if (src.exists()) {
                renderCroppedWidgetBackground(src, NativeBridge.widgetBgFile(context), scale, offsetX, offsetY)
            }
        }
        NativeBridge.setWidgetAppearance(context, opacity, scrimAlpha, scale, offsetX, offsetY)
    }

    suspend fun clearWidgetBackground(context: Context) = withContext(Dispatchers.IO) {
        synchronized(widgetLock) {
            NativeBridge.widgetBgFile(context).delete()
            NativeBridge.widgetBgSourceFile(context).delete()
            NativeBridge.widgetBgDraftFile(context).delete()
        }
        NativeBridge.setWidgetBgEnabled(context, false)
    }

    private fun renderCroppedWidgetBackground(
        sourceFile: File,
        outFile: File,
        scalePercent: Int,
        offsetX: Int,
        offsetY: Int,
    ) {
        val src = BitmapFactory.decodeFile(sourceFile.absolutePath) ?: return
        val outW = 480
        val outH = 280
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.RGB_565)
        try {
            val canvas = Canvas(out)
            val baseScale = maxOf(outW.toFloat() / src.width, outH.toFloat() / src.height)
            val userScale = (scalePercent / 100f).coerceIn(1.0f, 2.5f)
            val totalScale = baseScale * userScale
            val dx = (outW - src.width * totalScale) / 2f + (offsetX / 100f) * outW * 0.35f
            val dy = (outH - src.height * totalScale) / 2f + (offsetY / 100f) * outH * 0.35f
            val matrix = Matrix().apply {
                postScale(totalScale, totalScale)
                postTranslate(dx, dy)
            }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(src, matrix, paint)
            FileOutputStream(outFile).use { fos ->
                out.compress(Bitmap.CompressFormat.JPEG, 86, fos)
            }
        } finally {
            src.recycle()
            out.recycle()
        }
    }

    private fun readExifRotationDegrees(context: Context, uri: Uri): Int = try {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            when (ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } ?: 0
    } catch (_: Exception) {
        0
    }

    private fun queryFileSize(context: Context, uri: Uri): Long = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.SIZE)
            if (c.moveToFirst() && idx >= 0 && !c.isNull(idx)) c.getLong(idx) else -1L
        } ?: -1L
    } catch (_: Exception) {
        -1L
    }

    private fun queryDisplayName(context: Context, uri: Uri): String = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (c.moveToFirst() && idx >= 0 && !c.isNull(idx)) c.getString(idx)?.trim().orEmpty() else ""
        }?.ifEmpty { "自定义背景" } ?: "自定义背景"
    } catch (_: Exception) {
        "自定义背景"
    }

    private fun extensionFor(mimeType: String?, displayName: String, mediaType: String): String {
        if (!mimeType.isNullOrEmpty()) {
            MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType)?.takeIf { it.isNotEmpty() }?.let {
                return ".$it"
            }
        }
        val lower = displayName.lowercase(Locale.ROOT)
        val dot = lower.lastIndexOf('.')
        if (dot in 0 until lower.length - 1) {
            val ext = lower.substring(dot)
            if (ext.matches(Regex("""\.[a-z0-9]{1,5}"""))) return ext
        }
        return if (mediaType == "video") ".mp4" else ".jpg"
    }
}
