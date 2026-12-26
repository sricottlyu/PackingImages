package com.sricottlyu.packingimages.core.storage

import java.io.File

/**
 * 将缓存 PDF 导出至公共 Download 目录的抽象接口（便于在 JVM 单元测试中验证保存状态流转）。
 */
fun interface PdfDownloadsExporter {
    suspend fun saveToDownloads(pdfFile: File): Result<String>
}
