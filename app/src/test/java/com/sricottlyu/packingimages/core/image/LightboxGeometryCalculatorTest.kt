package com.sricottlyu.packingimages.core.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LightboxGeometryCalculatorTest {

    @Test
    fun shrinksPortraitPhotoRotated90DegreesToFitInsidePortraitViewportWidth() {
        // 竖屏可用视口 1000x1800，竖拍 3:4 照片（3000x4000）：
        // 未旋转时 ContentScale.Fit 绘制为 1000x1333.33；
        // 旋转 90° 或 270° 后视觉宽高互换，必须缩放到 0.75 倍（视觉宽 1000、高 750），左右绝不超出屏幕
        val metrics90 = LightboxGeometryCalculator.calculate(
            containerWidthPx = 1000f,
            containerHeightPx = 1800f,
            intrinsicWidthPx = 3000f,
            intrinsicHeightPx = 4000f,
            rotationDegrees = 90,
            userScale = 1f
        )

        assertEquals(0.75f, metrics90.baseFitScale, 0.001f)
        assertEquals(1000f, metrics90.fittedWidthPx, 0.5f)
        assertEquals(750f, metrics90.fittedHeightPx, 0.5f)
        assertEquals(0f, metrics90.maxPanOffsetXPx, 0.01f)
        assertEquals(0f, metrics90.maxPanOffsetYPx, 0.01f)
    }

    @Test
    fun expandsLandscapePhotoRotated90DegreesToFillPortraitViewport() {
        // 横拍 4:3 照片（4000x3000）在竖屏视口 1000x1800 中未旋转时仅占 1000x750；
        // 用户旋转 90° 摆正为竖图后，应自动放大到 4/3 倍（视觉宽 1000、高 1333.33）且不超出视口
        val metrics = LightboxGeometryCalculator.calculate(
            containerWidthPx = 1000f,
            containerHeightPx = 1800f,
            intrinsicWidthPx = 4000f,
            intrinsicHeightPx = 3000f,
            rotationDegrees = 270,
            userScale = 1f
        )

        assertEquals(4f / 3f, metrics.baseFitScale, 0.001f)
        assertEquals(1000f, metrics.fittedWidthPx, 0.5f)
        assertEquals(1333.33f, metrics.fittedHeightPx, 0.5f)
        assertTrue(metrics.fittedWidthPx <= 1000.01f)
        assertTrue(metrics.fittedHeightPx <= 1800.01f)
    }

    @Test
    fun computesExactPanBoundsWhenZoomedAndSafeFallbackBeforeIntrinsicSizeLoads() {
        // 放大 2.5 倍时：视觉宽 1000*2.5 = 2500，容器宽 1000 -> 左右最大可平移 (2500 - 1000)/2 = 750
        val zoomed = LightboxGeometryCalculator.calculate(
            containerWidthPx = 1000f,
            containerHeightPx = 1800f,
            intrinsicWidthPx = 3000f,
            intrinsicHeightPx = 4000f,
            rotationDegrees = 90,
            userScale = 2.5f
        )
        assertEquals(750f, zoomed.maxPanOffsetXPx, 0.5f)
        // 视觉高 750*2.5 = 1875，容器高 1800 -> 上下最大可平移 (1875 - 1800)/2 = 37.5
        assertEquals(37.5f, zoomed.maxPanOffsetYPx, 0.5f)

        // 图片刚加载尚未拿到 intrinsicSize (0x0) 且处于 90° 时，兜底系数也必须 <= 1000/1800 防止瞬间溢出
        val loadingFallback = LightboxGeometryCalculator.calculate(
            containerWidthPx = 1000f,
            containerHeightPx = 1800f,
            intrinsicWidthPx = 0f,
            intrinsicHeightPx = 0f,
            rotationDegrees = 90,
            userScale = 1f
        )
        assertEquals(1000f / 1800f, loadingFallback.baseFitScale, 0.001f)
    }
}
