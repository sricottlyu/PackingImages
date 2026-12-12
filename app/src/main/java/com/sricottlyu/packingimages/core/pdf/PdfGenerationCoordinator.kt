package com.sricottlyu.packingimages.core.pdf

import com.sricottlyu.packingimages.core.storage.FilenameSanitizer
import com.sricottlyu.packingimages.model.EncodedPageJpeg
import com.sricottlyu.packingimages.model.GeneratedPdfResult
import com.sricottlyu.packingimages.model.GenerationProgress
import com.sricottlyu.packingimages.model.PageProcessingException
import com.sricottlyu.packingimages.model.QualityPreset
import com.sricottlyu.packingimages.model.SelectedPhotoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * 单页图像编码数据源接口（便于将 Android Bitmap 解码与纯 Kotlin 流水线解耦测试）。
 */
fun interface PageImageSource {
    suspend fun encodePage(item: SelectedPhotoItem, preset: QualityPreset): EncodedPageJpeg
}

/**
 * 多图流式打包为 PDF 的协调器。
 *
 * 保障：
 * 1. 同一时刻仅编码并写入单页 JPEG，峰值内存与总页数无关；
 * 2. 先写入 `.tmp` 临时文件，全部完成后再原子重命名/覆盖正式 `.pdf`；
 * 3. 若中途取消或某页读取失败，立即删除 `.tmp` 并保留此前任何已存在的会话 PDF 不受污染。
 */
class PdfGenerationCoordinator(
    private val pageImageSource: PageImageSource
) {

    suspend fun generate(
        outputDirectory: File,
        rawFilename: String,
        fallbackStem: String = FilenameSanitizer.buildFallbackStem(),
        items: List<SelectedPhotoItem>,
        preset: QualityPreset,
        overwriteSessionFile: File?,
        onProgress: (GenerationProgress) -> Unit
    ): GeneratedPdfResult {
        require(items.isNotEmpty()) { "至少需要选择 1 张照片" }

        if (!outputDirectory.exists()) {
            outputDirectory.mkdirs()
        }

        val sanitizedStem = FilenameSanitizer.sanitizeStem(rawFilename, fallbackStem)
        val targetFile = FilenameSanitizer.resolveOutputFile(
            directory = outputDirectory,
            sanitizedStem = sanitizedStem,
            overwriteSessionFile = overwriteSessionFile
        )
        // 采用固定短长度临时文件名，避免 80 字中文文件名附加后缀后超出 Android 文件系统 255 字节上限
        val tempFile = File(outputDirectory, ".packing_${UUID.randomUUID()}.tmp")

        try {
            FileOutputStream(tempFile).use { fos ->
                JpegPdfWriter(fos).use { writer ->
                    items.forEachIndexed { index, item ->
                        currentCoroutineContext().ensureActive()
                        val pageNumber = index + 1
                        val encoded = try {
                            pageImageSource.encodePage(item, preset)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (pe: PageProcessingException) {
                            throw pe
                        } catch (t: Throwable) {
                            throw PageProcessingException(
                                pageNumber = pageNumber,
                                message = "第 $pageNumber 页照片读取或编码失败：${t.message ?: "未知错误"}",
                                cause = t
                            )
                        }

                        currentCoroutineContext().ensureActive()
                        writer.addPage(
                            jpegBytes = encoded.jpegBytes,
                            imageWidthPx = encoded.widthPx,
                            imageHeightPx = encoded.heightPx
                        )
                        onProgress(GenerationProgress(currentPage = pageNumber, totalPages = items.size))
                    }
                    writer.finish()
                }
            }

            // 文件流彻底关闭后再执行原子替换（兼容 Windows 与 Android 文件系统句柄锁）
            Files.move(
                tempFile.toPath(),
                targetFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING
            )

            return GeneratedPdfResult(
                filePath = targetFile.absolutePath,
                fileName = targetFile.name,
                pageCount = items.size,
                sizeBytes = targetFile.length()
            )
        } catch (t: Throwable) {
            if (tempFile.exists()) {
                tempFile.delete()
            }
            throw t
        }
    }
}
