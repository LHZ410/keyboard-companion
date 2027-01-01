package com.companion.protocol

/**
 * Strongly-typed representation of a v1 `manifest.json` character pack.
 * All anchor coordinates are normalized to `[0, 1]` relative to the square canvas (`canvasSize`).
 */
data class CharacterManifest(
    val schemaVersion: Int,
    val id: String,
    val name: String,
    val author: String = "",
    val version: String = "1.0.0",
    val canvasSize: Int = DEFAULT_CANVAS_SIZE,
    val display: DisplaySpec = DisplaySpec(),
    val layers: LayerSpec,
    val anchors: AnchorsSpec = AnchorsSpec(),
    val arm: ArmSpec = ArmSpec(),
    val particles: ParticleSpec = ParticleSpec(),
    val expressions: ExpressionSpec = ExpressionSpec()
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        const val DEFAULT_CANVAS_SIZE = 512
        const val MIN_CANVAS_SIZE = 128
        const val MAX_CANVAS_SIZE = 1024
    }
}

data class DisplaySpec(
    val baseSizeDp: Float = 68f,
    val anchorY: Float = 0.80f,
    val defaultDarkOutlineColor: Int = 0xFFDCE4F5.toInt(),
    val supportsDarkOutlineBoost: Boolean = false
)

data class LayerSpec(
    val body: String,
    val eyeWhite: String? = null,
    val pupilLeft: String? = null,
    val pupilRight: String? = null,
    val exprBlink: String? = null,
    val exprAngry: String? = null,
    val exprShy: String? = null,
    val foreground: String? = null,
    val handLeft: String? = null,
    val handRight: String? = null,
    val particle: String? = null
)

data class PointSpec(
    val x: Float,
    val y: Float
)

data class EyeAnchorSpec(
    val x: Float,
    val y: Float,
    val maxShiftX: Float = 0.024f,
    val maxShiftY: Float = 0.020f,
    val clipRx: Float = 0.068f,
    val clipRy: Float = 0.072f
)

data class HandAnchorSpec(
    val x: Float,
    val y: Float,
    val pivotX: Float = x,
    val pivotY: Float = y,
    val drawSizeScale: Float = 1.0f
)

data class AnchorsSpec(
    val eyeLeft: EyeAnchorSpec = EyeAnchorSpec(x = 0.38f, y = 0.49f),
    val eyeRight: EyeAnchorSpec = EyeAnchorSpec(x = 0.62f, y = 0.49f),
    val shoulderLeft: PointSpec = PointSpec(x = 0.34f, y = 0.72f),
    val shoulderRight: PointSpec = PointSpec(x = 0.66f, y = 0.72f),
    val handRestLeft: HandAnchorSpec = HandAnchorSpec(x = 0.34f, y = 0.86f, pivotX = 0.34f, pivotY = 0.83f),
    val handRestRight: HandAnchorSpec = HandAnchorSpec(x = 0.66f, y = 0.86f, pivotX = 0.66f, pivotY = 0.83f),
    val sweatOriginLeft: PointSpec = PointSpec(x = 0.19f, y = 0.35f),
    val sweatOriginRight: PointSpec = PointSpec(x = 0.81f, y = 0.35f),
    val comboAnchor: PointSpec = PointSpec(x = 0.10f, y = 0.24f)
)

data class ArmSpec(
    val leftColor: Int = 0xFFFFE8DA.toInt(),
    val rightColor: Int = 0xFFFFE8DA.toInt(),
    val leftSleeveColor: Int? = null,
    val rightSleeveColor: Int? = null,
    val outlineColor: Int = 0xFF3A2C34.toInt(),
    val strokeDp: Float = 7.0f,
    val outlineWidthDp: Float = 1.4f,
    val restLengthDp: Float = 24.0f
)

data class ParticleSpec(
    val primaryTint: Int = 0xFFFFD056.toInt(),
    val secondaryTint: Int = 0xFF8AB4FF.toInt(),
    val sizeDp: Float = 14.0f,
    val useOriginalColors: Boolean = true
)

data class ExpressionSpec(
    val hideBaseEyesOnBlink: Boolean = true,
    val hideBaseEyesOnAngry: Boolean = true,
    val hideBaseEyesOnShy: Boolean = false,
    val hideArmsOnShy: Boolean = true
)
