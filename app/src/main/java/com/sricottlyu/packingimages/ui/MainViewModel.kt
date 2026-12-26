package com.sricottlyu.packingimages.ui

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.sricottlyu.packingimages.core.pdf.PdfGenerationCoordinator
import com.sricottlyu.packingimages.core.storage.CacheRepository
import com.sricottlyu.packingimages.core.storage.FilenameSanitizer
import com.sricottlyu.packingimages.core.storage.PdfDownloadsExporter
import com.sricottlyu.packingimages.data.AndroidPageImageSource
import com.sricottlyu.packingimages.data.AutoCleanPreferenceStore
import com.sricottlyu.packingimages.data.PdfSystemActions
import com.sricottlyu.packingimages.data.SharedPreferencesAutoCleanStore
import com.sricottlyu.packingimages.model.CachedPdfItem
import com.sricottlyu.packingimages.model.GeneratedPdfResult
import com.sricottlyu.packingimages.model.GenerationProgress
import com.sricottlyu.packingimages.model.PageProcessingException
import com.sricottlyu.packingimages.model.QualityPreset
import com.sricottlyu.packingimages.model.SelectedPhotoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * 应用三大主页面枚举。
 */
enum class AppScreen {
    EDITOR,
    RESULT,
    CACHE
}

/**
 * 单页删除后的临时快照，用于底部“撤销”恢复原位置与原旋转角度。
 */
data class RemovedPhotoSnapshot(
    val item: SelectedPhotoItem,
    val originalIndex: Int,
    val removedPageNumber: Int
)

/**
 * 全局不可变 UI 状态。
 */
data class AppUiState(
    val currentScreen: AppScreen = AppScreen.EDITOR,
    val photos: List<SelectedPhotoItem> = emptyList(),
    val filenameInput: String = FilenameSanitizer.buildDefaultStem(),
    val qualityPreset: QualityPreset = QualityPreset.STANDARD,
    val isGenerating: Boolean = false,
    val generationProgress: GenerationProgress? = null,
    val activeResult: GeneratedPdfResult? = null,
    val activeResultFileExists: Boolean = false,
    val lastRemovedPhoto: RemovedPhotoSnapshot? = null,
    val cachedFiles: List<CachedPdfItem> = emptyList(),
    val totalCacheBytes: Long = 0L,
    val selectedCachePaths: Set<String> = emptySet(),
    val autoClean7Days: Boolean = true,
    val isSavingToDownloads: Boolean = false,
    val userMessage: String? = null
)

/**
 * 应用核心状态管理 ViewModel。
 *
 * 通过 `SavedStateHandle` 保存编辑列表、当前文件名、画质档位及结果页文件路径，
 * 确保跳转到微信/QQ 转发时即便遭遇国产系统后台回收，切回后也能无感恢复。
 */
class MainViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val cacheRepository: CacheRepository,
    private val coordinator: PdfGenerationCoordinator,
    private val preferenceStore: AutoCleanPreferenceStore,
    private val downloadsExporter: PdfDownloadsExporter,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {

    companion object {
        private const val KEY_SCREEN = "key_screen"
        private const val KEY_PREV_SCREEN = "key_prev_screen"
        private const val KEY_PHOTOS = "key_photos_serialized"
        private const val KEY_FILENAME = "key_filename_input"
        private const val KEY_QUALITY = "key_quality_preset"
        private const val KEY_SESSION_DRAFT_PATH = "key_session_draft_path"
        private const val KEY_RESULT_PATH = "key_result_path"
        private const val KEY_RESULT_PAGES = "key_result_pages"
        private const val KEY_RESULT_SAVED_PATH = "key_result_saved_path"

        fun provideFactory(context: Context): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
                    val appContext = context.applicationContext
                    val handle = extras.createSavedStateHandle()
                    val pdfDir = File(appContext.cacheDir, "pdfs")
                    val repo = CacheRepository(pdfDir)
                    val coordinator = PdfGenerationCoordinator(AndroidPageImageSource(appContext))
                    val prefs = SharedPreferencesAutoCleanStore(appContext)
                    val exporter = PdfDownloadsExporter { file ->
                        PdfSystemActions.savePdfToDownloads(appContext, file)
                    }
                    return MainViewModel(
                        savedStateHandle = handle,
                        cacheRepository = repo,
                        coordinator = coordinator,
                        preferenceStore = prefs,
                        downloadsExporter = exporter
                    ) as T
                }
            }
    }

    private var previousScreenBeforeCache: AppScreen =
        savedStateHandle.get<String>(KEY_PREV_SCREEN)
            ?.let { runCatching { AppScreen.valueOf(it) }.getOrNull() }
            ?: AppScreen.EDITOR

    private var sessionDraftFilePath: String? = savedStateHandle.get<String>(KEY_SESSION_DRAFT_PATH)
    private var generationJob: Job? = null
    private val inFlightSavePaths = mutableSetOf<String>()

    private val _uiState = MutableStateFlow(buildInitialState())
    val uiState: StateFlow<AppUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            withContext(ioDispatcher) {
                cacheRepository.cleanExpired(autoClean7Days = preferenceStore.isAutoClean7DaysEnabled())
            }
            refreshCacheSnapshot()
        }
    }

    private fun buildInitialState(): AppUiState {
        val restoredPhotos = deserializePhotos(savedStateHandle.get<ArrayList<String>>(KEY_PHOTOS))
        val restoredFilename = savedStateHandle.get<String>(KEY_FILENAME)
            ?: FilenameSanitizer.buildDefaultStem()
        val restoredQuality = savedStateHandle.get<String>(KEY_QUALITY)
            ?.let { runCatching { QualityPreset.valueOf(it) }.getOrNull() }
            ?: QualityPreset.STANDARD
        val restoredResult = restoreResultFromHandle()
        val restoredScreen = savedStateHandle.get<String>(KEY_SCREEN)
            ?.let { runCatching { AppScreen.valueOf(it) }.getOrNull() }
            ?.let { screen ->
                if (screen == AppScreen.RESULT && restoredResult == null) AppScreen.EDITOR else screen
            } ?: AppScreen.EDITOR

        val resultExists = restoredResult?.let { File(it.filePath).isFile } ?: false
        val cached = cacheRepository.listCachedPdfs()

        return AppUiState(
            currentScreen = restoredScreen,
            photos = restoredPhotos,
            filenameInput = restoredFilename,
            qualityPreset = restoredQuality,
            activeResult = restoredResult,
            activeResultFileExists = resultExists,
            cachedFiles = cached,
            totalCacheBytes = cached.sumOf { it.sizeBytes },
            autoClean7Days = preferenceStore.isAutoClean7DaysEnabled()
        )
    }

    private fun restoreResultFromHandle(): GeneratedPdfResult? {
        val path = savedStateHandle.get<String>(KEY_RESULT_PATH) ?: return null
        val pages = savedStateHandle.get<Int>(KEY_RESULT_PAGES) ?: return null
        val savedDownloadsName = savedStateHandle.get<String>(KEY_RESULT_SAVED_PATH)
        val file = File(path)
        return GeneratedPdfResult(
            filePath = path,
            fileName = file.name,
            pageCount = pages,
            sizeBytes = if (file.isFile) file.length() else 0L,
            savedDownloadsName = savedDownloadsName
        )
    }

    private fun persistPhotos(photos: List<SelectedPhotoItem>) {
        val encoded = ArrayList<String>(photos.size)
        for (item in photos) {
            encoded.add("${item.id}\t${item.rotationDegrees}\t${item.uriString}")
        }
        savedStateHandle[KEY_PHOTOS] = encoded
    }

    private fun deserializePhotos(raw: List<String>?): List<SelectedPhotoItem> {
        if (raw.isNullOrEmpty()) return emptyList()
        return raw.mapNotNull { line ->
            val parts = line.split('\t', limit = 3)
            if (parts.size != 3) return@mapNotNull null
            val rotation = parts[1].toIntOrNull() ?: 0
            SelectedPhotoItem(id = parts[0], uriString = parts[2], rotationDegrees = rotation)
        }
    }

    private fun persistScreen(screen: AppScreen) {
        savedStateHandle[KEY_SCREEN] = screen.name
    }

    private fun persistResult(result: GeneratedPdfResult?) {
        savedStateHandle[KEY_RESULT_PATH] = result?.filePath
        savedStateHandle[KEY_RESULT_PAGES] = result?.pageCount
        savedStateHandle[KEY_RESULT_SAVED_PATH] = result?.savedDownloadsName
    }

    private fun updateSessionDraftPath(path: String?) {
        sessionDraftFilePath = path
        savedStateHandle[KEY_SESSION_DRAFT_PATH] = path
    }

    /**
     * 按传入顺序将新选照片追加到编辑列表末尾。
     */
    fun appendPhotoUris(uriStrings: List<String>) {
        if (uriStrings.isEmpty()) return
        val added = uriStrings.map { uri ->
            SelectedPhotoItem(id = UUID.randomUUID().toString(), uriString = uri, rotationDegrees = 0)
        }
        val updated = _uiState.value.photos + added
        persistPhotos(updated)
        _uiState.update { it.copy(photos = updated, lastRemovedPhoto = null) }
    }

    fun rotatePhotoClockwise(photoId: String) {
        val updated = _uiState.value.photos.map { item ->
            if (item.id == photoId) item.rotatedClockwise() else item
        }
        persistPhotos(updated)
        _uiState.update { it.copy(photos = updated) }
    }

    fun rotatePhotoCounterClockwise(photoId: String) {
        val updated = _uiState.value.photos.map { item ->
            if (item.id == photoId) item.rotatedCounterClockwise() else item
        }
        persistPhotos(updated)
        _uiState.update { it.copy(photos = updated) }
    }

    /**
     * 拖拽调整顺序：将 `fromIndex` 处的照片移动到 `toIndex`。
     */
    fun movePhoto(fromIndex: Int, toIndex: Int) {
        val current = _uiState.value.photos
        if (fromIndex == toIndex || fromIndex !in current.indices || toIndex !in current.indices) {
            return
        }
        val mutable = current.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        persistPhotos(mutable)
        _uiState.update { it.copy(photos = mutable) }
    }

    /**
     * 删除单张照片并记录快照，支持一键撤销还原。
     */
    fun removePhoto(photoId: String) {
        val current = _uiState.value.photos
        val index = current.indexOfFirst { it.id == photoId }
        if (index < 0) return

        val removed = current[index]
        val updated = current.toMutableList().apply { removeAt(index) }
        persistPhotos(updated)
        _uiState.update {
            it.copy(
                photos = updated,
                lastRemovedPhoto = RemovedPhotoSnapshot(
                    item = removed,
                    originalIndex = index,
                    removedPageNumber = index + 1
                )
            )
        }
    }

    fun undoRemovePhoto() {
        val snapshot = _uiState.value.lastRemovedPhoto ?: return
        val current = _uiState.value.photos.toMutableList()
        val targetIndex = snapshot.originalIndex.coerceIn(0, current.size)
        current.add(targetIndex, snapshot.item)
        persistPhotos(current)
        _uiState.update { it.copy(photos = current, lastRemovedPhoto = null) }
    }

    fun dismissUndoSnapshot() {
        _uiState.update { it.copy(lastRemovedPhoto = null) }
    }

    fun clearAllPhotos() {
        persistPhotos(emptyList())
        _uiState.update { it.copy(photos = emptyList(), lastRemovedPhoto = null) }
    }

    fun updateFilenameInput(input: String) {
        savedStateHandle[KEY_FILENAME] = input
        _uiState.update { it.copy(filenameInput = input) }
    }

    fun selectQualityPreset(preset: QualityPreset) {
        savedStateHandle[KEY_QUALITY] = preset.name
        _uiState.update { it.copy(qualityPreset = preset) }
    }

    /**
     * 启动后台流式 PDF 生成任务。
     */
    fun generatePdf() {
        val snapshot = _uiState.value
        if (snapshot.isGenerating || snapshot.photos.isEmpty()) return

        generationJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isGenerating = true,
                    isSavingToDownloads = false,
                    generationProgress = GenerationProgress(0, snapshot.photos.size),
                    lastRemovedPhoto = null,
                    userMessage = null
                )
            }

            var committedResult: GeneratedPdfResult? = null
            try {
                val overwriteTarget = sessionDraftFilePath?.let { File(it) }
                val generated = withContext(ioDispatcher) {
                    coordinator.generate(
                        outputDirectory = cacheRepository.pdfDirectory,
                        rawFilename = snapshot.filenameInput,
                        fallbackStem = FilenameSanitizer.buildFallbackStem(),
                        items = snapshot.photos,
                        preset = snapshot.qualityPreset,
                        overwriteSessionFile = overwriteTarget,
                        onProgress = { progress ->
                            _uiState.update { state -> state.copy(generationProgress = progress) }
                        },
                        onCommitted = { result ->
                            committedResult = result
                        }
                    )
                }

                applyGenerationSuccess(generated)
            } catch (_: CancellationException) {
                // 若文件已在不可中断提交阶段完成落盘，则与磁盘状态保持一致，绝不误报“已取消生成”
                val alreadyCommitted = committedResult
                if (alreadyCommitted != null) {
                    withContext(NonCancellable) {
                        applyGenerationSuccess(alreadyCommitted)
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isGenerating = false,
                            generationProgress = null,
                            userMessage = "已取消生成"
                        )
                    }
                }
            } catch (pe: PageProcessingException) {
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        generationProgress = null,
                        userMessage = pe.message
                    )
                }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        generationProgress = null,
                        userMessage = "生成 PDF 失败：${t.message ?: "请检查存储空间后重试"}"
                    )
                }
            } finally {
                generationJob = null
            }
        }
    }

    private suspend fun applyGenerationSuccess(generated: GeneratedPdfResult) {
        updateSessionDraftPath(generated.filePath)
        persistResult(generated)
        persistScreen(AppScreen.RESULT)

        val cached = withContext(ioDispatcher) { cacheRepository.listCachedPdfs() }
        _uiState.update {
            it.copy(
                currentScreen = AppScreen.RESULT,
                isGenerating = false,
                generationProgress = null,
                activeResult = generated,
                activeResultFileExists = true,
                cachedFiles = cached,
                totalCacheBytes = cached.sumOf { item -> item.sizeBytes }
            )
        }
    }

    fun cancelPdfGeneration() {
        generationJob?.cancel()
    }

    /**
     * 从结果页返回修改：保留所有照片、旋转角度与当前会话草稿路径（未改名重新生成时直接覆盖）。
     */
    fun returnToEditor() {
        persistScreen(AppScreen.EDITOR)
        _uiState.update { it.copy(currentScreen = AppScreen.EDITOR) }
    }

    /**
     * 开始全新作业打包任务：清空照片列表与会话草稿绑定，重置默认时间戳文件名。
     */
    fun startNewTask() {
        val freshFilename = FilenameSanitizer.buildDefaultStem()
        updateSessionDraftPath(null)
        persistResult(null)
        persistPhotos(emptyList())
        savedStateHandle[KEY_FILENAME] = freshFilename
        persistScreen(AppScreen.EDITOR)

        _uiState.update {
            it.copy(
                currentScreen = AppScreen.EDITOR,
                photos = emptyList(),
                filenameInput = freshFilename,
                activeResult = null,
                activeResultFileExists = false,
                isSavingToDownloads = false,
                lastRemovedPhoto = null
            )
        }
    }

    /**
     * 在 `viewModelScope` 内执行下载目录保存，确保旋转屏幕时异步复制不会被取消且保存状态准确收口。
     */
    fun savePdfToDownloads(filePath: String, isActiveResult: Boolean) {
        if (isActiveResult && (
                _uiState.value.isSavingToDownloads ||
                    _uiState.value.activeResult?.savedDownloadsName != null
                )
        ) {
            return
        }
        if (!inFlightSavePaths.add(filePath)) {
            return
        }

        if (isActiveResult) {
            _uiState.update { it.copy(isSavingToDownloads = true) }
        }

        viewModelScope.launch {
            try {
                val result = withContext(ioDispatcher) {
                    downloadsExporter.saveToDownloads(File(filePath))
                }
                result
                    .onSuccess { savedDisplayPath ->
                        _uiState.update { state ->
                            val currentResult = state.activeResult
                            val updatedResult = if (
                                isActiveResult &&
                                currentResult != null &&
                                currentResult.filePath == filePath
                            ) {
                                currentResult.copy(savedDownloadsName = savedDisplayPath).also {
                                    persistResult(it)
                                }
                            } else {
                                currentResult
                            }
                            state.copy(
                                activeResult = updatedResult,
                                isSavingToDownloads = if (isActiveResult) false else state.isSavingToDownloads,
                                userMessage = "已保存至 $savedDisplayPath"
                            )
                        }
                    }
                    .onFailure { err ->
                        _uiState.update { state ->
                            state.copy(
                                isSavingToDownloads = if (isActiveResult) false else state.isSavingToDownloads,
                                userMessage = "保存失败：${err.message ?: "请检查存储空间"}"
                            )
                        }
                    }
            } finally {
                inFlightSavePaths.remove(filePath)
            }
        }
    }

    fun postUserMessage(message: String) {
        _uiState.update { it.copy(userMessage = message) }
    }

    fun consumeUserMessage() {
        _uiState.update { it.copy(userMessage = null) }
    }

    // ---------------- 缓存管理页操作 ----------------

    fun openCacheScreen() {
        val from = _uiState.value.currentScreen
        if (from != AppScreen.CACHE) {
            previousScreenBeforeCache = from
            savedStateHandle[KEY_PREV_SCREEN] = from.name
        }
        persistScreen(AppScreen.CACHE)
        _uiState.update {
            it.copy(
                currentScreen = AppScreen.CACHE,
                selectedCachePaths = emptySet()
            )
        }
        viewModelScope.launch { refreshCacheSnapshot() }
    }

    fun navigateBackFromCache() {
        val target = if (previousScreenBeforeCache == AppScreen.RESULT && _uiState.value.activeResult != null) {
            AppScreen.RESULT
        } else {
            AppScreen.EDITOR
        }
        persistScreen(target)
        val exists = _uiState.value.activeResult?.let { File(it.filePath).isFile } ?: false
        _uiState.update {
            it.copy(
                currentScreen = target,
                selectedCachePaths = emptySet(),
                activeResultFileExists = exists
            )
        }
    }

    suspend fun refreshCacheSnapshot() {
        val cached = withContext(ioDispatcher) { cacheRepository.listCachedPdfs() }
        val activeExists = _uiState.value.activeResult?.let {
            withContext(ioDispatcher) { File(it.filePath).isFile }
        } ?: false
        val validPaths = cached.map { it.path }.toSet()

        _uiState.update { state ->
            state.copy(
                cachedFiles = cached,
                totalCacheBytes = cached.sumOf { it.sizeBytes },
                selectedCachePaths = state.selectedCachePaths.intersect(validPaths),
                activeResultFileExists = activeExists
            )
        }
    }

    fun toggleCacheItemSelection(path: String) {
        _uiState.update { state ->
            val next = if (path in state.selectedCachePaths) {
                state.selectedCachePaths - path
            } else {
                state.selectedCachePaths + path
            }
            state.copy(selectedCachePaths = next)
        }
    }

    fun toggleSelectAllCache() {
        _uiState.update { state ->
            val allPaths = state.cachedFiles.map { it.path }.toSet()
            val next = if (state.selectedCachePaths.size == allPaths.size && allPaths.isNotEmpty()) {
                emptySet()
            } else {
                allPaths
            }
            state.copy(selectedCachePaths = next)
        }
    }

    fun deleteSelectedCacheFiles() {
        val targets = _uiState.value.selectedCachePaths
        if (targets.isEmpty()) return

        viewModelScope.launch {
            val deleted = withContext(ioDispatcher) {
                cacheRepository.deleteFiles(targets)
            }
            refreshCacheSnapshot()
            if (deleted > 0) {
                _uiState.update {
                    it.copy(
                        selectedCachePaths = emptySet(),
                        userMessage = "已清理 $deleted 份缓存文件"
                    )
                }
            }
        }
    }

    fun setAutoClean7Days(enabled: Boolean) {
        preferenceStore.setAutoClean7DaysEnabled(enabled)
        _uiState.update { it.copy(autoClean7Days = enabled) }
        if (enabled) {
            viewModelScope.launch {
                val cleaned = withContext(ioDispatcher) {
                    cacheRepository.cleanExpired(autoClean7Days = true)
                }
                refreshCacheSnapshot()
                if (cleaned > 0) {
                    _uiState.update { it.copy(userMessage = "已自动清理 $cleaned 份超过 7 天的旧缓存") }
                }
            }
        }
    }
}
