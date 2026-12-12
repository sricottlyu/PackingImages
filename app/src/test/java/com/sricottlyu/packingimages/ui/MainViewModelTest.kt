package com.sricottlyu.packingimages.ui

import androidx.lifecycle.SavedStateHandle
import com.sricottlyu.packingimages.core.pdf.PdfGenerationCoordinator
import com.sricottlyu.packingimages.core.storage.CacheRepository
import com.sricottlyu.packingimages.data.AutoCleanPreferenceStore
import com.sricottlyu.packingimages.model.EncodedPageJpeg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = UnconfinedTestDispatcher()

    private class FakePrefStore(private var autoClean: Boolean = true) : AutoCleanPreferenceStore {
        override fun isAutoClean7DaysEnabled(): Boolean = autoClean
        override fun setAutoClean7DaysEnabled(enabled: Boolean) {
            autoClean = enabled
        }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(
        pdfDir: java.io.File = tempFolder.newFolder(),
        savedStateHandle: SavedStateHandle = SavedStateHandle()
    ): MainViewModel {
        val repo = CacheRepository(pdfDir)
        val coordinator = PdfGenerationCoordinator { _, _ ->
            EncodedPageJpeg(
                jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x11, 0xFF.toByte(), 0xD9.toByte()),
                widthPx = 1500,
                heightPx = 2000
            )
        }
        return MainViewModel(
            savedStateHandle = savedStateHandle,
            cacheRepository = repo,
            coordinator = coordinator,
            preferenceStore = FakePrefStore(true),
            ioDispatcher = testDispatcher
        )
    }

    @Test
    fun appendsPhotosPreservingOrderAndRotatesAndReorders() = runTest {
        val vm = createViewModel()
        vm.appendPhotoUris(listOf("content://img/1", "content://img/2", "content://img/3"))

        assertEquals(
            listOf("content://img/1", "content://img/2", "content://img/3"),
            vm.uiState.value.photos.map { it.uriString }
        )

        val secondId = vm.uiState.value.photos[1].id
        vm.rotatePhotoClockwise(secondId)
        assertEquals(90, vm.uiState.value.photos[1].rotationDegrees)

        val firstId = vm.uiState.value.photos[0].id
        vm.rotatePhotoCounterClockwise(firstId)
        assertEquals(270, vm.uiState.value.photos[0].rotationDegrees)

        // 将第 3 张（索引 2）拖拽移动到首位（索引 0）
        vm.movePhoto(fromIndex = 2, toIndex = 0)
        assertEquals(
            listOf("content://img/3", "content://img/1", "content://img/2"),
            vm.uiState.value.photos.map { it.uriString }
        )
    }

    @Test
    fun removesPhotoAndRestoresAtExactIndexAndRotationOnUndo() = runTest {
        val vm = createViewModel()
        vm.appendPhotoUris(listOf("content://img/1", "content://img/2", "content://img/3"))
        val secondId = vm.uiState.value.photos[1].id
        vm.rotatePhotoClockwise(secondId)

        vm.removePhoto(secondId)
        assertEquals(listOf("content://img/1", "content://img/3"), vm.uiState.value.photos.map { it.uriString })
        assertNotNull(vm.uiState.value.lastRemovedPhoto)

        vm.undoRemovePhoto()
        assertEquals(
            listOf("content://img/1", "content://img/2", "content://img/3"),
            vm.uiState.value.photos.map { it.uriString }
        )
        assertEquals(90, vm.uiState.value.photos[1].rotationDegrees)
    }

    @Test
    fun returnToEditOverwritesSameSessionPdfWhileNewTaskCreatesNumberedCopy() = runTest {
        val pdfDir = tempFolder.newFolder("pdfs")
        val vm = createViewModel(pdfDir = pdfDir)

        vm.appendPhotoUris(listOf("content://img/1", "content://img/2"))
        vm.updateFilenameInput("大物作业")
        vm.generatePdf()

        assertEquals(AppScreen.RESULT, vm.uiState.value.currentScreen)
        assertEquals("大物作业.pdf", vm.uiState.value.activeResult?.fileName)
        assertEquals(1, vm.uiState.value.cachedFiles.size)

        // 返回修改、旋转后未改文件名重新生成：应直接覆盖刚才那份草稿，不产生 (1)
        vm.returnToEditor()
        assertEquals(AppScreen.EDITOR, vm.uiState.value.currentScreen)
        vm.rotatePhotoClockwise(vm.uiState.value.photos[0].id)
        vm.generatePdf()

        assertEquals(AppScreen.RESULT, vm.uiState.value.currentScreen)
        assertEquals("大物作业.pdf", vm.uiState.value.activeResult?.fileName)
        assertEquals(1, vm.uiState.value.cachedFiles.size)

        // 开始新任务后使用同名：不应误覆盖上一份已完成的作业，应自动生成 大物作业 (1).pdf
        vm.startNewTask()
        assertEquals(AppScreen.EDITOR, vm.uiState.value.currentScreen)
        assertTrue(vm.uiState.value.photos.isEmpty())

        vm.appendPhotoUris(listOf("content://img/9"))
        vm.updateFilenameInput("大物作业")
        vm.generatePdf()

        assertEquals("大物作业 (1).pdf", vm.uiState.value.activeResult?.fileName)
        assertEquals(2, vm.uiState.value.cachedFiles.size)
    }

    @Test
    fun handlesDeletedActiveResultPdfGracefullyAndSupportsCacheMultiDelete() = runTest {
        val pdfDir = tempFolder.newFolder("pdfs")
        val vm = createViewModel(pdfDir = pdfDir)

        vm.appendPhotoUris(listOf("content://img/1"))
        vm.updateFilenameInput("线性代数")
        vm.generatePdf()
        assertTrue(vm.uiState.value.activeResultFileExists)

        // 从结果页进入缓存管理并删除该文件
        vm.openCacheScreen()
        assertEquals(AppScreen.CACHE, vm.uiState.value.currentScreen)
        vm.toggleSelectAllCache()
        assertEquals(1, vm.uiState.value.selectedCachePaths.size)
        vm.deleteSelectedCacheFiles()
        assertTrue(vm.uiState.value.cachedFiles.isEmpty())

        // 返回结果页后应准确标记缓存文件已不存在，防止转发崩溃；返回修改仍可重新生成
        vm.navigateBackFromCache()
        assertEquals(AppScreen.RESULT, vm.uiState.value.currentScreen)
        assertFalse(vm.uiState.value.activeResultFileExists)

        vm.returnToEditor()
        vm.generatePdf()
        assertTrue(vm.uiState.value.activeResultFileExists)
        assertEquals("线性代数.pdf", vm.uiState.value.activeResult?.fileName)
    }

    @Test
    fun clearsIsSavingToDownloadsOnStartNewTaskAndLateSaveCallback() = runTest {
        val pdfDir = tempFolder.newFolder("pdfs_save_race")
        val vm = createViewModel(pdfDir = pdfDir)

        vm.appendPhotoUris(listOf("content://img/1"))
        vm.generatePdf()
        val firstFilePath = vm.uiState.value.activeResult!!.filePath

        // 模拟点击保存到 Download 后尚未完成时用户立刻点击“开始新任务”
        vm.setSavingToDownloads(true)
        assertTrue(vm.uiState.value.isSavingToDownloads)

        vm.startNewTask()
        assertFalse(vm.uiState.value.isSavingToDownloads)

        // 即使旧任务的异步保存回调晚到，也不得污染新任务状态或卡死保存按钮
        vm.setSavingToDownloads(true)
        vm.markActiveResultSavedToDownloads(
            expectedFilePath = firstFilePath,
            savedDisplayPath = "Download/PackingImages/old.pdf"
        )
        assertFalse(vm.uiState.value.isSavingToDownloads)
    }
}
