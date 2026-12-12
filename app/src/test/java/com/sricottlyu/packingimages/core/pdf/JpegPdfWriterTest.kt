package com.sricottlyu.packingimages.core.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale

class JpegPdfWriterTest {

    private fun fakeJpegBytes(seed: Int, length: Int): ByteArray {
        val bytes = ByteArray(length)
        bytes[0] = 0xFF.toByte()
        bytes[1] = 0xD8.toByte()
        for (i in 2 until length - 2) {
            bytes[i] = ((seed + i) and 0xFF).toByte()
        }
        bytes[length - 2] = 0xFF.toByte()
        bytes[length - 1] = 0xD9.toByte()
        return bytes
    }

    private fun indexOfSubArray(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    @Test
    fun writesValidMultiPagePdfWithExactXrefOffsetsAndEmbeddedJpegBytes() {
        val jpeg1 = fakeJpegBytes(seed = 17, length = 128)
        val jpeg2 = fakeJpegBytes(seed = 93, length = 211)
        val out = ByteArrayOutputStream()

        JpegPdfWriter(out).use { writer ->
            writer.addPage(jpegBytes = jpeg1, imageWidthPx = 1500, imageHeightPx = 2000)
            writer.addPage(jpegBytes = jpeg2, imageWidthPx = 2000, imageHeightPx = 1500)
            writer.finish()
        }

        val pdfBytes = out.toByteArray()
        val latin1 = String(pdfBytes, StandardCharsets.ISO_8859_1)

        // 1. 验证 PDF 1.4 头部与二进制标记注释
        assertTrue(latin1.startsWith("%PDF-1.4\n%"))
        assertTrue((pdfBytes[10].toInt() and 0xFF) >= 128)
        assertTrue(latin1.trimEnd().endsWith("%%EOF"))

        // 2. 验证两页不同的 A4 MediaBox（竖版与横版）及页数
        assertTrue(latin1.contains("/Count 2"))
        assertTrue(latin1.contains("/MediaBox [0 0 595.28 841.89]"))
        assertTrue(latin1.contains("/MediaBox [0 0 841.89 595.28]"))

        // 3. 验证原始 JPEG 字节流通过 /DCTDecode 原封不动嵌入
        assertTrue(latin1.contains("/Filter /DCTDecode"))
        assertTrue(indexOfSubArray(pdfBytes, jpeg1) > 0)
        assertTrue(indexOfSubArray(pdfBytes, jpeg2) > 0)

        // 4. 精确校验 startxref 与每一个 xref 对象的字节偏移量及 20 字节定长规范
        val startXrefMatch = Regex("""startxref\n(\d+)\n%%EOF""").find(latin1)
        requireNotNull(startXrefMatch) { "未找到 startxref 标记" }
        val xrefOffset = startXrefMatch.groupValues[1].toInt()
        assertEquals("xref\n", latin1.substring(xrefOffset, xrefOffset + 5))

        val xrefTail = latin1.substring(xrefOffset)
        val headerMatch = Regex("""xref\n0 (\d+)\n""").find(xrefTail)
        requireNotNull(headerMatch) { "未找到 xref 头部计数" }
        val totalObjects = headerMatch.groupValues[1].toInt()
        val entriesStart = xrefOffset + headerMatch.range.last + 1

        // 第 0 号空闲条目必须是 20 字节
        val freeEntry = latin1.substring(entriesStart, entriesStart + 20)
        assertEquals("0000000000 65535 f \n", freeEntry)

        for (objId in 1 until totalObjects) {
            val entryPos = entriesStart + objId * 20
            val entry = latin1.substring(entryPos, entryPos + 20)
            assertEquals(20, entry.toByteArray(StandardCharsets.ISO_8859_1).size)
            assertTrue("xref 条目格式非法: $entry", Regex("""^\d{10} 00000 n \n$""").matches(entry))

            val objOffset = entry.substring(0, 10).toInt()
            val expectedObjHeader = "$objId 0 obj\n"
            val actualObjHeader = latin1.substring(objOffset, objOffset + expectedObjHeader.length)
            assertEquals("对象 $objId 的字节偏移不准确", expectedObjHeader, actualObjHeader)
        }
    }

    @Test
    fun writesAsciiDotDecimalsUnderCommaLocale() {
        val previous = Locale.getDefault()
        Locale.setDefault(Locale.FRANCE)
        try {
            val out = ByteArrayOutputStream()
            JpegPdfWriter(out).use { writer ->
                writer.addPage(
                    jpegBytes = fakeJpegBytes(seed = 5, length = 64),
                    imageWidthPx = 1500,
                    imageHeightPx = 2000
                )
                writer.finish()
            }
            val latin1 = String(out.toByteArray(), StandardCharsets.ISO_8859_1)
            assertTrue(latin1.contains("/MediaBox [0 0 595.28 841.89]"))
            assertFalse(latin1.contains("595,28"))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test(expected = IllegalStateException::class)
    fun rejectsFinishWhenZeroPagesAdded() {
        val out = ByteArrayOutputStream()
        JpegPdfWriter(out).use { writer ->
            writer.finish()
        }
    }
}
