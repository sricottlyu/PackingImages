package com.sricottlyu.packingimages.core.pdf

import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * 纯 Kotlin 流式 JPEG 直嵌 PDF 1.4 封装器。
 *
 * 特点：
 * - 零第三方库依赖，直接将标准 8-bit RGB JPEG 字节流通过 /DCTDecode 写入 PDF 页面；
 * - 逐页流式输出，内存中无需驻留已写入页的图像字节，避免多页高清照片引发内存溢出；
 * - 通过精确字节计数维护 20 字节定长 xref 交叉引用表，保证主流 PDF 阅读器完全兼容。
 */
class JpegPdfWriter(rawOutput: OutputStream) : Closeable {

    private class CountingOutputStream(private val delegate: OutputStream) : OutputStream() {
        var bytesWritten: Long = 0L
            private set

        override fun write(b: Int) {
            delegate.write(b)
            bytesWritten += 1L
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            delegate.write(b, off, len)
            bytesWritten += len.toLong()
        }

        override fun flush() {
            delegate.flush()
        }

        override fun close() {
            delegate.close()
        }
    }

    private val out = CountingOutputStream(BufferedOutputStream(rawOutput))
    private val objectOffsets = mutableMapOf<Int, Long>()
    private val pageObjectIds = mutableListOf<Int>()

    // 预留 1 号对象给 Catalog，2 号对象给 Pages 根节点，从 3 号开始分配页面子对象
    private var nextObjectId = 3
    private var headerWritten = false
    private var finished = false

    private fun ensureHeaderWritten() {
        if (!headerWritten) {
            writeAscii("%PDF-1.4\n%")
            // PDF 规范建议在首行后写入至少 4 个高位 >= 128 的二进制字节，提示传输工具按二进制处理
            out.write(byteArrayOf(0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte()))
            writeAscii("\n")
            headerWritten = true
        }
    }

    private fun writeAscii(text: String) {
        val bytes = text.toByteArray(StandardCharsets.US_ASCII)
        out.write(bytes, 0, bytes.size)
    }

    private fun formatPt(value: Float): String {
        return String.format(Locale.US, "%.2f", value)
    }

    /**
     * 向 PDF 流式追加一页照片。
     *
     * @param jpegBytes 标准 8-bit RGB 基线 JPEG 字节数组
     * @param imageWidthPx 旋转摆正后的图片像素宽度
     * @param imageHeightPx 旋转摆正后的图片像素高度
     */
    fun addPage(jpegBytes: ByteArray, imageWidthPx: Int, imageHeightPx: Int) {
        check(!finished) { "PDF 已完成封尾，不能继续添加页面" }
        require(jpegBytes.isNotEmpty()) { "JPEG 字节流不能为空" }

        ensureHeaderWritten()
        val placement = A4LayoutCalculator.calculate(imageWidthPx, imageHeightPx)

        val imageObjId = nextObjectId++
        val contentObjId = nextObjectId++
        val pageObjId = nextObjectId++

        // 1. 写入图像 XObject（直接包裹原始 JPEG 字节流）
        objectOffsets[imageObjId] = out.bytesWritten
        writeAscii(
            "$imageObjId 0 obj\n" +
                "<< /Type /XObject /Subtype /Image " +
                "/Width $imageWidthPx /Height $imageHeightPx " +
                "/ColorSpace /DeviceRGB /BitsPerComponent 8 " +
                "/Filter /DCTDecode /Length ${jpegBytes.size} >>\n" +
                "stream\n"
        )
        out.write(jpegBytes, 0, jpegBytes.size)
        writeAscii("\nendstream\nendobj\n")

        // 2. 写入页面绘制指令流（PDF 默认单位图像尺寸为 1x1，通过 cm 变换矩阵缩放平移至居中位置）
        val contentCommands = buildString {
            append("q\n")
            append(formatPt(placement.drawWidthPt)).append(' ')
            append("0 0 ")
            append(formatPt(placement.drawHeightPt)).append(' ')
            append(formatPt(placement.offsetXPt)).append(' ')
            append(formatPt(placement.offsetYPt)).append(" cm\n")
            append("/Im1 Do\n")
            append("Q\n")
        }
        val contentBytes = contentCommands.toByteArray(StandardCharsets.US_ASCII)

        objectOffsets[contentObjId] = out.bytesWritten
        writeAscii("$contentObjId 0 obj\n<< /Length ${contentBytes.size} >>\nstream\n")
        out.write(contentBytes, 0, contentBytes.size)
        writeAscii("\nendstream\nendobj\n")

        // 3. 写入单页 Page 对象
        objectOffsets[pageObjId] = out.bytesWritten
        writeAscii(
            "$pageObjId 0 obj\n" +
                "<< /Type /Page /Parent 2 0 R " +
                "/MediaBox [0 0 ${formatPt(placement.pageWidthPt)} ${formatPt(placement.pageHeightPt)}] " +
                "/Resources << /XObject << /Im1 $imageObjId 0 R >> >> " +
                "/Contents $contentObjId 0 R >>\n" +
                "endobj\n"
        )
        pageObjectIds.add(pageObjId)
    }

    /**
     * 写入页面树、Catalog 根节点与 xref 交叉引用表，完成合法 PDF 输出。
     */
    fun finish() {
        check(!finished) { "finish() 不能重复调用" }
        check(pageObjectIds.isNotEmpty()) { "至少需要添加 1 页才能生成 PDF" }

        // 写入 2 号 Pages 树对象
        val kidsRefs = pageObjectIds.joinToString(separator = " ") { "$it 0 R" }
        objectOffsets[2] = out.bytesWritten
        writeAscii(
            "2 0 obj\n" +
                "<< /Type /Pages /Kids [$kidsRefs] /Count ${pageObjectIds.size} >>\n" +
                "endobj\n"
        )

        // 写入 1 号 Catalog 对象
        objectOffsets[1] = out.bytesWritten
        writeAscii(
            "1 0 obj\n" +
                "<< /Type /Catalog /Pages 2 0 R >>\n" +
                "endobj\n"
        )

        // 写入严格符合 PDF 1.4 20 字节定长规范的 xref 表
        val xrefStartOffset = out.bytesWritten
        val totalObjects = nextObjectId
        writeAscii("xref\n0 $totalObjects\n")
        writeAscii("0000000000 65535 f \n")
        for (objId in 1 until totalObjects) {
            val offset = objectOffsets[objId]
                ?: error("缺少对象 $objId 的字节偏移记录")
            writeAscii(String.format(Locale.US, "%010d 00000 n \n", offset))
        }

        writeAscii(
            "trailer\n" +
                "<< /Size $totalObjects /Root 1 0 R >>\n" +
                "startxref\n" +
                "$xrefStartOffset\n" +
                "%%EOF\n"
        )
        out.flush()
        finished = true
    }

    override fun close() {
        out.close()
    }
}
