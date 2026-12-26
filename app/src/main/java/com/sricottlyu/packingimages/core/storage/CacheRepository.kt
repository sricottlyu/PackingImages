package com.sricottlyu.packingimages.core.storage

import com.sricottlyu.packingimages.model.CachedPdfItem
import java.io.File

/**
 * 应用私有缓存目录（`cacheDir/pdfs/`）管理仓库。
 *
 * 目录结构：
 * - 新版每次生成的 PDF 存放在独立的不可变版本子目录 `cacheDir/pdfs/<uuid>/<displayName>.pdf` 中，
 *   确保旧分享 URI 永远不会在同名重新生成后指向新版内容；
 * - 向下兼容早期版本直接落在 `cacheDir/pdfs/` 根目录下的扁平 PDF 缓存文件。
 */
class CacheRepository(
    val pdfDirectory: File,
    private val clockMillis: () -> Long = { System.currentTimeMillis() }
) {

    companion object {
        const val ONE_HOUR_MILLIS = 60L * 60L * 1000L
        const val SEVEN_DAYS_MILLIS = 7L * 24L * 60L * 60L * 1000L

        /**
         * 收集缓存根目录及一级版本子目录中的所有 `.pdf` 文件。
         */
        fun collectPdfFiles(cacheRoot: File): List<File> {
            val entries = cacheRoot.listFiles() ?: return emptyList()
            val result = mutableListOf<File>()
            for (entry in entries) {
                if (entry.isFile && entry.name.endsWith(".pdf", ignoreCase = true)) {
                    result.add(entry)
                } else if (entry.isDirectory) {
                    entry.listFiles()
                        ?.filter { it.isFile && it.name.endsWith(".pdf", ignoreCase = true) }
                        ?.let { result.addAll(it) }
                }
            }
            return result
        }

        /**
         * 安全删除位于 `cacheRoot` 内的指定文件；若其父目录是 `cacheRoot` 的直接子目录且已为空，一并移除该空目录。
         */
        fun deleteFileAndEmptyVersionDir(file: File, cacheRoot: File): Boolean {
            val baseCanonical = runCatching { cacheRoot.canonicalPath }.getOrNull() ?: return false
            val fileCanonical = runCatching { file.canonicalPath }.getOrNull() ?: return false
            val requiredPrefix = baseCanonical.trimEnd(File.separatorChar) + File.separator
            if (!fileCanonical.startsWith(requiredPrefix) || !file.isFile) {
                return false
            }

            val parent = file.parentFile
            val deleted = file.delete()
            if (deleted && parent != null) {
                cleanupIfEmptyVersionDir(parent, baseCanonical)
            }
            return deleted
        }

        private fun cleanupIfEmptyVersionDir(dir: File, baseCanonical: String) {
            val dirCanonical = runCatching { dir.canonicalPath }.getOrNull() ?: return
            val parentCanonical = runCatching { dir.parentFile?.canonicalPath }.getOrNull() ?: return
            if (parentCanonical == baseCanonical && dirCanonical != baseCanonical) {
                val children = dir.listFiles()
                if (children != null && children.isEmpty()) {
                    dir.delete()
                }
            }
        }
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
        return collectPdfFiles(pdfDirectory)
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

    fun listCachedFileNames(): Set<String> =
        collectPdfFiles(pdfDirectory).mapTo(mutableSetOf()) { it.name }

    fun totalSizeBytes(): Long = listCachedPdfs().sumOf { it.sizeBytes }

    /**
     * 删除指定路径集合对应的缓存文件（严格校验文件位于当前缓存目录内部，并回收空版本子目录）。
     */
    fun deleteFiles(paths: Set<String>): Int {
        if (paths.isEmpty()) return 0
        var deletedCount = 0
        for (rawPath in paths) {
            if (deleteFileAndEmptyVersionDir(File(rawPath), pdfDirectory)) {
                deletedCount++
            }
        }
        return deletedCount
    }

    /**
     * 清空缓存目录中的所有 PDF、临时文件及版本子目录（保留根目录本身）。
     */
    fun clearAll(): Int {
        val entries = pdfDirectory.listFiles() ?: return 0
        var deletedCount = 0
        for (entry in entries) {
            if (entry.isFile && entry.delete()) {
                deletedCount++
            } else if (entry.isDirectory) {
                val children = entry.listFiles().orEmpty()
                for (child in children) {
                    if (child.isFile && child.delete()) {
                        deletedCount++
                    }
                }
                entry.delete()
            }
        }
        return deletedCount
    }

    /**
     * 启动时后台自动清理：
     * 1. 始终清理超过 1 小时的孤立 `.tmp` 临时文件；
     * 2. 当 `autoClean7Days == true` 时，清理超过 7 天的历史 `.pdf` 文件；
     * 3. 顺手移除已变空的版本子目录。
     */
    fun cleanExpired(autoClean7Days: Boolean): Int {
        val entries = pdfDirectory.listFiles() ?: return 0
        val baseCanonical = runCatching { pdfDirectory.canonicalPath }.getOrNull() ?: return 0
        val now = clockMillis()
        var deletedCount = 0

        fun maybeDelete(file: File): Boolean {
            val ageMillis = now - file.lastModified()
            val shouldDeleteTmp = file.name.endsWith(".tmp", ignoreCase = true) && ageMillis > ONE_HOUR_MILLIS
            val shouldDeletePdf = autoClean7Days &&
                file.name.endsWith(".pdf", ignoreCase = true) &&
                ageMillis > SEVEN_DAYS_MILLIS
            return (shouldDeleteTmp || shouldDeletePdf) && file.delete()
        }

        for (entry in entries) {
            if (entry.isFile) {
                if (maybeDelete(entry)) {
                    deletedCount++
                }
            } else if (entry.isDirectory) {
                val children = entry.listFiles().orEmpty()
                for (child in children) {
                    if (child.isFile && maybeDelete(child)) {
                        deletedCount++
                    }
                }
                cleanupIfEmptyVersionDir(entry, baseCanonical)
            }
        }
        return deletedCount
    }
}
