package com.sricottlyu.packingimages.core.pdf

import com.sricottlyu.packingimages.core.storage.CacheRepository
import com.sricottlyu.packingimages.core.storage.FilenameSanitizer
import com.sricottlyu.packingimages.model.EncodedPageJpeg
import com.sricottlyu.packingimages.model.GeneratedPdfResult
import com.sricottlyu.packingimages.model.GenerationProgress
import com.sricottlyu.packingimages.model.PageProcessingException
import com.sricottlyu.packingimages.model.QualityPreset
import com.sricottlyu.packingimages.model.SelectedPhotoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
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
 * 2. 每次生成都落盘到独立的不可变版本子目录 `pdfs/<uuid>/<displayName>.pdf`，
 *    从根源避免旧分享链接在同名重新生成后读到新版文件内容；
 * 3. 明确区分可取消写入阶段与 `NonCancellable` 原子提交阶段，确保取消时上一版完好无损，
 *    一旦越过提交点则通过 `onCommitted` 通知调用方与磁盘状态保持一致。
 */
open class PdfGenerationCoordinator(
    private val pageImageSource: PageImageSource
) {

    open suspend fun generate(
        outputDirectory: File,
        rawFilename: String,
        fallbackStem: String = FilenameSanitizer.buildFallbackStem(),
        items: List<SelectedPhotoItem>,
        preset: QualityPreset,
        overwriteSessionFile: File?,
        onProgress: (GenerationProgress) -> Unit,
        onCommitted: (GeneratedPdfResult) -> Unit = {}
    ): GeneratedPdfResult {
        require(items.isNotEmpty()) { "至少需要选择 1 张照片" }

        if (!outputDirectory.exists()) {
            outputDirectory.mkdirs()
        }

        val sanitizedStem = FilenameSanitizer.sanitizeStem(rawFilename, fallbackStem)
        val existingNames = CacheRepository.collectPdfFiles(outputDirectory)
            .mapTo(mutableSetOf()) { it.name }
        val targetFileName = FilenameSanitizer.resolveDisplayFileName(
            sanitizedStem = sanitizedStem,
            existingFileNames = existingNames,
            reusableFileName = overwriteSessionFile?.name
        )

        // 采用固定短长度临时文件名，避免 80 字中文文件名附加后缀后超出 Android 文件系统 255 字节上限
        val tempFile = File(outputDirectory, ".packing_${UUID.randomUUID()}.tmp")
        val versionDir = File(outputDirectory, UUID.randomUUID().toString())
        val targetFile = File(versionDir, targetFileName)

        try {
            // 第一阶段（可取消）：逐页编码并流式写入临时文件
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
                        currentCoroutineContext().ensureActive()
                    }
                    // 在写入交叉引用表封尾前再次校验取消状态
                    currentCoroutineContext().ensureActive()
                    writer.finish()
                }
            }

            // 提交闸门：文件流关闭后执行最后一次取消检查，越过此点即进入不可中断提交
            currentCoroutineContext().ensureActive()

            // 第二阶段（不可取消提交区）：原子移入新版本目录、清理旧会话草稿并回调通知提交结果
            return withContext(NonCancellable) {
                if (!versionDir.exists() && !versionDir.mkdirs()) {
                    throw IllegalStateException("无法创建缓存版本目录")
                }

                Files.move(
                    tempFile.toPath(),
                    targetFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )

                val shouldRemovePreviousSessionDraft = overwriteSessionFile != null &&
                    overwriteSessionFile.name.equals(targetFileName, ignoreCase = true) &&
                    runCatching {
                        overwriteSessionFile.canonicalPath != targetFile.canonicalPath
                    }.getOrDefault(true)
                if (shouldRemovePreviousSessionDraft) {
                    CacheRepository.deleteFileAndEmptyVersionDir(overwriteSessionFile!!, outputDirectory)
                }

                val result = GeneratedPdfResult(
                    filePath = targetFile.absolutePath,
                    fileName = targetFile.name,
                    pageCount = items.size,
                    sizeBytes = targetFile.length()
                )
                onCommitted(result)
                result
            }
        } catch (t: Throwable) {
            if (tempFile.exists()) {
                tempFile.delete()
            }
            if (versionDir.exists() && versionDir.listFiles().isNullOrEmpty()) {
                versionDir.delete()
            }
            throw t
        }
    }
}
