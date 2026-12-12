package com.sricottlyu.packingimages.core.image

import androidx.exifinterface.media.ExifInterface
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 单张照片的解码降采样与几何旋转缩放计划（纯 Kotlin 计算，便于完整单元测试）。
 *
 * 变换执行顺序约定：
 * 1. 按 `inSampleSize` 解码原图；
 * 2. 若 `flipHorizontalFirst == true`，先沿水平方向镜像翻转；
 * 3. 顺时针旋转 `totalRotationDegrees`（0 / 90 / 180 / 270）；
 * 4. 等比缩放到目标像素宽高 `targetWidthPx × targetHeightPx`。
 */
data class ImageTransformPlan(
    val inSampleSize: Int,
    val flipHorizontalFirst: Boolean,
    val totalRotationDegrees: Int,
    val targetWidthPx: Int,
    val targetHeightPx: Int
)

object ExifTransformCalculator {

    fun calculate(
        rawWidth: Int,
        rawHeight: Int,
        exifOrientation: Int,
        userRotationDegrees: Int,
        maxLongEdgePx: Int
    ): ImageTransformPlan {
        require(rawWidth > 0 && rawHeight > 0) {
            "原始图片尺寸无效: ${rawWidth}x${rawHeight}"
        }
        require(maxLongEdgePx > 0) {
            "目标最大长边必须大于 0: $maxLongEdgePx"
        }

        // 将全部 8 种 EXIF 朝向统一分解为“可选水平镜像 -> 顺时针旋转角”（覆盖二面体群 D4）
        val (flipHorizontalFirst, exifDegrees) = when (exifOrientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> true to 0
            ExifInterface.ORIENTATION_ROTATE_180 -> false to 180
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> true to 180
            ExifInterface.ORIENTATION_TRANSPOSE -> true to 270
            ExifInterface.ORIENTATION_ROTATE_90 -> false to 90
            ExifInterface.ORIENTATION_TRANSVERSE -> true to 90
            ExifInterface.ORIENTATION_ROTATE_270 -> false to 270
            else -> false to 0
        }

        val normalizedUserRotation = ((userRotationDegrees % 360) + 360) % 360
        val totalRotationDegrees = (exifDegrees + normalizedUserRotation) % 360

        // 当总旋转角为 90° 或 270° 时，视觉宽高与原始存储宽高互换
        val swapsDimensions = totalRotationDegrees == 90 || totalRotationDegrees == 270
        val uprightWidth = if (swapsDimensions) rawHeight else rawWidth
        val uprightHeight = if (swapsDimensions) rawWidth else rawHeight
        val uprightLongEdge = max(uprightWidth, uprightHeight)

        // 计算最大的 2 的幂次 inSampleSize，使得采样后长边仍 >= maxLongEdgePx，既省内存又不损失目标清晰度
        var inSampleSize = 1
        while (uprightLongEdge / (inSampleSize * 2) >= maxLongEdgePx) {
            inSampleSize *= 2
        }

        // 只缩小、绝不放大原图
        val scale = if (uprightLongEdge > maxLongEdgePx) {
            maxLongEdgePx.toFloat() / uprightLongEdge.toFloat()
        } else {
            1.0f
        }

        val targetWidthPx = (uprightWidth * scale).roundToInt().coerceAtLeast(1)
        val targetHeightPx = (uprightHeight * scale).roundToInt().coerceAtLeast(1)

        return ImageTransformPlan(
            inSampleSize = inSampleSize,
            flipHorizontalFirst = flipHorizontalFirst,
            totalRotationDegrees = totalRotationDegrees,
            targetWidthPx = targetWidthPx,
            targetHeightPx = targetHeightPx
        )
    }
}
