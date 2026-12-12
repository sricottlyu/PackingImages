package com.sricottlyu.packingimages

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sricottlyu.packingimages.data.PdfSystemActions
import com.sricottlyu.packingimages.ui.AppScreen
import com.sricottlyu.packingimages.ui.MainViewModel
import com.sricottlyu.packingimages.ui.components.rememberOrderedPhotoPickerLauncher
import com.sricottlyu.packingimages.ui.screens.CacheScreen
import com.sricottlyu.packingimages.ui.screens.EditorScreen
import com.sricottlyu.packingimages.ui.screens.PhotoLightboxOverlay
import com.sricottlyu.packingimages.ui.screens.ResultScreen
import com.sricottlyu.packingimages.ui.theme.PackingImagesTheme
import kotlinx.coroutines.launch
import java.io.File

/**
 * 应用主入口 Activity（单 Activity + Jetpack Compose 三页导航宿主）。
 */
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels {
        MainViewModel.provideFactory(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PackingImagesTheme {
                PackingImagesApp(viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun PackingImagesApp(viewModel: MainViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val launchPhotoPicker = rememberOrderedPhotoPickerLauncher { pickedUriStrings ->
        viewModel.appendPhotoUris(pickedUriStrings)
    }

    // 记录在 Android 8~9 上等待运行时存储权限回调后再继续执行的待保存文件
    var pendingSaveRequest by remember { mutableStateOf<Pair<File, Boolean>?>(null) }

    // 顶层全屏大图预览状态（直接挂载于主窗口根容器，保证与主界面一致的 Edge-to-Edge 安全边距）
    var isLightboxOpen by rememberSaveable { mutableStateOf(false) }
    var lightboxInitialIndex by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(uiState.photos.isEmpty(), uiState.currentScreen) {
        if (uiState.photos.isEmpty() || uiState.currentScreen != AppScreen.EDITOR) {
            isLightboxOpen = false
        }
    }

    fun executeSave(file: File, isActiveResult: Boolean) {
        if (isActiveResult) {
            viewModel.setSavingToDownloads(true)
        }
        coroutineScope.launch {
            PdfSystemActions.savePdfToDownloads(context, file)
                .onSuccess { savedPath ->
                    if (isActiveResult) {
                        viewModel.markActiveResultSavedToDownloads(
                            expectedFilePath = file.absolutePath,
                            savedDisplayPath = savedPath
                        )
                    } else {
                        viewModel.postUserMessage("已保存至 $savedPath")
                    }
                }
                .onFailure { err ->
                    viewModel.postUserMessage("保存失败：${err.message ?: "请检查存储空间"}")
                }
        }
    }

    val legacyWritePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingSaveRequest
        pendingSaveRequest = null
        if (granted && pending != null) {
            executeSave(pending.first, pending.second)
        } else if (!granted) {
            viewModel.postUserMessage("未授予存储权限，无法写入 Download 目录")
        }
    }

    fun requestSavePdf(file: File, isActiveResult: Boolean) {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingSaveRequest = file to isActiveResult
            legacyWritePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            executeSave(file, isActiveResult)
        }
    }

    fun requestSharePdf(file: File) {
        PdfSystemActions.sharePdf(context, file)
            .onFailure { err ->
                viewModel.postUserMessage("无法唤起分享面板：${err.message ?: "未找到支持 PDF 的应用"}")
            }
    }

    // 处理系统侧滑/返回键逻辑
    BackHandler(enabled = uiState.currentScreen != AppScreen.EDITOR || uiState.isGenerating) {
        when {
            uiState.isGenerating -> viewModel.cancelPdfGeneration()
            uiState.currentScreen == AppScreen.CACHE -> viewModel.navigateBackFromCache()
            uiState.currentScreen == AppScreen.RESULT -> viewModel.returnToEditor()
        }
    }

    // 统一展示普通操作反馈提示
    LaunchedEffect(uiState.userMessage) {
        val message = uiState.userMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(
            message = message,
            duration = SnackbarDuration.Short
        )
        viewModel.consumeUserMessage()
    }

    // 单张照片删除后的“撤销”提示条
    LaunchedEffect(uiState.lastRemovedPhoto) {
        val removed = uiState.lastRemovedPhoto ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = "已移除第 ${removed.removedPageNumber} 页",
            actionLabel = "撤销",
            duration = SnackbarDuration.Short
        )
        if (result == SnackbarResult.ActionPerformed) {
            viewModel.undoRemovePhoto()
        } else {
            viewModel.dismissUndoSnapshot()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .navigationBarsPadding()
                        .imePadding()
                )
            },
            contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0)
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                AnimatedContent(
                    targetState = uiState.currentScreen,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "main_screen_transition"
                ) { screen ->
                    when (screen) {
                        AppScreen.EDITOR -> {
                            EditorScreen(
                                photos = uiState.photos,
                                filenameInput = uiState.filenameInput,
                                qualityPreset = uiState.qualityPreset,
                                isGenerating = uiState.isGenerating,
                                generationProgress = uiState.generationProgress,
                                cachedCount = uiState.cachedFiles.size,
                                onPickPhotos = launchPhotoPicker,
                                onOpenPhotoPreview = { index ->
                                    lightboxInitialIndex = index
                                    isLightboxOpen = true
                                },
                                onRotateClockwise = viewModel::rotatePhotoClockwise,
                                onMovePhoto = viewModel::movePhoto,
                                onRemovePhoto = viewModel::removePhoto,
                                onClearAll = viewModel::clearAllPhotos,
                                onFilenameChange = viewModel::updateFilenameInput,
                                onSelectQuality = viewModel::selectQualityPreset,
                                onGeneratePdf = viewModel::generatePdf,
                                onCancelGenerate = viewModel::cancelPdfGeneration,
                                onOpenCache = viewModel::openCacheScreen
                            )
                        }

                        AppScreen.RESULT -> {
                            val activeResult = uiState.activeResult
                            if (activeResult != null) {
                                ResultScreen(
                                    result = activeResult,
                                    fileExists = uiState.activeResultFileExists,
                                    isSavingToDownloads = uiState.isSavingToDownloads,
                                    cachedCount = uiState.cachedFiles.size,
                                    onSharePdf = { requestSharePdf(File(activeResult.filePath)) },
                                    onSaveToDownloads = {
                                        requestSavePdf(File(activeResult.filePath), isActiveResult = true)
                                    },
                                    onReturnToEditor = viewModel::returnToEditor,
                                    onStartNewTask = viewModel::startNewTask,
                                    onOpenCache = viewModel::openCacheScreen
                                )
                            } else {
                                LaunchedEffect(Unit) { viewModel.returnToEditor() }
                            }
                        }

                        AppScreen.CACHE -> {
                            CacheScreen(
                                cachedFiles = uiState.cachedFiles,
                                totalCacheBytes = uiState.totalCacheBytes,
                                selectedPaths = uiState.selectedCachePaths,
                                autoClean7Days = uiState.autoClean7Days,
                                onBack = viewModel::navigateBackFromCache,
                                onToggleSelectItem = viewModel::toggleCacheItemSelection,
                                onToggleSelectAll = viewModel::toggleSelectAllCache,
                                onDeleteSelected = viewModel::deleteSelectedCacheFiles,
                                onToggleAutoClean7Days = viewModel::setAutoClean7Days,
                                onShareItem = { item -> requestSharePdf(File(item.path)) },
                                onSaveItem = { item ->
                                    requestSavePdf(File(item.path), isActiveResult = false)
                                }
                            )
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = isLightboxOpen &&
                uiState.currentScreen == AppScreen.EDITOR &&
                uiState.photos.isNotEmpty(),
            enter = fadeIn(animationSpec = tween(180)),
            exit = fadeOut(animationSpec = tween(150))
        ) {
            PhotoLightboxOverlay(
                photos = uiState.photos,
                initialIndex = lightboxInitialIndex,
                onDismiss = { isLightboxOpen = false },
                onRotateCounterClockwise = viewModel::rotatePhotoCounterClockwise,
                onRotateClockwise = viewModel::rotatePhotoClockwise,
                onDeletePhoto = viewModel::removePhoto
            )
        }
    }
}
