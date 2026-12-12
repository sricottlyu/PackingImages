package com.sricottlyu.packingimages.core.storage

import com.sricottlyu.packingimages.model.CachedPdfItem
import java.io.File

/**
 * 应用私有缓存目录（`cacheDir/pdfs/`）管理仓库。
 *
 * 负责列出暂存的 PDF、统计体积、按勾选或全选删除，以及执行 7 天过期缓存与孤立临时文件清理。
 */
class CacheRepository(
    val pdfDirectory: File,
    private val clockMillis: () -> Long = { System.currentTimeMillis() }
) {

    companion object {
        const val ONE_HOUR_MILLIS = 60L * 60L * 1000L
        const val SEVEN_DAYS_MILLIS = 7L * 24L * 60L * 60L * 1000L
    }

    init {
        if (!pdfDirectory.exists()) {
            pdfDirectory.mkdirs()
        }
    }

    /**
     * 按生成/修改时间从新到旧返回所有已完成的 `.pdf` 缓存（自动过滤未完成的 `.tmp` 文件）。
     */
    fun listCachedPdfs(): List<CachedPdfItem> {
        val files = pdfDirectory.listFiles() ?: return emptyList()
        return files
            .filter { it.isFile && it.name.endsWith(".pdf", ignoreCase = true) }
            .sortedWith(
                compareByDescending<File> { it.lastModified() }
                    .thenByDescending { it.name }
            )
            .map { file ->
                CachedPdfItem(
                    path = file.absolutePath,
                    name = file.name,
                    sizeBytes = file.length(),
                    lastModifiedMillis = file.lastModified()
                )
            }
    }

    fun totalSizeBytes(): Long = listCachedPdfs().sumOf { it.sizeBytes }

    /**
     * 删除指定路径集合对应的缓存文件（校验文件位于当前缓存目录内以策安全）。
     */
    fun deleteFiles(paths: Set<String>): Int {
        if (paths.isEmpty()) return 0
        val baseCanonical = runCatching { pdfDirectory.canonicalPath }.getOrNull() ?: return 0
        var deletedCount = 0
        for (rawPath in paths) {
            val file = File(rawPath)
            val fileCanonical = runCatching { file.canonicalPath }.getOrNull() ?: continue
            if (fileCanonical.startsWith(baseCanonical) && file.isFile && file.delete()) {
                deletedCount++
            }
        }
        return deletedCount
    }

    /**
     * 清空缓存目录中的所有 PDF 与临时文件。
     */
    fun clearAll(): Int {
        val files = pdfDirectory.listFiles() ?: return 0
        var deletedCount = 0
        for (file in files) {
            if (file.isFile && file.delete()) {
                deletedCount++
            }
        }
        return deletedCount
    }

    /**
     * 启动时后台自动清理：
     * 1. 始终清理超过 1 小时的孤立 `.tmp` 临时文件；
     * 2. 当 `autoClean7Days == true` 时，清理超过 7 天的历史 `.pdf` 文件。
     */
    fun cleanExpired(autoClean7Days: Boolean): Int {
        val files = pdfDirectory.listFiles() ?: return 0
        val now = clockMillis()
        var deletedCount = 0

        for (file in files) {
            if (!file.isFile) continue
            val ageMillis = now - file.lastModified()
            val shouldDeleteTmp = file.name.endsWith(".tmp", ignoreCase = true) && ageMillis > ONE_HOUR_MILLIS
            val shouldDeletePdf = autoClean7Days &&
                file.name.endsWith(".pdf", ignoreCase = true) &&
                ageMillis > SEVEN_DAYS_MILLIS

            if ((shouldDeleteTmp || shouldDeletePdf) && file.delete()) {
                deletedCount++
            }
        }
        return deletedCount
    }
}
