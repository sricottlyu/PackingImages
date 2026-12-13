package com.sricottlyu.packingimages.core.image

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 全屏大图预览在指定视口、旋转角与用户缩放倍率下的几何适配结果。
 *
 * @param baseFitScale 叠加在未旋转 `ContentScale.Fit` 基础上的 `1.0x` 基准适配系数（确保 90°/270° 旋转后完整落入视口内且最大化显示）
 * @param fittedWidthPx `1.0x` 基准状态下图片在屏幕水平方向的实际视觉像素宽度
 * @param fittedHeightPx `1.0x` 基准状态下图片在屏幕垂直方向的实际视觉像素高度
 * @param maxPanOffsetXPx 当前 `userScale` 倍率下水平方向允许平移的最大半幅像素距离
 * @param maxPanOffsetYPx 当前 `userScale` 倍率下垂直方向允许平移的最大半幅像素距离
 */
data class LightboxViewportMetrics(
    val baseFitScale: Float,
    val fittedWidthPx: Float,
    val fittedHeightPx: Float,
    val maxPanOffsetXPx: Float,
    val maxPanOffsetYPx: Float
)

object LightboxGeometryCalculator {

    /**
     * 安全接收 Compose `Size`（可能为 `Size.Unspecified`）的重载版本。
     * 必须先通过 `intrinsicSize.isSpecified` 判断，避免在 Compose 1.7 中直接读取 `.width/.height` 抛出 IllegalStateException。
     */
    fun calculate(
        containerWidthPx: Float,
        containerHeightPx: Float,
        intrinsicSize: Size,
        rotationDegrees: Int,
        userScale: Float
    ): LightboxViewportMetrics {
        val intrinsicWidthPx = if (intrinsicSize.isSpecified) intrinsicSize.width else 0f
        val intrinsicHeightPx = if (intrinsicSize.isSpecified) intrinsicSize.height else 0f
        return calculate(
            containerWidthPx = containerWidthPx,
            containerHeightPx = containerHeightPx,
            intrinsicWidthPx = intrinsicWidthPx,
            intrinsicHeightPx = intrinsicHeightPx,
            rotationDegrees = rotationDegrees,
            userScale = userScale
        )
    }

    fun calculate(
        containerWidthPx: Float,
        containerHeightPx: Float,
        intrinsicWidthPx: Float,
        intrinsicHeightPx: Float,
        rotationDegrees: Int,
        userScale: Float
    ): LightboxViewportMetrics {
        if (!containerWidthPx.isFinite() || !containerHeightPx.isFinite() ||
            containerWidthPx <= 0f || containerHeightPx <= 0f
        ) {
            return LightboxViewportMetrics(
                baseFitScale = 1f,
                fittedWidthPx = 0f,
                fittedHeightPx = 0f,
                maxPanOffsetXPx = 0f,
                maxPanOffsetYPx = 0f
            )
        }

        val normalizedRotation = ((rotationDegrees % 360) + 360) % 360
        val swapsAxes = normalizedRotation == 90 || normalizedRotation == 270
        val clampedUserScale = if (userScale.isFinite()) userScale.coerceAtLeast(1f) else 1f

        val hasIntrinsic = intrinsicWidthPx.isFinite() &&
            intrinsicHeightPx.isFinite() &&
            intrinsicWidthPx > 0f &&
            intrinsicHeightPx > 0f

        if (!hasIntrinsic) {
            // 图片首帧解码完成前的安全兜底：90°/270° 时按容器短长边比缩放，保证绝不超出屏幕边界
            val safeFallbackScale = if (!swapsAxes) {
                1f
            } else {
                min(1f, min(containerWidthPx / containerHeightPx, containerHeightPx / containerWidthPx))
            }
            val approxW = containerWidthPx * safeFallbackScale
            val approxH = containerHeightPx * safeFallbackScale
            return LightboxViewportMetrics(
                baseFitScale = safeFallbackScale,
                fittedWidthPx = approxW,
                fittedHeightPx = approxH,
                maxPanOffsetXPx = max(0f, (approxW * clampedUserScale - containerWidthPx) / 2f),
                maxPanOffsetYPx = max(0f, (approxH * clampedUserScale - containerHeightPx) / 2f)
            )
        }

        // Compose AsyncImage(ContentScale.Fit) 在未旋转布局阶段采用的基准缩放比
        val unrotatedFitScale = min(
            containerWidthPx / intrinsicWidthPx,
            containerHeightPx / intrinsicHeightPx
        )

        // 旋转后在屏幕坐标系下的真实宽高比对应的理想 ContentScale.Fit 缩放比
        val rotatedSourceWidth = if (swapsAxes) intrinsicHeightPx else intrinsicWidthPx
        val rotatedSourceHeight = if (swapsAxes) intrinsicWidthPx else intrinsicHeightPx
        val rotatedFitScale = min(
            containerWidthPx / rotatedSourceWidth,
            containerHeightPx / rotatedSourceHeight
        )

        val baseFitScale = if (!swapsAxes) {
            1f
        } else {
            rotatedFitScale / unrotatedFitScale
        }

        val fittedWidthPx = rotatedSourceWidth * rotatedFitScale
        val fittedHeightPx = rotatedSourceHeight * rotatedFitScale

        val maxPanOffsetXPx = max(0f, (fittedWidthPx * clampedUserScale - containerWidthPx) / 2f)
        val maxPanOffsetYPx = max(0f, (fittedHeightPx * clampedUserScale - containerHeightPx) / 2f)

        return LightboxViewportMetrics(
            baseFitScale = baseFitScale,
            fittedWidthPx = fittedWidthPx,
            fittedHeightPx = fittedHeightPx,
            maxPanOffsetXPx = maxPanOffsetXPx,
            maxPanOffsetYPx = maxPanOffsetYPx
        )
    }

    /**
     * 计算最短路径的连续旋转目标角度：
     * - 12 点钟 (0°) 逆时针转到 9 点钟 (270°) -> 步进 -90°（而非反方向转 +270°）；
     * - 9 点钟 (270° 或 -90°) 顺时针转回 12 点钟 (0°) -> 步进 +90°（而非反方向转 -270°）。
     */
    fun nextCumulativeRotationDegrees(
        previousCumulative: Float,
        targetRotationDegrees: Int
    ): Float {
        val normalizedTarget = ((targetRotationDegrees % 360) + 360) % 360
        val currentMod = ((previousCumulative.roundToInt() % 360) + 360) % 360
        val delta = ((normalizedTarget - currentMod + 540) % 360) - 180
        return previousCumulative + delta.toFloat()
    }
}
