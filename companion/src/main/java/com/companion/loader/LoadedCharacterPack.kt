package com.companion.loader

import android.graphics.Bitmap
import com.companion.protocol.CharacterManifest

/**
 * Decoded hand sprite pre-cropped around its visible bounds with wrist pivot offsets
 * expressed in normalized canvas coordinates (`0..1`) relative to the full `canvasSize`.
 * Eliminates any Bitmap allocation or cropping inside `onDraw()`.
 */
data class HandSprite(
    val bitmap: Bitmap,
    val offsetFromPivotLeftNorm: Float,
    val offsetFromPivotTopNorm: Float,
    val widthNorm: Float,
    val heightNorm: Float
)

/**
 * In-memory loaded character pack ready for zero-allocation rendering.
 * Caller owns lifecycle and should invoke [recycle] when replacing/releasing a pack.
 */
class LoadedCharacterPack(
    val manifest: CharacterManifest,
    val body: Bitmap,
    val eyeWhite: Bitmap? = null,
    val pupilLeft: Bitmap? = null,
    val pupilRight: Bitmap? = null,
    val exprBlink: Bitmap? = null,
    val exprAngry: Bitmap? = null,
    val exprShy: Bitmap? = null,
    val foreground: Bitmap? = null,
    val handLeft: Bitmap? = null,
    val handRight: Bitmap? = null,
    val handLeftSprite: HandSprite? = null,
    val handRightSprite: HandSprite? = null,
    val particle: Bitmap? = null
) {
    val hasEyeTracking: Boolean
        get() = eyeWhite != null && (pupilLeft != null || pupilRight != null)

    val hasBlinkOverlay: Boolean get() = exprBlink != null
    val hasAngryOverlay: Boolean get() = exprAngry != null
    val hasShyOverlay: Boolean get() = exprShy != null
    val hasForeground: Boolean get() = foreground != null
    val hasHandSprites: Boolean get() = handLeftSprite != null || handRightSprite != null
    val hasParticleSprite: Boolean get() = particle != null

    @Volatile
    var isRecycled: Boolean = false
        private set

    fun estimatedByteSize(): Int {
        val unique = HashSet<Bitmap>()
        listOfNotNull(
            body, eyeWhite, pupilLeft, pupilRight,
            exprBlink, exprAngry, exprShy, foreground,
            handLeft, handRight,
            handLeftSprite?.bitmap, handRightSprite?.bitmap,
            particle
        ).forEach { unique.add(it) }
        var total = 0
        for (bmp in unique) {
            if (!bmp.isRecycled) total += bmp.byteCount
        }
        return total
    }

    fun recycle() {
        if (isRecycled) return
        isRecycled = true
        val unique = HashSet<Bitmap>()
        listOfNotNull(
            body, eyeWhite, pupilLeft, pupilRight,
            exprBlink, exprAngry, exprShy, foreground,
            handLeft, handRight,
            handLeftSprite?.bitmap, handRightSprite?.bitmap,
            particle
        ).forEach { unique.add(it) }
        for (bmp in unique) {
            if (!bmp.isRecycled) bmp.recycle()
        }
    }
}
