package com.sricottlyu.packingimages.core.pdf

import com.sricottlyu.packingimages.model.EncodedPageJpeg
import com.sricottlyu.packingimages.model.GenerationProgress
import com.sricottlyu.packingimages.model.PageProcessingException
import com.sricottlyu.packingimages.model.QualityPreset
import com.sricottlyu.packingimages.model.SelectedPhotoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.StandardCharsets

class PdfGenerationCoordinatorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sampleJpeg(seed: Int): ByteArray =
        byteArrayOf(0xFF.toByte(), 0xD8.toByte(), seed.toByte(), 0xFF.toByte(), 0xD9.toByte())

    @Test
    fun streamsPagesReportsProgressAndAtomicallyCreatesPdf() = runTest {
        val pdfDir = tempFolder.newFolder("pdfs")
        val items = listOf(
            SelectedPhotoItem(id = "1", uriString = "content://img/1", rotationDegrees = 0),
            SelectedPhotoItem(id = "2", uriString = "content://img/2", rotationDegrees = 90),
            SelectedPhotoItem(id = "3", uriString = "content://img/3", rotationDegrees = 0)
        )
        val progressList = mutableListOf<GenerationProgress>()
        val coordinator = PdfGenerationCoordinator { item, _ ->
            if (item.rotationDegrees == 90) {
                EncodedPageJpeg(sampleJpeg(2), widthPx = 2000, heightPx = 1500)
            } else {
                EncodedPageJpeg(sampleJpeg(1), widthPx = 1500, heightPx = 2000)
            }
        }

        val result = coordinator.generate(
            outputDirectory = pdfDir,
            rawFilename = "数分第4次作业",
            fallbackStem = "Packing_Default",
            items = items,
            preset = QualityPreset.STANDARD,
            overwriteSessionFile = null,
            onProgress = { progressList.add(it) }
        )

        assertEquals("数分第4次作业.pdf", result.fileName)
        assertEquals(3, result.pageCount)
        assertEquals(
            listOf(
                GenerationProgress(1, 3),
                GenerationProgress(2, 3),
                GenerationProgress(3, 3)
            ),
            progressList
        )
        val outFile = java.io.File(result.filePath)
        assertTrue(outFile.exists())
        val content = String(outFile.readBytes(), StandardCharsets.ISO_8859_1)
        assertTrue(content.startsWith("%PDF-1.4"))
        assertTrue(content.contains("/Count 3"))
        assertTrue(pdfDir.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test
    fun cleansUpTempFileOnFailureAndPreservesPreviousPdf() = runTest {
        val pdfDir = tempFolder.newFolder("pdfs")
        val firstCoordinator = PdfGenerationCoordinator { _, _ ->
            EncodedPageJpeg(sampleJpeg(7), widthPx = 1200, heightPx = 1600)
        }
        val firstResult = firstCoordinator.generate(
            outputDirectory = pdfDir,
            rawFilename = "实验报告",
            fallbackStem = "Packing_Default",
            items = listOf(SelectedPhotoItem("1", "content://img/1", 0)),
            preset = QualityPreset.STANDARD,
            overwriteSessionFile = null,
            onProgress = {}
        )
        val existingFile = java.io.File(firstResult.filePath)
        val originalBytes = existingFile.readBytes()

        // 第二次覆盖生成在第 2 页失败：不得损坏原有的 实验报告.pdf，且不得遗留 .tmp 文件
        val failingCoordinator = PdfGenerationCoordinator { item, _ ->
            if (item.id == "bad") {
                throw PageProcessingException(pageNumber = 2, message = "第 2 页图片已损坏")
            }
            EncodedPageJpeg(sampleJpeg(9), widthPx = 1200, heightPx = 1600)
        }

        try {
            failingCoordinator.generate(
                outputDirectory = pdfDir,
                rawFilename = "实验报告",
                fallbackStem = "Packing_Default",
                items = listOf(
                    SelectedPhotoItem("1", "content://img/1", 0),
                    SelectedPhotoItem("bad", "content://img/2", 0)
                ),
                preset = QualityPreset.STANDARD,
                overwriteSessionFile = existingFile,
                onProgress = {}
            )
            fail("预期应抛出 PageProcessingException")
        } catch (expected: PageProcessingException) {
            assertEquals(2, expected.pageNumber)
        }

        assertTrue(existingFile.exists())
        assertArrayEquals(originalBytes, existingFile.readBytes())
        assertTrue(pdfDir.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test
    fun keepsTempFilenameUnderAndroid255Utf8ByteLimitFor80CharChineseStem() = runTest {
        val pdfDir = tempFolder.newFolder("pdfs_long_cjk")
        val maxChineseStem = "测".repeat(80)
        var observedMaxTmpUtf8Bytes = 0

        val coordinator = PdfGenerationCoordinator { _, _ ->
            val tmpFiles = pdfDir.listFiles()!!.filter { it.name.endsWith(".tmp") }
            assertEquals(1, tmpFiles.size)
            observedMaxTmpUtf8Bytes = tmpFiles.first().name.toByteArray(StandardCharsets.UTF_8).size
            EncodedPageJpeg(sampleJpeg(3), widthPx = 1200, heightPx = 1600)
        }

        val result = coordinator.generate(
            outputDirectory = pdfDir,
            rawFilename = maxChineseStem,
            fallbackStem = "Packing_Default",
            items = listOf(SelectedPhotoItem("1", "content://img/1", 0)),
            preset = QualityPreset.STANDARD,
            overwriteSessionFile = null,
            onProgress = {}
        )

        assertTrue("临时文件名 UTF-8 字节数超限: $observedMaxTmpUtf8Bytes", observedMaxTmpUtf8Bytes in 1..255)
        assertTrue(File(result.filePath).exists())
    }

    @Test
    fun generatesImmutableUniquePathOnOverwriteSoOldUriNeverPointsToNewContent() = runTest {
        val pdfDir = tempFolder.newFolder("pdfs_immutable")
        val coordinator = PdfGenerationCoordinator { _, _ ->
            EncodedPageJpeg(sampleJpeg(5), widthPx = 1200, heightPx = 1600)
        }

        val first = coordinator.generate(
            outputDirectory = pdfDir,
            rawFilename = "高数作业",
            fallbackStem = "Packing_Default",
            items = listOf(SelectedPhotoItem("1", "content://img/1", 0)),
            preset = QualityPreset.STANDARD,
            overwriteSessionFile = null,
            onProgress = {}
        )
        val firstFile = File(first.filePath)
        assertTrue(firstFile.exists())
        assertEquals("高数作业.pdf", firstFile.name)

        // 同会话返回修改后以同名重新生成：展示文件名保持“高数作业.pdf”，但物理路径必须是全新的不可变版本路径
        val second = coordinator.generate(
            outputDirectory = pdfDir,
            rawFilename = "高数作业",
            fallbackStem = "Packing_Default",
            items = listOf(
                SelectedPhotoItem("1", "content://img/1", 0),
                SelectedPhotoItem("2", "content://img/2", 0)
            ),
            preset = QualityPreset.STANDARD,
            overwriteSessionFile = firstFile,
            onProgress = {}
        )
        val secondFile = File(second.filePath)
        assertEquals("高数作业.pdf", secondFile.name)
        assertNotEquals(
            "覆盖生成必须使用全新的不可变路径，避免旧分享 URI 读到新版内容",
            firstFile.absolutePath,
            secondFile.absolutePath
        )
        assertFalse("旧版本草稿文件应在替换提交后被清理", firstFile.exists())
        assertFalse("旧版本的空目录应被一并清理", firstFile.parentFile!!.exists())
        assertTrue(secondFile.exists())
        val secondContent = String(secondFile.readBytes(), StandardCharsets.ISO_8859_1)
        assertTrue(secondContent.contains("/Count 2"))
    }

    @Test
    fun doesNotOverwritePreviousPdfWhenCancelledAfterLastPageBeforeCommit() = runTest {
        val pdfDir = tempFolder.newFolder("pdfs_cancel_last_page")
        val baseCoordinator = PdfGenerationCoordinator { _, _ ->
            EncodedPageJpeg(sampleJpeg(1), widthPx = 1200, heightPx = 1600)
        }
        val first = baseCoordinator.generate(
            outputDirectory = pdfDir,
            rawFilename = "线代作业",
            fallbackStem = "Packing_Default",
            items = listOf(SelectedPhotoItem("1", "content://img/1", 0)),
            preset = QualityPreset.STANDARD,
            overwriteSessionFile = null,
            onProgress = {}
        )
        val existingFile = File(first.filePath)
        val originalBytes = existingFile.readBytes()

        var caughtCancellation = false
        var committedCallbackCalled = false
        val lastPageCoordinator = PdfGenerationCoordinator { _, _ ->
            EncodedPageJpeg(sampleJpeg(2), widthPx = 1200, heightPx = 1600)
        }

        val job = launch {
            try {
                val jobContext = currentCoroutineContext()
                lastPageCoordinator.generate(
                    outputDirectory = pdfDir,
                    rawFilename = "线代作业",
                    fallbackStem = "Packing_Default",
                    items = listOf(
                        SelectedPhotoItem("1", "content://img/1", 0),
                        SelectedPhotoItem("last", "content://img/2", 0)
                    ),
                    preset = QualityPreset.STANDARD,
                    overwriteSessionFile = existingFile,
                    onProgress = { progress ->
                        // 精确复现最后一页 addPage 与 onProgress 刚完成、尚未 finish/move 提交时点击取消的竞态
                        if (progress.currentPage == progress.totalPages) {
                            jobContext.cancel()
                        }
                    },
                    onCommitted = { committedCallbackCalled = true }
                )
                fail("预期应抛出 CancellationException")
            } catch (_: CancellationException) {
                caughtCancellation = true
            }
        }
        job.join()

        assertTrue("预期子任务应捕获 CancellationException", caughtCancellation)
        assertFalse("未到达原子提交点时不应触发 onCommitted", committedCallbackCalled)
        assertTrue("取消后上一版 PDF 必须保持完好", existingFile.exists())
        assertArrayEquals(originalBytes, existingFile.readBytes())
        assertTrue(pdfDir.walkTopDown().none { it.isFile && it.name.endsWith(".tmp") })
        assertEquals(
            "不应留下任何新建的空版本目录",
            setOf(existingFile.parentFile!!.canonicalPath),
            pdfDir.listFiles()!!.filter { it.isDirectory }.map { it.canonicalPath }.toSet()
        )
    }
}
