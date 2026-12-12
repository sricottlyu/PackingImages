package com.sricottlyu.packingimages.core.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class A4LayoutCalculatorTest {

    @Test
    fun selectsPortraitA4AndMaximizesWidthForTall3By4Photo() {
        val placement = A4LayoutCalculator.calculate(imageWidthPx = 1500, imageHeightPx = 2000)

        assertEquals(595.28f, placement.pageWidthPt, 0.01f)
        assertEquals(841.89f, placement.pageHeightPt, 0.01f)
        // 可绘制宽度 = 595.28 - 48 = 547.28
        assertEquals(547.28f, placement.drawWidthPt, 0.01f)
        assertEquals(24.0f, placement.offsetXPt, 0.01f)
        // 保持 3:4 比例
        assertEquals(0.75f, placement.drawWidthPt / placement.drawHeightPt, 0.0001f)
        // 上下居中且白边 >= 24pt
        assertTrue(placement.offsetYPt >= 24.0f)
        val topMargin = placement.pageHeightPt - placement.offsetYPt - placement.drawHeightPt
        assertEquals(placement.offsetYPt, topMargin, 0.01f)
    }

    @Test
    fun selectsPortraitA4AndMaximizesHeightForVeryNarrowPhoto() {
        val placement = A4LayoutCalculator.calculate(imageWidthPx = 1000, imageHeightPx = 2000)

        assertEquals(595.28f, placement.pageWidthPt, 0.01f)
        assertEquals(841.89f, placement.pageHeightPt, 0.01f)
        // 可绘制高度 = 841.89 - 48 = 793.89
        assertEquals(793.89f, placement.drawHeightPt, 0.01f)
        assertEquals(24.0f, placement.offsetYPt, 0.01f)
        assertEquals(0.5f, placement.drawWidthPt / placement.drawHeightPt, 0.0001f)
        assertTrue(placement.offsetXPt >= 24.0f)
        val rightMargin = placement.pageWidthPt - placement.offsetXPt - placement.drawWidthPt
        assertEquals(placement.offsetXPt, rightMargin, 0.01f)
    }

    @Test
    fun selectsLandscapeA4ForWidePhoto() {
        val placement = A4LayoutCalculator.calculate(imageWidthPx = 2000, imageHeightPx = 1500)

        assertEquals(841.89f, placement.pageWidthPt, 0.01f)
        assertEquals(595.28f, placement.pageHeightPt, 0.01f)
        assertEquals(547.28f, placement.drawHeightPt, 0.01f)
        assertEquals(24.0f, placement.offsetYPt, 0.01f)
        assertEquals(4f / 3f, placement.drawWidthPt / placement.drawHeightPt, 0.0001f)
        assertTrue(placement.offsetXPt >= 24.0f)
        val rightMargin = placement.pageWidthPt - placement.offsetXPt - placement.drawWidthPt
        assertEquals(placement.offsetXPt, rightMargin, 0.01f)
    }

    @Test
    fun selectsPortraitA4ForSquarePhoto() {
        val placement = A4LayoutCalculator.calculate(imageWidthPx = 1200, imageHeightPx = 1200)

        assertEquals(595.28f, placement.pageWidthPt, 0.01f)
        assertEquals(841.89f, placement.pageHeightPt, 0.01f)
        assertEquals(547.28f, placement.drawWidthPt, 0.01f)
        assertEquals(547.28f, placement.drawHeightPt, 0.01f)
        assertEquals(24.0f, placement.offsetXPt, 0.01f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveImageDimensions() {
        A4LayoutCalculator.calculate(imageWidthPx = 0, imageHeightPx = 1000)
    }
}
