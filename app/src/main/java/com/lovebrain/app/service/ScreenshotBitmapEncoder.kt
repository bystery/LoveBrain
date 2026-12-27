package com.lovebrain.app.service

import android.graphics.Bitmap
import com.lovebrain.app.domain.CapturePolicy
import kotlinx.coroutines.CancellationException
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

/**
 * 截屏位图下采样、RGBA 平面拷贝与 JPEG 编码共享工具（供无障碍快速截屏与 MediaProjection 单次截屏复用）。
 */
internal object ScreenshotBitmapEncoder {

    /** 下采样后截图长边上限（匹配 PrivateMediaStore 聊天图规格，消除 2K/4K 屏双解码峰值与超 4MB 失败） */
    const val MAX_LONG_EDGE_PX = 1280

    private const val RGBA_BYTES_PER_PIXEL = 4

    /** JPEG 主压缩质量；若极端高分画面仍超过 3.5MB 则逐档压缩以稳定落在 4MB 聊天图上限内 */
    private const val JPEG_QUALITY_PRIMARY = 82
    private val JPEG_QUALITY_FALLBACKS = intArrayOf(72, 62, 52)
    private const val SAFE_MAX_BYTES = 3_500_000

    sealed interface JpegResult {
        data class Encoded(val bytes: ByteArray) : JpegResult
        data class Failed(val reason: String, val userMessage: String) : JpegResult
    }

    /**
     * 将 `ImageReader` 的 `RGBA_8888` 平面按行紧密打包为连续的 `width * height * 4` 字节数组。
     * 即使最后一行**没有**尾部 `rowPadding`（满足 `remaining >= (height - 1) * rowStride + width * 4`），
     * 也可安全完成裁剪而不会越界或产生右侧黑边/花屏。
     */
    internal fun packRgbaRows(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        pixelStride: Int,
        rowStride: Int
    ): ByteArray {
        require(width > 0 && height > 0) { "bitmap dimensions must be positive" }
        require(pixelStride == RGBA_BYTES_PER_PIXEL) { "expected RGBA_8888 pixelStride=4, got $pixelStride" }
        val rowBytes = width * RGBA_BYTES_PER_PIXEL
        require(rowStride >= rowBytes) { "invalid rowStride=$rowStride for rowBytes=$rowBytes" }
        val dup = buffer.duplicate().apply { rewind() }
        val requiredBytes = (height - 1) * rowStride + rowBytes
        require(dup.remaining() >= requiredBytes) {
            "RGBA buffer too short: remaining=${dup.remaining()} required=$requiredBytes"
        }
        val packed = ByteArray(rowBytes * height)
        if (rowStride == rowBytes) {
            dup.get(packed, 0, packed.size)
            return packed
        }
        for (row in 0 until height) {
            dup.position(row * rowStride)
            dup.get(packed, row * rowBytes, rowBytes)
        }
        return packed
    }

    /**
     * 从 `ImageReader` 的 `RGBA_8888` 平面拷贝像素为软件 [Bitmap]，自动裁剪 `rowStride` 尾部对齐填充，
     * 不要求最后一行携带尾部填充。调用方负责在拷贝完成后立即关闭 `Image`。
     */
    fun copyRgbaBufferToBitmap(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        pixelStride: Int,
        rowStride: Int
    ): Bitmap {
        val packed = packRgbaRows(
            buffer = buffer,
            width = width,
            height = height,
            pixelStride = pixelStride,
            rowStride = rowStride
        )
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(packed))
        return bitmap
    }

    /**
     * 若软件位图长边 > [MAX_LONG_EDGE_PX]，按比例下采样至 <= 1280px 并返回新图（由调用方回收原图）。
     * 仅供无障碍快速截屏（[CopyCaptureService] 拿到的就是原分辨率软件位图）使用；
     * MediaProjection 单次截屏在 [MediaProjectionCaptureService.fitCaptureSize] 已于 VirtualDisplay 层同比降采样，
     * 不再走这里。
     */
    fun downscaleSoftwareBitmapIfNeeded(source: Bitmap): Bitmap {
        val longEdge = maxOf(source.width, source.height)
        if (longEdge <= MAX_LONG_EDGE_PX) return source
        val scale = MAX_LONG_EDGE_PX.toDouble() / longEdge.toDouble()
        val targetWidth = (source.width * scale).toInt().coerceAtLeast(1)
        val targetHeight = (source.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true)
    }

    fun encodeSoftwareBitmapToJpeg(
        bitmap: Bitmap,
        isCancelled: () -> Boolean
    ): JpegResult {
        if (isCancelled()) {
            throw CancellationException("Screenshot cancelled before primary JPEG encode")
        }
        val primary = compressJpeg(bitmap, JPEG_QUALITY_PRIMARY)
        if (primary.isNotEmpty() && primary.size <= SAFE_MAX_BYTES) {
            return JpegResult.Encoded(primary)
        }
        var encoded = primary
        for (quality in JPEG_QUALITY_FALLBACKS) {
            if (isCancelled()) {
                throw CancellationException("Screenshot cancelled during JPEG fallback encode")
            }
            val candidate = compressJpeg(bitmap, quality)
            if (candidate.isEmpty()) {
                return JpegResult.Failed(
                    reason = CapturePolicy.REASON_CAPTURE_FAILED,
                    userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_CAPTURE_FAILED)
                )
            }
            encoded = candidate
            if (candidate.size <= SAFE_MAX_BYTES) {
                return JpegResult.Encoded(candidate)
            }
        }
        return if (encoded.isNotEmpty()) {
            JpegResult.Encoded(encoded)
        } else {
            JpegResult.Failed(
                reason = CapturePolicy.REASON_CAPTURE_FAILED,
                userMessage = CapturePolicy.denyReasonToUserMessage(CapturePolicy.REASON_CAPTURE_FAILED)
            )
        }
    }

    private fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray =
        ByteArrayOutputStream().use { out ->
            val ok = bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (ok) out.toByteArray() else ByteArray(0)
        }
}
