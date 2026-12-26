package com.sricottlyu.packingimages.data

import android.app.Activity
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.sricottlyu.packingimages.core.storage.FilenameSanitizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * 系统级文件操作辅助：调起系统分享面板转发缓存 PDF、按需保存到 `Download/PackingImages/`、文件体积格式化。
 */
object PdfSystemActions {

    const val DOWNLOAD_SUBFOLDER = "PackingImages"

    /**
     * 尽力为选入的照片 URI 申请持久化读取权限（在支持持久化授权的选择器上可在后台回收后继续有效；不支持时安全静默跳过）。
     */
    fun tryPersistPhotoReadPermissions(context: Context, uris: List<Uri>) {
        val resolver = context.contentResolver
        for (uri in uris) {
            runCatching {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    /**
     * 调用安卓原生系统分享面板（支持转发到微信、QQ、蓝牙、互传等应用）。
     */
    fun sharePdf(context: Context, pdfFile: File): Result<Unit> = runCatching {
        if (!pdfFile.exists() || !pdfFile.isFile) {
            throw IOException("缓存文件不存在或已被清理")
        }

        val authority = "${context.packageName}.fileprovider"
        val contentUri = FileProvider.getUriForFile(context, authority, pdfFile)

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, contentUri)
            putExtra(Intent.EXTRA_SUBJECT, pdfFile.name)
            // 设置 ClipData 以确保 FLAG_GRANT_READ_URI_PERMISSION 在 Android 10~15 的 createChooser 中可靠传递给微信/QQ
            clipData = ClipData.newRawUri(pdfFile.name, contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val chooserIntent = Intent.createChooser(sendIntent, "转发 PDF").apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(chooserIntent)
    }

    /**
     * 将缓存中的 PDF 保存到手机公共 `Download/PackingImages/` 目录。
     *
     * @return 保存成功后的展示路径，例如 `Download/PackingImages/微积分作业.pdf`
     */
    suspend fun savePdfToDownloads(context: Context, pdfFile: File): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                if (!pdfFile.exists() || !pdfFile.isFile) {
                    throw IOException("缓存文件不存在或已被清理")
                }

                val displayPath = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    saveViaMediaStore(context, pdfFile)
                } else {
                    saveViaLegacyPublicDownloads(context, pdfFile)
                }
                Result.success(displayPath)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private fun saveViaMediaStore(context: Context, pdfFile: File): String {
        val resolver = context.contentResolver
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/$DOWNLOAD_SUBFOLDER"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, pdfFile.name)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("无法在系统下载目录创建文件记录")

        return try {
            resolver.openOutputStream(itemUri)?.use { out ->
                pdfFile.inputStream().use { input ->
                    input.copyTo(out)
                }
            } ?: throw IOException("无法打开下载目录写入流")

            val completeValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(itemUri, completeValues, null, null)

            // 读取系统最终分配的文件名（若同名冲突系统可能自动添加序号）
            val actualName = resolver.query(
                itemUri,
                arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            } ?: pdfFile.name

            "Download/$DOWNLOAD_SUBFOLDER/$actualName"
        } catch (t: Throwable) {
            runCatching { resolver.delete(itemUri, null, null) }
            throw t
        }
    }

    @Suppress("DEPRECATION")
    private fun saveViaLegacyPublicDownloads(context: Context, pdfFile: File): String {
        val downloadsRoot = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val targetDir = File(downloadsRoot, DOWNLOAD_SUBFOLDER)
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            throw IOException("无法创建 Download/$DOWNLOAD_SUBFOLDER 目录")
        }

        val stem = FilenameSanitizer.sanitizeStem(pdfFile.name, FilenameSanitizer.buildFallbackStem())
        val targetFile = FilenameSanitizer.resolveOutputFile(
            directory = targetDir,
            sanitizedStem = stem,
            overwriteSessionFile = null
        )

        pdfFile.inputStream().use { input ->
            targetFile.outputStream().use { out ->
                input.copyTo(out)
            }
        }

        MediaScannerConnection.scanFile(
            context.applicationContext,
            arrayOf(targetFile.absolutePath),
            arrayOf("application/pdf"),
            null
        )

        return "Download/$DOWNLOAD_SUBFOLDER/${targetFile.name}"
    }

    /**
     * 将字节数格式化为易读的文件体积字符串（如 `640 KB`、`2.15 MB`）。
     */
    fun formatFileSize(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.2f MB", mb)
    }
}
