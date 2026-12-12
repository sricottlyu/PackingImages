package com.sricottlyu.packingimages.core.pdf

import kotlin.math.min

/**
 * 单张照片在标准 A4 PDF 页面上的几何排版结果（单位：PDF 点，1 pt = 1/72 英寸，原点在页面左下角）。
 */
data class A4PagePlacement(
    val pageWidthPt: Float,
    val pageHeightPt: Float,
    val drawWidthPt: Float,
    val drawHeightPt: Float,
    val offsetXPt: Float,
    val offsetYPt: Float
)

/**
 * 标准 A4 居中留白排版计算器。
 *
 * 规则：
 * 1. 当图片宽 > 高时使用横版 A4（841.89 × 595.28 pt），否则使用竖版 A4（595.28 × 841.89 pt）。
 * 2. 四周统一预留 24.0 pt（约 8.5 mm）安全白边。
 * 3. 在不超出安全边界的前提下，保持图片原始宽高比缩放到最大，并在页面正中央对齐。
 */
object A4LayoutCalculator {

    const val A4_SHORT_EDGE_PT = 595.28f
    const val A4_LONG_EDGE_PT = 841.89f
    const val SAFE_MARGIN_PT = 24.0f

    fun calculate(imageWidthPx: Int, imageHeightPx: Int): A4PagePlacement {
        require(imageWidthPx > 0 && imageHeightPx > 0) {
            "图片宽高必须为正整数，当前为 ${imageWidthPx}x${imageHeightPx}"
        }

        val isLandscape = imageWidthPx > imageHeightPx
        val pageWidthPt = if (isLandscape) A4_LONG_EDGE_PT else A4_SHORT_EDGE_PT
        val pageHeightPt = if (isLandscape) A4_SHORT_EDGE_PT else A4_LONG_EDGE_PT

        val printableWidth = pageWidthPt - SAFE_MARGIN_PT * 2f
        val printableHeight = pageHeightPt - SAFE_MARGIN_PT * 2f

        val scale = min(
            printableWidth / imageWidthPx.toFloat(),
            printableHeight / imageHeightPx.toFloat()
        )

        val drawWidth = imageWidthPx.toFloat() * scale
        val drawHeight = imageHeightPx.toFloat() * scale

        val offsetX = (pageWidthPt - drawWidth) / 2f
        val offsetY = (pageHeightPt - drawHeight) / 2f

        return A4PagePlacement(
            pageWidthPt = pageWidthPt,
            pageHeightPt = pageHeightPt,
            drawWidthPt = drawWidth,
            drawHeightPt = drawHeight,
            offsetXPt = offsetX,
            offsetYPt = offsetY
        )
    }
}
