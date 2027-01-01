package com.companion.render

import com.companion.protocol.CompanionAnchorPosition
import com.companion.protocol.DisplaySpec
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

data class FloatRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f
}

data class FloatPoint(val x: Float, val y: Float)

/**
 * Pure-Kotlin geometry math matching `keyboard_companion_spec.md` §4.2.
 * Shared by `CompanionOverlayView` and JVM unit tests.
 */
object CompanionGeometry {

    /**
     * Computes the square render rect aligned flush on `anchorLineY` (`keyboardPane.top`).
     * When [horizontalFraction] (`0f..1f`) is provided, places the character freely between
     * [dragMarginPx] on the left and `overlayWidth - dragMarginPx - sizePx` on the right.
     */
    fun computeRenderRect(
        overlayWidth: Float,
        anchorLineY: Float,
        position: CompanionAnchorPosition,
        display: DisplaySpec,
        density: Float,
        scale: Float,
        edgeMarginPx: Float,
        horizontalFraction: Float? = null,
        dragMarginPx: Float = edgeMarginPx
    ): FloatRect {
        val sizePx = display.baseSizeDp * density * scale
        val left = when {
            position == CompanionAnchorPosition.OFF -> overlayWidth - edgeMarginPx - sizePx
            horizontalFraction != null -> {
                val minL = dragMarginPx
                val maxL = (overlayWidth - dragMarginPx - sizePx).coerceAtLeast(minL)
                minL + horizontalFraction.coerceIn(0f, 1f) * (maxL - minL)
            }
            position == CompanionAnchorPosition.TOP_LEFT -> edgeMarginPx
            else -> overlayWidth - edgeMarginPx - sizePx
        }
        val top = anchorLineY - display.anchorY * sizePx
        return FloatRect(
            left = left,
            top = top,
            right = left + sizePx,
            bottom = top + sizePx
        )
    }

    /**
     * Converts a desired left pixel coordinate back into a clamped `[0f, 1f]` drag fraction.
     */
    fun leftToHorizontalFraction(
        leftPx: Float,
        overlayWidth: Float,
        sizePx: Float,
        dragMarginPx: Float
    ): Float {
        val minL = dragMarginPx
        val maxL = (overlayWidth - dragMarginPx - sizePx).coerceAtLeast(minL)
        val span = maxL - minL
        if (span <= 0.001f) return 0.5f
        return ((leftPx - minL) / span).coerceIn(0f, 1f)
    }

    /**
     * Computes the quadratic Bezier control point for the elastic whip retraction curve.
     */
    fun computeWhipControlPoint(
        anchorX: Float,
        anchorY: Float,
        tipX: Float,
        tipY: Float,
        retractProgress: Float,
        whipSign: Float,
        maxBendPx: Float
    ): FloatPoint {
        val t = retractProgress.coerceIn(0f, 1f)
        val bendEnvelope = sin(t * PI).toFloat()
        val dx = tipX - anchorX
        val dy = tipY - anchorY
        val len = maxOf(1f, hypot(dx, dy))
        val nx = -dy / len
        val ny = dx / len
        val bendPx = min(maxBendPx, len * 0.22f) * bendEnvelope * whipSign
        return FloatPoint(
            x = (anchorX + tipX) * 0.5f + nx * bendPx,
            y = (anchorY + tipY) * 0.5f + ny * bendPx
        )
    }

    /**
     * Computes clockwise rotation angle (degrees) for a hand sprite whose neutral art
     * orientation points straight downward (`+Y`, i.e., `90°`).
     */
    fun computeHandRotationDeg(tangentX: Float, tangentY: Float): Float {
        if (absTiny(tangentX) && absTiny(tangentY)) return 0f
        return (atan2(tangentY.toDouble(), tangentX.toDouble()) * 180.0 / PI).toFloat() - 90f
    }

    private fun absTiny(v: Float): Boolean = v > -0.0001f && v < 0.0001f
}
