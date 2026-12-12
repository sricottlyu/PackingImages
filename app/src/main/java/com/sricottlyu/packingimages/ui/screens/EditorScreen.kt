package com.sricottlyu.packingimages.ui.screens

import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.sricottlyu.packingimages.model.GenerationProgress
import com.sricottlyu.packingimages.model.QualityPreset
import com.sricottlyu.packingimages.model.SelectedPhotoItem
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState
import kotlin.math.roundToInt

/**
 * 照片选入、拖拽排序、单页旋转与 PDF 打包主界面。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    photos: List<SelectedPhotoItem>,
    filenameInput: String,
    qualityPreset: QualityPreset,
    isGenerating: Boolean,
    generationProgress: GenerationProgress?,
    cachedCount: Int,
    onPickPhotos: () -> Unit,
    onRotateClockwise: (String) -> Unit,
    onRotateCounterClockwise: (String) -> Unit,
    onMovePhoto: (Int, Int) -> Unit,
    onRemovePhoto: (String) -> Unit,
    onClearAll: () -> Unit,
    onFilenameChange: (String) -> Unit,
    onSelectQuality: (QualityPreset) -> Unit,
    onGeneratePdf: () -> Unit,
    onCancelGenerate: () -> Unit,
    onOpenCache: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showClearConfirmDialog by remember { mutableStateOf(false) }
    var isLightboxOpen by remember { mutableStateOf(false) }
    var lightboxInitialIndex by remember { mutableIntStateOf(0) }

    if (showClearConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearConfirmDialog = false },
            title = { Text("清空当前照片？") },
            text = { Text("将移除当前编辑列表中的全部 ${photos.size} 张照片（不影响相册原图）。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirmDialog = false
                        onClearAll()
                    }
                ) {
                    Text("清空", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirmDialog = false }) {
                    Text("取消")
                }
            }
        )
    }

    if (isLightboxOpen && photos.isNotEmpty()) {
        PhotoLightboxDialog(
            photos = photos,
            initialIndex = lightboxInitialIndex,
            onDismiss = { isLightboxOpen = false },
            onRotateCounterClockwise = onRotateCounterClockwise,
            onRotateClockwise = onRotateClockwise,
            onDeletePhoto = onRemovePhoto
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background
            ),
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "PackingImages",
                        style = MaterialTheme.typography.titleLarge
                    )
                    if (photos.isNotEmpty()) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "共 ${photos.size} 页",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            },
            actions = {
                if (photos.isNotEmpty() && !isGenerating) {
                    IconButton(
                        onClick = {
                            if (photos.size >= 2) {
                                showClearConfirmDialog = true
                            } else {
                                onClearAll()
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = "清空已选照片",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                FilledTonalButton(
                    onClick = onOpenCache,
                    enabled = !isGenerating,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.padding(end = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FolderZip,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (cachedCount > 0) "缓存 ($cachedCount)" else "缓存",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        )

        if (photos.isEmpty()) {
            EmptyWorkspaceContent(
                onPickPhotos = onPickPhotos,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        } else {
            Text(
                text = "长按卡片拖拽可调整顺序 · 点击照片可放大检查字迹",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp)
            )

            val gridState = rememberLazyGridState()
            val haptic = LocalHapticFeedback.current
            val reorderableGridState = rememberReorderableLazyGridState(gridState) { from, to ->
                onMovePhoto(from.index, to.index)
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                state = gridState,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                itemsIndexed(
                    items = photos,
                    key = { _, item -> item.id }
                ) { index, item ->
                    ReorderableItem(
                        state = reorderableGridState,
                        key = item.id
                    ) { isDragging ->
                        val elevation by animateDpAsState(
                            targetValue = if (isDragging) 10.dp else 1.dp,
                            label = "drag_elevation"
                        )
                        val dragScale by animateFloatAsState(
                            targetValue = if (isDragging) 1.03f else 1f,
                            label = "drag_scale"
                        )

                        PhotoGridCard(
                            item = item,
                            pageIndex = index,
                            totalPages = photos.size,
                            isGenerating = isGenerating,
                            elevationDp = elevation,
                            scaleFactor = dragScale,
                            onPreviewClick = {
                                if (!isGenerating) {
                                    lightboxInitialIndex = index
                                    isLightboxOpen = true
                                }
                            },
                            onRotateClick = { onRotateClockwise(item.id) },
                            onDeleteClick = { onRemovePhoto(item.id) },
                            modifier = Modifier.longPressDraggableHandle(
                                enabled = !isGenerating,
                                onDragStarted = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                            )
                        )
                    }
                }

                // 网格末尾快捷追加照片卡片
                item(key = "append_more_photos_tile") {
                    AppendPhotosTile(
                        enabled = !isGenerating,
                        onClick = onPickPhotos
                    )
                }
            }

            BottomGenerationDock(
                pageCount = photos.size,
                filenameInput = filenameInput,
                qualityPreset = qualityPreset,
                isGenerating = isGenerating,
                generationProgress = generationProgress,
                onFilenameChange = onFilenameChange,
                onSelectQuality = onSelectQuality,
                onGeneratePdf = onGeneratePdf,
                onCancelGenerate = onCancelGenerate
            )
        }
    }
}

@Composable
private fun EmptyWorkspaceContent(
    onPickPhotos: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 36.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(72.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.PhotoLibrary,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                Text(
                    text = "选择作业照片打包 PDF",
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "按点选顺序排列 · 单页旋转与拖拽调序\n标准 A4 居中留白 · 仅暂存缓存不占相册",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(28.dp))

                Button(
                    onClick = onPickPhotos,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AddPhotoAlternate,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "从相册选择照片",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun PhotoGridCard(
    item: SelectedPhotoItem,
    pageIndex: Int,
    totalPages: Int,
    isGenerating: Boolean,
    elevationDp: androidx.compose.ui.unit.Dp,
    scaleFactor: Float,
    onPreviewClick: () -> Unit,
    onRotateClick: () -> Unit,
    onDeleteClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    // 维护连续累进显示角度，使 270° -> 0° 顺时针平滑转过 +90° 而非倒转 270°
    var cumulativeDegrees by remember(item.id) {
        mutableFloatStateOf(item.rotationDegrees.toFloat())
    }
    LaunchedEffect(item.rotationDegrees) {
        val currentMod = ((cumulativeDegrees.roundToInt() % 360) + 360) % 360
        val delta = ((item.rotationDegrees - currentMod + 540) % 360) - 180
        cumulativeDegrees += delta.toFloat()
    }
    val animatedRotation by animateFloatAsState(
        targetValue = cumulativeDegrees,
        animationSpec = tween(durationMillis = 220),
        label = "card_photo_rotation"
    )

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = elevationDp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scaleFactor
                scaleY = scaleFactor
            }
    ) {
        // 采用 1:1 正方形纸面预览台，使任意横竖照片旋转 90° 时完整显示纸张四边且绝不裁切或跳动
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                .clickable(enabled = !isGenerating, onClick = onPreviewClick)
        ) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(Uri.parse(item.uriString))
                    .size(720)
                    .crossfade(true)
                    .build(),
                contentDescription = "第 ${pageIndex + 1} 页照片",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp)
                    .graphicsLayer {
                        rotationZ = animatedRotation
                    }
            )

            // 左上角简洁页码胶囊：严格采用 "1/5" 短格式，防换行挤压
            Surface(
                shape = CircleShape,
                color = Color(0xBD0F141E),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
            ) {
                Text(
                    text = "${pageIndex + 1}/$totalPages",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }

            // 右上角单页移除按钮
            Surface(
                shape = CircleShape,
                color = Color(0x9E0F141E),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .size(30.dp)
                    .clip(CircleShape)
                    .clickable(enabled = !isGenerating, onClick = onDeleteClick)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "移除第 ${pageIndex + 1} 页",
                        tint = Color.White,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }

            // 右下角顺时针旋转 90° 按钮
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                shadowElevation = 2.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(enabled = !isGenerating, onClick = onRotateClick)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.RotateRight,
                        contentDescription = "顺时针旋转90度",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AppendPhotosTile(
    enabled: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "追加照片",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BottomGenerationDock(
    pageCount: Int,
    filenameInput: String,
    qualityPreset: QualityPreset,
    isGenerating: Boolean,
    generationProgress: GenerationProgress?,
    onFilenameChange: (String) -> Unit,
    onSelectQuality: (QualityPreset) -> Unit,
    onGeneratePdf: () -> Unit,
    onCancelGenerate: () -> Unit
) {
    val focusManager = LocalFocusManager.current

    Surface(
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        shadowElevation = 10.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = filenameInput,
                onValueChange = onFilenameChange,
                enabled = !isGenerating,
                singleLine = true,
                label = { Text("PDF 文件名") },
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                trailingIcon = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(end = 10.dp)
                    ) {
                        if (filenameInput.isNotEmpty() && !isGenerating) {
                            IconButton(
                                onClick = { onFilenameChange("") },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Clear,
                                    contentDescription = "清空文件名",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Text(
                            text = ".pdf",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    val presets = QualityPreset.entries
                    presets.forEachIndexed { index, preset ->
                        SegmentedButton(
                            selected = qualityPreset == preset,
                            onClick = { onSelectQuality(preset) },
                            enabled = !isGenerating,
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = presets.size
                            )
                        ) {
                            Text(text = preset.label)
                        }
                    }
                }
                Text(
                    text = "A4 居中留白 · ${qualityPreset.description}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            AnimatedContent(
                targetState = isGenerating,
                label = "generate_button_or_progress"
            ) { generating ->
                if (!generating) {
                    Button(
                        onClick = {
                            focusManager.clearFocus()
                            onGeneratePdf()
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PictureAsPdf,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "生成 PDF（共 $pageCount 页）",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                } else {
                    val current = generationProgress?.currentPage ?: 0
                    val total = (generationProgress?.totalPages ?: pageCount).coerceAtLeast(1)
                    val fraction = (current.toFloat() / total.toFloat()).coerceIn(0f, 1f)

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "正在打包 PDF ($current/$total)...",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            OutlinedButton(
                                onClick = onCancelGenerate,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Text("取消")
                            }
                        }
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                        )
                    }
                }
            }
        }
    }
}
