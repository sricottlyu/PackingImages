package com.sricottlyu.packingimages.ui.screens

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateLeft
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.sricottlyu.packingimages.model.SelectedPhotoItem

/**
 * 同窗口顶层全屏大图预览浮层（直接复用 Activity 主窗口的全面屏 Edge-to-Edge 坐标系，
 * 彻底避免独立 Dialog 子窗口在顶部挖孔屏机型上整体下移导致底栏按钮裁切的问题）。
 */
@Composable
fun PhotoLightboxOverlay(
    photos: List<SelectedPhotoItem>,
    initialIndex: Int,
    onDismiss: () -> Unit,
    onRotateCounterClockwise: (String) -> Unit,
    onRotateClockwise: (String) -> Unit,
    onDeletePhoto: (String) -> Unit
) {
    // 拦截系统侧滑/物理返回键，仅关闭大图预览而不退出编辑页
    BackHandler(enabled = true, onBack = onDismiss)

    // 深色预览背景激活期间临时将状态栏与导航栏图标切为浅色（白色文字），退出时还原系统主题设置
    val darkTheme = isSystemInDarkTheme()
    val view = LocalView.current
    if (!view.isInEditMode) {
        DisposableEffect(darkTheme) {
            val window = (view.context as? Activity)?.window
            val controller = window?.let { WindowCompat.getInsetsController(it, view) }
            controller?.isAppearanceLightStatusBars = false
            controller?.isAppearanceLightNavigationBars = false
            onDispose {
                controller?.isAppearanceLightStatusBars = !darkTheme
                controller?.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    val backdropColor = Color(0xF50A0D12)
    if (photos.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(backdropColor)
        )
        return
    }

    val safeInitial = initialIndex.coerceIn(0, photos.lastIndex)
    val pagerState = rememberPagerState(
        initialPage = safeInitial,
        pageCount = { photos.size }
    )

    val currentIndex = pagerState.currentPage.coerceIn(0, photos.lastIndex)
    val currentPhoto = photos[currentIndex]

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backdropColor)
            // 吸收落在空白背景上的点击事件，防止穿透到底层编辑页卡片或按钮
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            key = { page -> photos.getOrNull(page)?.id ?: page }
        ) { pageIndex ->
            val item = photos.getOrNull(pageIndex) ?: return@HorizontalPager
            ZoomablePhotoPage(
                item = item,
                isCurrentPage = pageIndex == currentIndex
            )
        }

        // 顶栏：简洁页码指示 "1/5" + 关闭按钮
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = Color.White.copy(alpha = 0.14f)
            ) {
                Text(
                    text = "${currentIndex + 1}/${photos.size}",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }

            IconButton(
                onClick = onDismiss,
                modifier = Modifier.background(Color.White.copy(alpha = 0.14f), CircleShape)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "关闭预览",
                    tint = Color.White
                )
            }
        }

        // 底栏操作胶囊：向左 90° / 向右 90° / 删除此页（严格对齐主窗口底部导航栏安全边距）
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            shape = RoundedCornerShape(28.dp),
            color = Color(0xFF1C2331).copy(alpha = 0.94f),
            tonalElevation = 6.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { onRotateCounterClockwise(currentPhoto.id) }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.RotateLeft,
                        contentDescription = null,
                        tint = Color.White
                    )
                    Text(
                        text = "左转90°",
                        color = Color.White,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }

                TextButton(onClick = { onRotateClockwise(currentPhoto.id) }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.RotateRight,
                        contentDescription = null,
                        tint = Color.White
                    )
                    Text(
                        text = "右转90°",
                        color = Color.White,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }

                TextButton(
                    onClick = {
                        val deletingLastOne = photos.size == 1
                        onDeletePhoto(currentPhoto.id)
                        if (deletingLastOne) {
                            onDismiss()
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        tint = Color(0xFFFF8A8A)
                    )
                    Text(
                        text = "删除",
                        color = Color(0xFFFF8A8A),
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ZoomablePhotoPage(
    item: SelectedPhotoItem,
    isCurrentPage: Boolean
) {
    val context = LocalContext.current
    var scale by remember(item.id) { mutableFloatStateOf(1f) }
    var offsetX by remember(item.id) { mutableFloatStateOf(0f) }
    var offsetY by remember(item.id) { mutableFloatStateOf(0f) }

    // 切走页面或旋转照片时自动复位缩放比例，避免画面跑偏
    LaunchedEffect(isCurrentPage, item.rotationDegrees) {
        scale = 1f
        offsetX = 0f
        offsetY = 0f
    }

    val animatedRotation by animateFloatAsState(
        targetValue = item.rotationDegrees.toFloat(),
        animationSpec = tween(durationMillis = 220),
        label = "lightbox_rotation"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 72.dp)
            .pointerInput(item.id) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.05f) {
                            scale = 1f
                            offsetX = 0f
                            offsetY = 0f
                        } else {
                            scale = 2.5f
                        }
                    }
                )
            }
            .pointerInput(item.id) {
                // 仅在双指缩放或已放大 (>1.02x) 时消费手势，保证 1x 下单指左右滑动能顺畅翻页
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pointerCount = event.changes.count { it.pressed }
                        if (pointerCount >= 2 || scale > 1.02f) {
                            val zoomChange = event.calculateZoom()
                            val panChange: Offset = event.calculatePan()
                            val nextScale = (scale * zoomChange).coerceIn(1f, 4.5f)
                            scale = nextScale
                            if (nextScale > 1.02f) {
                                val maxOffset = 700f * (nextScale - 1f)
                                offsetX = (offsetX + panChange.x).coerceIn(-maxOffset, maxOffset)
                                offsetY = (offsetY + panChange.y).coerceIn(-maxOffset, maxOffset)
                                event.changes.forEach { change ->
                                    if (change.positionChanged()) {
                                        change.consume()
                                    }
                                }
                            } else {
                                offsetX = 0f
                                offsetY = 0f
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(Uri.parse(item.uriString))
                .size(2048)
                .crossfade(true)
                .build(),
            contentDescription = "作业照片大图预览",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offsetX
                    translationY = offsetY
                    rotationZ = animatedRotation
                }
        )
    }
}
