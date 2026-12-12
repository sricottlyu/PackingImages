package com.sricottlyu.packingimages.core.image

import androidx.exifinterface.media.ExifInterface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExifTransformCalculatorTest {

    @Test
    fun combinesExifAndUserRotationDimensionsCorrectly() {
        // 典型手机竖拍原图：像素横向存储 4000x3000，EXIF 标记 ROTATE_90
        val portraitPlan = ExifTransformCalculator.calculate(
            rawWidth = 4000,
            rawHeight = 3000,
            exifOrientation = ExifInterface.ORIENTATION_ROTATE_90,
            userRotationDegrees = 0,
            maxLongEdgePx = 2000
        )
        assertEquals(90, portraitPlan.totalRotationDegrees)
        assertFalse(portraitPlan.flipHorizontalFirst)
        assertEquals(1500, portraitPlan.targetWidthPx)
        assertEquals(2000, portraitPlan.targetHeightPx)

        // 用户在此基础上再顺时针旋转 90° -> 总计 180°，应变为横向 2000x1500
        val rotatedLandscapePlan = ExifTransformCalculator.calculate(
            rawWidth = 4000,
            rawHeight = 3000,
            exifOrientation = ExifInterface.ORIENTATION_ROTATE_90,
            userRotationDegrees = 90,
            maxLongEdgePx = 2000
        )
        assertEquals(180, rotatedLandscapePlan.totalRotationDegrees)
        assertEquals(2000, rotatedLandscapePlan.targetWidthPx)
        assertEquals(1500, rotatedLandscapePlan.targetHeightPx)

        // EXIF TRANSPOSE（水平镜像 + 旋转）测试
        val transposePlan = ExifTransformCalculator.calculate(
            rawWidth = 4000,
            rawHeight = 3000,
            exifOrientation = ExifInterface.ORIENTATION_TRANSPOSE,
            userRotationDegrees = 0,
            maxLongEdgePx = 2000
        )
        assertTrue(transposePlan.flipHorizontalFirst)
        assertEquals(1500, transposePlan.targetWidthPx)
        assertEquals(2000, transposePlan.targetHeightPx)
    }

    @Test
    fun computesPowerOfTwoInSampleSizeAndNeverUpscalesSmallImages() {
        val smallPlan = ExifTransformCalculator.calculate(
            rawWidth = 1200,
            rawHeight = 900,
            exifOrientation = ExifInterface.ORIENTATION_NORMAL,
            userRotationDegrees = 0,
            maxLongEdgePx = 2000
        )
        assertEquals(1, smallPlan.inSampleSize)
        assertEquals(1200, smallPlan.targetWidthPx)
        assertEquals(900, smallPlan.targetHeightPx)

        val hugePlan = ExifTransformCalculator.calculate(
            rawWidth = 8000,
            rawHeight = 6000,
            exifOrientation = ExifInterface.ORIENTATION_NORMAL,
            userRotationDegrees = 0,
            maxLongEdgePx = 2000
        )
        assertEquals(4, hugePlan.inSampleSize)
        assertEquals(2000, hugePlan.targetWidthPx)
        assertEquals(1500, hugePlan.targetHeightPx)
    }
}
