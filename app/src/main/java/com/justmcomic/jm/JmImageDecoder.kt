package com.justmcomic.jm

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import java.io.ByteArrayOutputStream

/**
 * Strip copy coordinates computed for image descrambling.
 */
data class StripSlice(
    val srcY: Int,
    val dstY: Int,
    val height: Int,
)

/**
 * JMComic image descrambling utilities (strip calculation and Android [Bitmap] reconstruction).
 */
object JmImageDecoder {

    /**
     * Calculates the number of vertical strips to unshuffle (`0` means no descrambling needed).
     */
    fun calculateSplitCount(scrambleId: Int, photoId: Int, filenameWithoutExt: String): Int {
        if (photoId < scrambleId) return 0
        if (photoId < JmConstants.SCRAMBLE_268850) return 10

        val modBase = if (photoId < JmConstants.SCRAMBLE_421926) 10 else 8
        val hash = JmCrypto.md5Hex("$photoId$filenameWithoutExt")
        val lastCharCode = hash.last().code
        return (lastCharCode % modBase) * 2 + 2
    }

    /**
     * Calculates the split count directly from an image URL (strips query/fragment; returns `0` for `.gif`).
     */
    fun calculateSplitCountByUrl(scrambleId: Int?, imageUrl: String): Int {
        if (scrambleId == null) return 0
        val cleanPath = imageUrl.substringBefore('?').substringBefore('#')
        if (cleanPath.endsWith(".gif", ignoreCase = true)) return 0

        val photoId = JmTextParser.parseToJmId(cleanPath).toInt()
        val fileNameWithExt = cleanPath.substringAfterLast('/')
        val filenameWithoutExt = fileNameWithExt.substringBeforeLast('.', fileNameWithExt)
        return calculateSplitCount(scrambleId, photoId, filenameWithoutExt)
    }

    /**
     * Calculates the split count from a [JmImageDetail].
     */
    fun calculateSplitCount(detail: JmImageDetail): Int {
        if (detail.isGif) return 0
        return calculateSplitCount(
            scrambleId = detail.scrambleId.toInt(),
            photoId = detail.photoId.toInt(),
            filenameWithoutExt = detail.filenameWithoutSuffix,
        )
    }

    /**
     * Computes exact strip copy geometry matching Python's `JmImageTool.decode_image`.
     */
    fun computeStripSlices(height: Int, num: Int): List<StripSlice> {
        if (num <= 0 || height <= 0) return emptyList()
        val over = height % num
        val baseMove = height / num
        return List(num) { i ->
            val srcY = height - (baseMove * (i + 1)) - over
            val dstY = if (i == 0) 0 else baseMove * i + over
            val sliceHeight = if (i == 0) baseMove + over else baseMove
            StripSlice(srcY = srcY, dstY = dstY, height = sliceHeight)
        }
    }

    /**
     * Reconstructs a descrambled [Bitmap] from [source]. Returns [source] directly when `num <= 0`.
     */
    fun decodeBitmap(source: Bitmap, num: Int): Bitmap {
        if (num <= 0) return source
        val width = source.width
        val height = source.height
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val srcRect = Rect()
        val dstRect = Rect()
        for (slice in computeStripSlices(height, num)) {
            srcRect.set(0, slice.srcY, width, slice.srcY + slice.height)
            dstRect.set(0, slice.dstY, width, slice.dstY + slice.height)
            canvas.drawBitmap(source, srcRect, dstRect, null)
        }
        return output
    }

    /**
     * Decodes raw image bytes into an unshuffled [Bitmap].
     */
    fun decodeBytesToBitmap(bytes: ByteArray, num: Int): Bitmap {
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: throw JmException("无法解码图片字节数据 (size=${bytes.size})")
        if (num <= 0) return src
        return try {
            decodeBitmap(src, num)
        } finally {
            src.recycle()
        }
    }

    /**
     * Decodes raw image bytes and returns descrambled encoded bytes.
     * When `num <= 0`, returns [bytes] untouched without re-encoding.
     */
    fun decodeImageBytes(
        bytes: ByteArray,
        num: Int,
        @Suppress("DEPRECATION")
        outputFormat: Bitmap.CompressFormat = Bitmap.CompressFormat.PNG,
        quality: Int = 95,
    ): ByteArray {
        if (num <= 0) return bytes
        val decoded = decodeBytesToBitmap(bytes, num)
        return try {
            ByteArrayOutputStream().use { out ->
                decoded.compress(outputFormat, quality, out)
                out.toByteArray()
            }
        } finally {
            decoded.recycle()
        }
    }
}
