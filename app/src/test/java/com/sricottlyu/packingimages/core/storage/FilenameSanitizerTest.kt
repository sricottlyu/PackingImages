package com.sricottlyu.packingimages.core.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FilenameSanitizerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun stripsRepeatedPdfSuffixesAndTrimsWhitespace() {
        val cleaned = FilenameSanitizer.sanitizeStem(
            rawInput = "  微积分第4次作业.PDF.pdf  ",
            fallbackStem = "Packing_20261212_2350"
        )
        assertEquals("微积分第4次作业", cleaned)
    }

    @Test
    fun sanitizesDangerousAndDuplicateSuffixInputs() {
        val cleanedPathAttempt = FilenameSanitizer.sanitizeStem(
            rawInput = "../物理:实验1/报告*?\"<>|.pdf",
            fallbackStem = "Packing_Fallback"
        )
        assertFalse(cleanedPathAttempt.contains("/"))
        assertFalse(cleanedPathAttempt.contains("\\"))
        assertFalse(cleanedPathAttempt.contains(":"))
        assertFalse(cleanedPathAttempt.endsWith(".pdf", ignoreCase = true))

        assertEquals(
            "Packing_Fallback",
            FilenameSanitizer.sanitizeStem("   .pdf  ", "Packing_Fallback")
        )
        assertEquals(
            "Packing_Fallback",
            FilenameSanitizer.sanitizeStem("..", "Packing_Fallback")
        )
        assertEquals(
            "Packing_Fallback",
            FilenameSanitizer.sanitizeStem("...", "Packing_Fallback")
        )

        val veryLong = "A".repeat(120)
        assertEquals(80, FilenameSanitizer.sanitizeStem(veryLong, "Packing_Fallback").length)
    }

    @Test
    fun resolvesUniqueFileInCacheAndSupportsSessionOverwrite() {
        val dir = tempFolder.newFolder("pdfs")
        val first = FilenameSanitizer.resolveOutputFile(
            directory = dir,
            sanitizedStem = "高数作业",
            overwriteSessionFile = null
        )
        assertEquals(File(dir, "高数作业.pdf"), first)

        // 模拟磁盘上已存在旧文件
        first.writeBytes(byteArrayOf(1, 2, 3))

        // 非当前会话文件：自动递增 (1)
        val collided = FilenameSanitizer.resolveOutputFile(
            directory = dir,
            sanitizedStem = "高数作业",
            overwriteSessionFile = null
        )
        assertEquals(File(dir, "高数作业 (1).pdf"), collided)

        // 当前会话“返回修改”未改名：直接复用并覆盖原文件
        val overwritten = FilenameSanitizer.resolveOutputFile(
            directory = dir,
            sanitizedStem = "高数作业",
            overwriteSessionFile = first
        )
        assertEquals(first, overwritten)
    }

    @Test
    fun resolvesUniqueDisplayFileNameCaseInsensitivelyAndReusesSessionName() {
        val existing = setOf("高数作业.pdf", "Report.PDF", "Report (1).pdf")

        // 非复用同名：忽略大小写冲突并递增序号
        assertEquals(
            "高数作业 (1).pdf",
            FilenameSanitizer.resolveDisplayFileName(
                sanitizedStem = "高数作业",
                existingFileNames = existing,
                reusableFileName = null
            )
        )
        assertEquals(
            "report (2).pdf",
            FilenameSanitizer.resolveDisplayFileName(
                sanitizedStem = "report",
                existingFileNames = existing,
                reusableFileName = null
            )
        )

        // 当前会话复用同名（忽略大小写匹配）
        assertEquals(
            "Report.pdf",
            FilenameSanitizer.resolveDisplayFileName(
                sanitizedStem = "Report",
                existingFileNames = existing,
                reusableFileName = "report.PDF"
            )
        )
    }
}
