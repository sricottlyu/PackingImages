package com.sricottlyu.packingimages.model

/**
 * PDF 导出画质档位。
 *
 * @param label 界面显示短名称
 * @param description 档位说明文案
 * @param maxLongEdgePx 图片长边最大像素上限（不放大原图）
 * @param jpegQuality JPEG 编码质量（1..100）
 */
enum class QualityPreset(
    val label: String,
    val description: String,
    val maxLongEdgePx: Int,
    val jpegQuality: Int
) {
    STANDARD(
        label = "标准",
        description = "字迹锐利且体积小巧（推荐）",
        maxLongEdgePx = 2000,
        jpegQuality = 85
    ),
    HIGH(
        label = "高清",
        description = "适合密集小字与复杂实验图",
        maxLongEdgePx = 3000,
        jpegQuality = 92
    ),
    ORIGINAL(
        label = "原图",
        description = "保留原始分辨率（超大图安全限宽 6000px）",
        maxLongEdgePx = 6000,
        jpegQuality = 95
    )
}

/**
 * 编辑区中的单张已选照片条目。
 *
 * @param id 独立唯一标识（支持同一张照片多次添加并独立旋转/排序）
 * @param uriString 系统相册返回的 Content URI 字符串
 * @param rotationDegrees 用户手动叠加的顺时针旋转角度（0 / 90 / 180 / 270）
 */
data class SelectedPhotoItem(
    val id: String,
    val uriString: String,
    val rotationDegrees: Int = 0
) {
    fun rotatedClockwise(): SelectedPhotoItem =
        copy(rotationDegrees = ((rotationDegrees + 90) % 360 + 360) % 360)

    fun rotatedCounterClockwise(): SelectedPhotoItem =
        copy(rotationDegrees = ((rotationDegrees + 270) % 360 + 360) % 360)
}

/**
 * 单页图像经过 EXIF 摆正、用户旋转、缩放并编码后的标准 8-bit RGB JPEG 结果。
 */
class EncodedPageJpeg(
    val jpegBytes: ByteArray,
    val widthPx: Int,
    val heightPx: Int
)

/**
 * PDF 打包实时进度（页码从 1 开始）。
 */
data class GenerationProgress(
    val currentPage: Int,
    val totalPages: Int
)

/**
 * PDF 打包完成后的文件摘要信息。
 */
data class GeneratedPdfResult(
    val filePath: String,
    val fileName: String,
    val pageCount: Int,
    val sizeBytes: Long,
    val savedDownloadsName: String? = null
)

/**
 * 应用私有缓存目录中的单个历史 PDF 条目。
 */
data class CachedPdfItem(
    val path: String,
    val name: String,
    val sizeBytes: Long,
    val lastModifiedMillis: Long
)

/**
 * 单页照片处理异常（携带出错页码，便于向用户精准定位提示）。
 */
class PageProcessingException(
    val pageNumber: Int,
    override val message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause)
