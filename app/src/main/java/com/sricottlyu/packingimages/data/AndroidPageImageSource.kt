package com.sricottlyu.packingimages.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.sricottlyu.packingimages.core.image.ExifTransformCalculator
import com.sricottlyu.packingimages.core.pdf.PageImageSource
import com.sricottlyu.packingimages.model.EncodedPageJpeg
import com.sricottlyu.packingimages.model.QualityPreset
import com.sricottlyu.packingimages.model.SelectedPhotoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * 安全打开必须存在的输入流并执行读取逻辑。
 * 注意：`BitmapFactory.decodeStream(..., inJustDecodeBounds = true)` 正常读取宽高后固定返回 `null`，
 * 因此必须仅在 `openStream()` 本身为 `null` 时抛异常，而不能对 `use { ... }` 的返回值做判空。
 */
internal object StreamDecodeHelper {
    inline fun <T> useRequiredStream(
        openStream: () -> InputStream?,
        missingStreamMessage: String,
        block: (InputStream) -> T
    ): T {
        val stream = openStream() ?: throw IllegalStateException(missingStreamMessage)
        return stream.use(block)
    }
}

/**
 * Android 平台单页图像解码、EXIF 摆正、旋转缩放与基线 JPEG 编码实现。
 *
 * 内存与兼容性保护：
 * - 先读取边界按 2 的幂次降采样解码，不透明 JPEG/HEIC 默认采用 RGB_565 节省一半内存；
 * - PNG/WebP 等可能含透明通道的图片自动铺设纯白背景，避免透明区域转 JPEG 后变黑；
 * - 同一时刻仅在内存中处理单张图片，并在 finally 中立即 recycle() 释放 native/heap 像素内存。
 */
class AndroidPageImageSource(
    context: Context
) : PageImageSource {

    private val appContext = context.applicationContext

    override suspend fun encodePage(
        item: SelectedPhotoItem,
        preset: QualityPreset
    ): EncodedPageJpeg = withContext(Dispatchers.IO) {
        val uri = Uri.parse(item.uriString)
        val resolver = appContext.contentResolver

        // 1. 读取 EXIF 方向信息
        val exifOrientation = StreamDecodeHelper.useRequiredStream(
            openStream = { resolver.openInputStream(uri) },
            missingStreamMessage = "无法打开图片，可能已被移动、删除或读取授权已过期"
        ) { input ->
            runCatching {
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        }

        // 2. 仅读取原始图像宽高与 MIME 类型（不分配像素内存；decodeStream 在此模式下正常返回 null）
        val boundsOptions = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        StreamDecodeHelper.useRequiredStream(
            openStream = { resolver.openInputStream(uri) },
            missingStreamMessage = "无法读取图片尺寸信息"
        ) { input ->
            BitmapFactory.decodeStream(input, null, boundsOptions)
        }

        val rawWidth = boundsOptions.outWidth
        val rawHeight = boundsOptions.outHeight
        if (rawWidth <= 0 || rawHeight <= 0) {
            throw IllegalStateException("图片格式不受支持或文件已损坏")
        }

        val detectedMime = (resolver.getType(uri) ?: boundsOptions.outMimeType ?: "").lowercase()
        val guaranteedOpaque = detectedMime == "image/jpeg" ||
            detectedMime == "image/jpg" ||
            detectedMime == "image/heic" ||
            detectedMime == "image/heif"

        // 3. 计算降采样率、镜像/旋转角与最终目标像素宽高
        val plan = ExifTransformCalculator.calculate(
            rawWidth = rawWidth,
            rawHeight = rawHeight,
            exifOrientation = exifOrientation,
            userRotationDegrees = item.rotationDegrees,
            maxLongEdgePx = preset.maxLongEdgePx
        )

        var decodedBitmap: Bitmap? = null
        var transformedBitmap: Bitmap? = null
        try {
            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = plan.inSampleSize
                inPreferredConfig = if (guaranteedOpaque) {
                    Bitmap.Config.RGB_565
                } else {
                    Bitmap.Config.ARGB_8888
                }
            }

            decodedBitmap = resolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, decodeOptions)
            } ?: throw IllegalStateException("图片解码失败")

            val src = decodedBitmap
            val needsWhiteBackground = src.hasAlpha()
            val needsGeometricTransform = plan.flipHorizontalFirst ||
                plan.totalRotationDegrees != 0 ||
                src.width != plan.targetWidthPx ||
                src.height != plan.targetHeightPx

            val bitmapToEncode: Bitmap = if (!needsWhiteBackground && !needsGeometricTransform) {
                src
            } else {
                val outConfig = if (needsWhiteBackground) {
                    Bitmap.Config.ARGB_8888
                } else {
                    Bitmap.Config.RGB_565
                }
                val output = Bitmap.createBitmap(plan.targetWidthPx, plan.targetHeightPx, outConfig)
                transformedBitmap = output

                val canvas = Canvas(output)
                canvas.drawColor(Color.WHITE)

                val matrix = buildCenterAlignedTransformMatrix(
                    srcWidth = src.width,
                    srcHeight = src.height,
                    flipHorizontalFirst = plan.flipHorizontalFirst,
                    totalRotationDegrees = plan.totalRotationDegrees,
                    targetWidth = plan.targetWidthPx,
                    targetHeight = plan.targetHeightPx
                )
                val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
                canvas.drawBitmap(src, matrix, paint)

                // 源位图使命结束，立即释放以降低峰值内存
                src.recycle()
                decodedBitmap = null
                output
            }

            val jpegBuffer = ByteArrayOutputStream(256 * 1024)
            val compressed = bitmapToEncode.compress(
                Bitmap.CompressFormat.JPEG,
                preset.jpegQuality,
                jpegBuffer
            )
            if (!compressed) {
                throw IllegalStateException("JPEG 图像编码失败")
            }

            EncodedPageJpeg(
                jpegBytes = jpegBuffer.toByteArray(),
                widthPx = plan.targetWidthPx,
                heightPx = plan.targetHeightPx
            )
        } catch (oom: OutOfMemoryError) {
            throw IllegalStateException("手机可用内存不足，建议将画质切换为“标准”或“高清”后重试", oom)
        } finally {
            decodedBitmap?.takeIf { !it.isRecycled }?.recycle()
            transformedBitmap?.takeIf { !it.isRecycled }?.recycle()
        }
    }

    /**
     * 以原点为中心构造精确的“可选水平镜像 -> 顺时针旋转 -> 等比缩放平移”变换矩阵。
     */
    private fun buildCenterAlignedTransformMatrix(
        srcWidth: Int,
        srcHeight: Int,
        flipHorizontalFirst: Boolean,
        totalRotationDegrees: Int,
        targetWidth: Int,
        targetHeight: Int
    ): Matrix {
        val swapsAxes = totalRotationDegrees == 90 || totalRotationDegrees == 270
        val rotatedWidth = if (swapsAxes) srcHeight else srcWidth
        val rotatedHeight = if (swapsAxes) srcWidth else srcHeight

        return Matrix().apply {
            postTranslate(-srcWidth / 2f, -srcHeight / 2f)
            if (flipHorizontalFirst) {
                postScale(-1f, 1f)
            }
            if (totalRotationDegrees != 0) {
                postRotate(totalRotationDegrees.toFloat())
            }
            postScale(
                targetWidth.toFloat() / rotatedWidth.toFloat(),
                targetHeight.toFloat() / rotatedHeight.toFloat()
            )
            postTranslate(targetWidth / 2f, targetHeight / 2f)
        }
    }
}
