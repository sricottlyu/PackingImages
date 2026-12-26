package com.sricottlyu.packingimages.core.storage

import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * PDF 文件名清洗与重名冲突解析工具。
 */
object FilenameSanitizer {

    const val MAX_STEM_LENGTH = 80
    private val ILLEGAL_CHARS_REGEX = Regex("""[/\\:*?"<>|\p{Cntrl}]""")
    private val DEFAULT_MINUTE_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd_HHmm")
    private val FALLBACK_SECOND_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")

    fun buildDefaultStem(now: LocalDateTime = LocalDateTime.now()): String =
        "Packing_${now.format(DEFAULT_MINUTE_FORMATTER)}"

    fun buildFallbackStem(now: LocalDateTime = LocalDateTime.now()): String =
        "Packing_${now.format(FALLBACK_SECOND_FORMATTER)}"

    /**
     * 将用户输入的文件名清洗为安全的不含 `.pdf` 后缀的主干名。
     */
    fun sanitizeStem(rawInput: String, fallbackStem: String): String {
        var working = rawInput.trim()

        // 剥离用户手动输入的一个或多个 .pdf 后缀（忽略大小写）
        while (working.endsWith(".pdf", ignoreCase = true)) {
            working = working.dropLast(4).trim()
        }

        working = working.replace(ILLEGAL_CHARS_REGEX, "_").trim()

        if (working.length > MAX_STEM_LENGTH) {
            working = working.take(MAX_STEM_LENGTH).trim()
        }

        // 防止空字符串或仅由句点构成的路径（"."、".."、"..."）
        if (working.isEmpty() || working.all { it == '.' }) {
            return fallbackStem
        }

        return working
    }

    /**
     * 在已有展示文件名集合中解析唯一的目标 `.pdf` 展示文件名（忽略大小写）：
     * - 若传入 `reusableFileName`（如结果页“返回修改”时原草稿名）且候选名与之匹配，则直接复用该名字；
     * - 若与其他已有文件重名，则自动递增追加 `" (1)"`、`" (2)"` 等后缀。
     */
    fun resolveDisplayFileName(
        sanitizedStem: String,
        existingFileNames: Set<String>,
        reusableFileName: String? = null
    ): String {
        val existingLower = existingFileNames.mapTo(mutableSetOf()) { it.lowercase(Locale.ROOT) }
        val reusableLower = reusableFileName?.lowercase(Locale.ROOT)

        fun canUse(candidate: String): Boolean {
            val lower = candidate.lowercase(Locale.ROOT)
            return lower !in existingLower || (reusableLower != null && lower == reusableLower)
        }

        val primary = "$sanitizedStem.pdf"
        if (canUse(primary)) {
            return primary
        }

        var index = 1
        while (true) {
            val numbered = "$sanitizedStem ($index).pdf"
            if (canUse(numbered)) {
                return numbered
            }
            index++
        }
    }

    /**
     * 在指定扁平目录中解析目标输出 PDF 文件（主要用于 Android 8~9 公共 Download 目录保存）。
     */
    fun resolveOutputFile(
        directory: File,
        sanitizedStem: String,
        overwriteSessionFile: File?
    ): File {
        if (!directory.exists()) {
            directory.mkdirs()
        }

        val existingNames = directory.listFiles()
            ?.filter { it.isFile }
            ?.mapTo(mutableSetOf()) { it.name }
            ?: emptySet()

        val overwriteCanonical = overwriteSessionFile?.let { runCatching { it.canonicalPath }.getOrNull() }
        val primaryCandidate = File(directory, "$sanitizedStem.pdf")
        val primaryCanonical = runCatching { primaryCandidate.canonicalPath }.getOrNull()
        val reusableName = if (
            overwriteSessionFile != null &&
            overwriteCanonical != null &&
            primaryCanonical == overwriteCanonical
        ) {
            overwriteSessionFile.name
        } else {
            null
        }

        val displayName = resolveDisplayFileName(
            sanitizedStem = sanitizedStem,
            existingFileNames = existingNames,
            reusableFileName = reusableName
        )
        return File(directory, displayName)
    }
}
