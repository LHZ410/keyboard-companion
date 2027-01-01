package com.companion.protocol

import org.json.JSONException
import org.json.JSONObject

sealed class ManifestParseResult {
    data class Success(val manifest: CharacterManifest) : ManifestParseResult()
    data class Error(val reason: String) : ManifestParseResult()
}

/**
 * Pure-Kotlin parser and validator for v1 `manifest.json` character packs.
 * Uses `org.json.JSONObject` and pure hex color parsing so it runs cleanly in JVM unit tests
 * without Android framework mocking.
 */
object ManifestParser {

    private val VALID_ID_REGEX = Regex("^[a-z0-9_-]{1,64}$")

    fun parse(jsonText: String): ManifestParseResult {
        val root = try {
            JSONObject(jsonText)
        } catch (e: JSONException) {
            return ManifestParseResult.Error("Invalid JSON: ${e.message}")
        }

        val schemaVersion = root.optInt("schemaVersion", -1)
        if (schemaVersion != CharacterManifest.CURRENT_SCHEMA_VERSION) {
            return ManifestParseResult.Error(
                "Unsupported schemaVersion=$schemaVersion (expected ${CharacterManifest.CURRENT_SCHEMA_VERSION})"
            )
        }

        val id = root.optString("id", "").trim()
        if (!VALID_ID_REGEX.matches(id)) {
            return ManifestParseResult.Error("Invalid pack id='$id' (must match ${VALID_ID_REGEX.pattern})")
        }

        val name = root.optString("name", "").trim()
        if (name.isEmpty()) {
            return ManifestParseResult.Error("Missing required field: name")
        }

        val canvasSize = root.optInt("canvasSize", CharacterManifest.DEFAULT_CANVAS_SIZE)
        if (canvasSize !in CharacterManifest.MIN_CANVAS_SIZE..CharacterManifest.MAX_CANVAS_SIZE) {
            return ManifestParseResult.Error(
                "canvasSize=$canvasSize out of range (${CharacterManifest.MIN_CANVAS_SIZE}..${CharacterManifest.MAX_CANVAS_SIZE})"
            )
        }

        val layersObj = root.optJSONObject("layers")
            ?: return ManifestParseResult.Error("Missing required object: layers")

        val bodyFile = layersObj.optString("body", "").trim()
        if (!isSafeRelativeFileName(bodyFile)) {
            return ManifestParseResult.Error("Invalid or unsafe layers.body='$bodyFile'")
        }

        fun optSafeFile(key: String): Result<String?> {
            if (!layersObj.has(key) || layersObj.isNull(key)) return Result.success(null)
            val raw = layersObj.optString(key, "").trim()
            if (raw.isEmpty()) return Result.success(null)
            if (!isSafeRelativeFileName(raw)) {
                return Result.failure(IllegalArgumentException("Invalid or unsafe layers.$key='$raw'"))
            }
            return Result.success(raw)
        }

        val layers = try {
            LayerSpec(
                body = bodyFile,
                eyeWhite = optSafeFile("eyeWhite").getOrThrow(),
                pupilLeft = optSafeFile("pupilLeft").getOrThrow(),
                pupilRight = optSafeFile("pupilRight").getOrThrow(),
                exprBlink = optSafeFile("exprBlink").getOrThrow(),
                exprAngry = optSafeFile("exprAngry").getOrThrow(),
                exprShy = optSafeFile("exprShy").getOrThrow(),
                foreground = optSafeFile("foreground").getOrThrow(),
                handLeft = optSafeFile("handLeft").getOrThrow(),
                handRight = optSafeFile("handRight").getOrThrow(),
                particle = optSafeFile("particle").getOrThrow()
            )
        } catch (e: IllegalArgumentException) {
            return ManifestParseResult.Error(e.message ?: "Unsafe layer filename")
        }

        val display = parseDisplay(root.optJSONObject("display"))
        val anchors = parseAnchors(root.optJSONObject("anchors"))
        val arm = parseArm(root.optJSONObject("arm"))
        val particles = parseParticles(root.optJSONObject("particles"))
        val expressions = parseExpressions(root.optJSONObject("expressions"))

        return ManifestParseResult.Success(
            CharacterManifest(
                schemaVersion = schemaVersion,
                id = id,
                name = name,
                author = root.optString("author", "").trim(),
                version = root.optString("version", "1.0.0").trim().ifEmpty { "1.0.0" },
                canvasSize = canvasSize,
                display = display,
                layers = layers,
                anchors = anchors,
                arm = arm,
                particles = particles,
                expressions = expressions
            )
        )
    }

    /**
     * Strictly rejects path traversal (`..`), directory separators, null bytes, and empty names.
     */
    fun isSafeRelativeFileName(name: String): Boolean {
        if (name.isEmpty() || name.length > 128) return false
        if (name.contains('\u0000') || name.contains('/') || name.contains('\\')) return false
        if (name == "." || name == ".." || name.contains("..")) return false
        return true
    }

    /**
     * Pure-Kotlin ARGB hex parser supporting `#RRGGBB` and `#AARRGGBB`.
     */
    fun parseHexColor(raw: String?, fallback: Int): Int {
        if (raw == null) return fallback
        val s = raw.trim()
        if (!s.startsWith("#")) return fallback
        val hex = s.substring(1)
        return try {
            when (hex.length) {
                6 -> (0xFF000000L or hex.toLong(16)).toInt()
                8 -> hex.toLong(16).toInt()
                else -> fallback
            }
        } catch (_: NumberFormatException) {
            fallback
        }
    }

    private fun JSONObject.optNorm(key: String, default: Float): Float {
        val v = optDouble(key, default.toDouble())
        if (v.isNaN() || v.isInfinite()) return default
        return v.toFloat().coerceIn(0f, 1f)
    }

    private fun JSONObject.optPositiveFloat(key: String, default: Float, maxVal: Float): Float {
        val v = optDouble(key, default.toDouble())
        if (v.isNaN() || v.isInfinite() || v <= 0.0) return default
        return v.toFloat().coerceAtMost(maxVal)
    }

    private fun parseDisplay(obj: JSONObject?): DisplaySpec {
        val def = DisplaySpec()
        if (obj == null) return def
        return DisplaySpec(
            baseSizeDp = obj.optPositiveFloat("baseSizeDp", def.baseSizeDp, 240f),
            anchorY = obj.optNorm("anchorY", def.anchorY),
            defaultDarkOutlineColor = parseHexColor(
                obj.optString("defaultDarkOutlineColor", ""),
                def.defaultDarkOutlineColor
            ),
            supportsDarkOutlineBoost = obj.optBoolean("supportsDarkOutlineBoost", def.supportsDarkOutlineBoost)
        )
    }

    private fun parsePoint(obj: JSONObject?, default: PointSpec): PointSpec {
        if (obj == null) return default
        return PointSpec(
            x = obj.optNorm("x", default.x),
            y = obj.optNorm("y", default.y)
        )
    }

    private fun parseEye(obj: JSONObject?, default: EyeAnchorSpec): EyeAnchorSpec {
        if (obj == null) return default
        return EyeAnchorSpec(
            x = obj.optNorm("x", default.x),
            y = obj.optNorm("y", default.y),
            maxShiftX = obj.optNorm("maxShiftX", default.maxShiftX),
            maxShiftY = obj.optNorm("maxShiftY", default.maxShiftY),
            clipRx = obj.optNorm("clipRx", default.clipRx),
            clipRy = obj.optNorm("clipRy", default.clipRy)
        )
    }

    private fun parseHand(obj: JSONObject?, default: HandAnchorSpec): HandAnchorSpec {
        if (obj == null) return default
        val x = obj.optNorm("x", default.x)
        val y = obj.optNorm("y", default.y)
        return HandAnchorSpec(
            x = x,
            y = y,
            pivotX = obj.optNorm("pivotX", default.pivotX),
            pivotY = obj.optNorm("pivotY", default.pivotY),
            drawSizeScale = obj.optPositiveFloat("drawSizeScale", default.drawSizeScale, 4f)
        )
    }

    private fun parseAnchors(obj: JSONObject?): AnchorsSpec {
        val def = AnchorsSpec()
        if (obj == null) return def
        return AnchorsSpec(
            eyeLeft = parseEye(obj.optJSONObject("eyeLeft"), def.eyeLeft),
            eyeRight = parseEye(obj.optJSONObject("eyeRight"), def.eyeRight),
            shoulderLeft = parsePoint(obj.optJSONObject("shoulderLeft"), def.shoulderLeft),
            shoulderRight = parsePoint(obj.optJSONObject("shoulderRight"), def.shoulderRight),
            handRestLeft = parseHand(obj.optJSONObject("handRestLeft"), def.handRestLeft),
            handRestRight = parseHand(obj.optJSONObject("handRestRight"), def.handRestRight),
            sweatOriginLeft = parsePoint(obj.optJSONObject("sweatOriginLeft"), def.sweatOriginLeft),
            sweatOriginRight = parsePoint(obj.optJSONObject("sweatOriginRight"), def.sweatOriginRight),
            comboAnchor = parsePoint(obj.optJSONObject("comboAnchor"), def.comboAnchor)
        )
    }

    private fun parseArm(obj: JSONObject?): ArmSpec {
        val def = ArmSpec()
        if (obj == null) return def
        val leftSleeve = if (obj.has("leftSleeveColor") && !obj.isNull("leftSleeveColor")) {
            parseHexColor(obj.optString("leftSleeveColor", ""), 0).takeIf { it != 0 }
        } else {
            null
        }
        val rightSleeve = if (obj.has("rightSleeveColor") && !obj.isNull("rightSleeveColor")) {
            parseHexColor(obj.optString("rightSleeveColor", ""), 0).takeIf { it != 0 }
        } else {
            null
        }
        return ArmSpec(
            leftColor = parseHexColor(obj.optString("leftColor", ""), def.leftColor),
            rightColor = parseHexColor(obj.optString("rightColor", ""), def.rightColor),
            leftSleeveColor = leftSleeve,
            rightSleeveColor = rightSleeve,
            outlineColor = parseHexColor(obj.optString("outlineColor", ""), def.outlineColor),
            strokeDp = obj.optPositiveFloat("strokeDp", def.strokeDp, 40f),
            outlineWidthDp = obj.optDouble("outlineWidthDp", def.outlineWidthDp.toDouble())
                .takeIf { !it.isNaN() && !it.isInfinite() && it >= 0.0 }
                ?.toFloat()
                ?.coerceAtMost(12f)
                ?: def.outlineWidthDp,
            restLengthDp = obj.optPositiveFloat("restLengthDp", def.restLengthDp, 120f)
        )
    }

    private fun parseParticles(obj: JSONObject?): ParticleSpec {
        val def = ParticleSpec()
        if (obj == null) return def
        return ParticleSpec(
            primaryTint = parseHexColor(obj.optString("primaryTint", ""), def.primaryTint),
            secondaryTint = parseHexColor(obj.optString("secondaryTint", ""), def.secondaryTint),
            sizeDp = obj.optPositiveFloat("sizeDp", def.sizeDp, 64f),
            useOriginalColors = obj.optBoolean("useOriginalColors", def.useOriginalColors)
        )
    }

    private fun parseExpressions(obj: JSONObject?): ExpressionSpec {
        val def = ExpressionSpec()
        if (obj == null) return def
        return ExpressionSpec(
            hideBaseEyesOnBlink = obj.optBoolean("hideBaseEyesOnBlink", def.hideBaseEyesOnBlink),
            hideBaseEyesOnAngry = obj.optBoolean("hideBaseEyesOnAngry", def.hideBaseEyesOnAngry),
            hideBaseEyesOnShy = obj.optBoolean("hideBaseEyesOnShy", def.hideBaseEyesOnShy),
            hideArmsOnShy = obj.optBoolean("hideArmsOnShy", def.hideArmsOnShy)
        )
    }
}
