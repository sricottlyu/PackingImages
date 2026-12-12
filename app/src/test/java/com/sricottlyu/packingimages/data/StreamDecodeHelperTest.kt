package com.sricottlyu.packingimages.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

class StreamDecodeHelperTest {

    @Test
    fun doesNotThrowWhenOpenedStreamBlockLegitimatelyReturnsNull() {
        // 复现 BitmapFactory.decodeStream(..., inJustDecodeBounds = true) 写入宽高后固定返回 null 的行为
        var decodedWidth = 0
        val result: Any? = StreamDecodeHelper.useRequiredStream(
            openStream = { ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)) },
            missingStreamMessage = "无法读取图片尺寸信息"
        ) { _ ->
            decodedWidth = 4000
            null
        }

        assertNull(result)
        assertEquals(4000, decodedWidth)
    }

    @Test(expected = IllegalStateException::class)
    fun throwsWhenOpenStreamReturnsNull() {
        StreamDecodeHelper.useRequiredStream<Any?>(
            openStream = { null as InputStream? },
            missingStreamMessage = "无法读取图片尺寸信息"
        ) {
            "unreachable"
        }
    }
}
