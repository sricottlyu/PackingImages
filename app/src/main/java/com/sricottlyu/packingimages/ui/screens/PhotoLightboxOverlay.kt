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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.sricottlyu.packingimages.core.image.LightboxGeometryCalculator
import com.sricottlyu.packingimages.model.SelectedPhotoItem

/**
 * 同窗口顶层全屏大图预览浮层（直接复用 Activity 主窗口的全面屏 Edge-to-Edge 坐标系，
 * 并通过 `LightboxGeometryCalculator` 保证任意 90° 旋转角度下 1.0x 最小视图完整落入屏幕内）。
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
    var userScale by remember(item.id) { mutableFloatStateOf(1f) }
    var offsetX by remember(item.id) { mutableFloatStateOf(0f) }
    var offsetY by remember(item.id) { mutableFloatStateOf(0f) }
    var containerSize by remember(item.id) { mutableStateOf(IntSize.Zero) }
    var intrinsicSize by remember(item.id, item.uriString) { mutableStateOf(Size.Unspecified) }
    val latestRotationDegrees by rememberUpdatedState(item.rotationDegrees)

    // 切走页面或旋转照片时自动复位用户缩放与平移偏移，保证旋转后完整居中呈现
    LaunchedEffect(isCurrentPage, item.rotationDegrees) {
        userScale = 1f
        offsetX = 0f
        offsetY = 0f
    }

    // 维护连续最短路径旋转角，与缩放动画同帧同步，使 0° <-> 270° 严格按所点方向转过 ±90°
    var cumulativeDegrees by remember(item.id) {
        mutableFloatStateOf(item.rotationDegrees.toFloat())
    }
    val targetCumulativeDegrees = LightboxGeometryCalculator.nextCumulativeRotationDegrees(
        previousCumulative = cumulativeDegrees,
        targetRotationDegrees = item.rotationDegrees
    )
    SideEffect {
        if (cumulativeDegrees != targetCumulativeDegrees) {
            cumulativeDegrees = targetCumulativeDegrees
        }
    }

    // 组合阶段仅需与 userScale 无关的 1.0x 基准适配系数，避免双指高频缩放时触发无意义的整页重组
    val baseFitScale = remember(containerSize, intrinsicSize, item.rotationDegrees) {
        LightboxGeometryCalculator.calculate(
            containerWidthPx = containerSize.width.toFloat(),
            containerHeightPx = containerSize.height.toFloat(),
            intrinsicSize = intrinsicSize,
            rotationDegrees = item.rotationDegrees,
            userScale = 1f
        ).baseFitScale
    }

    val animatedRotationState = animateFloatAsState(
        targetValue = targetCumulativeDegrees,
        animationSpec = tween(durationMillis = 220),
        label = "lightbox_rotation"
    )
    val animatedBaseFitScaleState = animateFloatAsState(
        targetValue = baseFitScale,
        animationSpec = tween(durationMillis = 220),
        label = "lightbox_base_fit_scale"
    )
    val imageRequest = remember(context, item.uriString) {
        ImageRequest.Builder(context)
            .data(Uri.parse(item.uriString))
            .size(2048)
            .crossfade(true)
            .build()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 72.dp)
            // 必须在所有 padding 之后测量，以获取 AsyncImage 实际所在的精确视口像素尺寸
            .onSizeChanged { containerSize = it }
            .pointerInput(item.id) {
                detectTapGestures(
                    onDoubleTap = {
                        if (userScale > 1.05f) {
                            userScale = 1f
                            offsetX = 0f
                            offsetY = 0f
                        } else {
                            userScale = 2.5f
                        }
                    }
                )
            }
            .pointerInput(item.id) {
                // 仅在双指缩放或已放大 (>1.02x) 时消费手势，保证 1.0x 下单指左右滑动能顺畅翻页
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pointerCount = event.changes.count { it.pressed }
                        if (pointerCount >= 2 || userScale > 1.02f) {
                            val zoomChange = event.calculateZoom()
                            val panChange: Offset = event.calculatePan()
                            val nextScale = (userScale * zoomChange).coerceIn(1f, 4.5f)
                            userScale = nextScale

                            val liveMetrics = LightboxGeometryCalculator.calculate(
                                containerWidthPx = containerSize.width.toFloat(),
                                containerHeightPx = containerSize.height.toFloat(),
                                intrinsicSize = intrinsicSize,
                                rotationDegrees = latestRotationDegrees,
                                userScale = nextScale
                            )

                            if (nextScale > 1.02f) {
                                offsetX = (offsetX + panChange.x).coerceIn(
                                    -liveMetrics.maxPanOffsetXPx,
                                    liveMetrics.maxPanOffsetXPx
                                )
                                offsetY = (offsetY + panChange.y).coerceIn(
                                    -liveMetrics.maxPanOffsetYPx,
                                    liveMetrics.maxPanOffsetYPx
                                )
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
            model = imageRequest,
            contentDescription = "作业照片大图预览",
            contentScale = ContentScale.Fit,
            onSuccess = { state ->
                intrinsicSize = state.painter.intrinsicSize
            },
            modifier = Modifier
                .fillMaxSize()
                // 在 graphicsLayer 绘制阶段读取动画与手势状态，跳过缩放/平移/旋转期间的组合与布局阶段
                .graphicsLayer {
                    val effectiveScale = animatedBaseFitScaleState.value * userScale
                    scaleX = effectiveScale
                    scaleY = effectiveScale
                    translationX = offsetX
                    translationY = offsetY
                    rotationZ = animatedRotationState.value
                }
        )
    }
}
