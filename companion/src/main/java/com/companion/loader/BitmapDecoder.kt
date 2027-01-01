package com.companion.loader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.companion.protocol.HandAnchorSpec

internal object BitmapDecoder {

    /**
     * Decodes an image byte array with dimension guards and power-of-2 downsampling.
     */
    fun decodeSafe(bytes: ByteArray, config: PackLoaderConfig): Bitmap? {
        if (bytes.isEmpty() || bytes.size.toLong() > config.maxFileSizeBytes) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) return null
        if (rawW > config.maxImageDimension || rawH > config.maxImageDimension) return null

        val sample = computeInSampleSize(rawW, rawH, config.targetDecodeSizePx)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inScaled = false
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    /**
     * Crops a full-canvas hand layer down to its non-transparent bounding box and records
     * its offset relative to the wrist pivot in normalized `[0, 1]` coordinates.
     */
    fun extractHandSprite(source: Bitmap?, anchor: HandAnchorSpec): HandSprite? {
        if (source == null || source.isRecycled) return null
        val w = source.width
        val h = source.height
        if (w <= 0 || h <= 0) return null

        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        for (y in 0 until h) {
            val rowOff = y * w
            for (x in 0 until w) {
                val alpha = (pixels[rowOff + x] ushr 24) and 0xFF
                if (alpha > 8) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < minX || maxY < minY) return null

        // Small 1px safety pad for bilinear filtering when rotating
        minX = (minX - 1).coerceAtLeast(0)
        minY = (minY - 1).coerceAtLeast(0)
        maxX = (maxX + 1).coerceAtMost(w - 1)
        maxY = (maxY + 1).coerceAtMost(h - 1)

        val cropW = maxX - minX + 1
        val cropH = maxY - minY + 1
        val cropped = Bitmap.createBitmap(source, minX, minY, cropW, cropH)

        val wf = w.toFloat()
        val hf = h.toFloat()
        return HandSprite(
            bitmap = cropped,
            offsetFromPivotLeftNorm = (minX / wf) - anchor.pivotX,
            offsetFromPivotTopNorm = (minY / hf) - anchor.pivotY,
            widthNorm = cropW / wf,
            heightNorm = cropH / hf
        )
    }

    private fun computeInSampleSize(rawW: Int, rawH: Int, targetPx: Int): Int {
        if (targetPx <= 0) return 1
        var sample = 1
        val maxDim = maxOf(rawW, rawH)
        while ((maxDim / (sample * 2)) >= targetPx) {
            sample *= 2
        }
        return sample
    }
}
