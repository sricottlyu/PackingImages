package com.sricottlyu.packingimages.core.storage

import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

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
     * 解析目标输出 PDF 文件：
     * - 若用户从结果页“返回修改”且未改名（目标路径与 overwriteSessionFile 一致），直接复用覆盖该文件；
     * - 若与其他已有历史缓存重名，自动递增追加 " (1)"、" (2)" 等后缀。
     */
    fun resolveOutputFile(
        directory: File,
        sanitizedStem: String,
        overwriteSessionFile: File?
    ): File {
        if (!directory.exists()) {
            directory.mkdirs()
        }

        val overwriteCanonical = overwriteSessionFile?.let { runCatching { it.canonicalPath }.getOrNull() }

        fun canUse(candidate: File): Boolean {
            if (!candidate.exists()) return true
            val candidateCanonical = runCatching { candidate.canonicalPath }.getOrNull()
            return overwriteCanonical != null && candidateCanonical == overwriteCanonical
        }

        val primary = File(directory, "$sanitizedStem.pdf")
        if (canUse(primary)) {
            return primary
        }

        var index = 1
        while (true) {
            val numbered = File(directory, "$sanitizedStem ($index).pdf")
            if (canUse(numbered)) {
                return numbered
            }
            index++
        }
    }
}
