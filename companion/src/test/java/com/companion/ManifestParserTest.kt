package com.companion

import com.companion.protocol.CharacterManifest
import com.companion.protocol.ManifestParseResult
import com.companion.protocol.ManifestParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ManifestParserTest {

    @Test
    fun parsesBundledPlaceholderManifest() {
        val candidates = listOf(
            File("src/main/assets/companions/template_placeholder/manifest.json"),
            File("companion/src/main/assets/companions/template_placeholder/manifest.json")
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("Could not locate template_placeholder/manifest.json from ${File(".").absolutePath}")

        val res = ManifestParser.parse(file.readText(Charsets.UTF_8))
        assertTrue("Expected Success, got $res", res is ManifestParseResult.Success)
        val m = (res as ManifestParseResult.Success).manifest
        assertEquals(CharacterManifest.CURRENT_SCHEMA_VERSION, m.schemaVersion)
        assertEquals("template_placeholder", m.id)
        assertEquals(512, m.canvasSize)
        assertEquals("body.webp", m.layers.body)
        assertEquals("hand_l.webp", m.layers.handLeft)
        assertEquals("hand_r.webp", m.layers.handRight)
        assertEquals("particle.webp", m.layers.particle)
        assertEquals(0.80f, m.display.anchorY, 0.001f)
        assertEquals(0.38f, m.anchors.eyeLeft.x, 0.001f)
        assertEquals(0.62f, m.anchors.eyeRight.x, 0.001f)
        assertEquals(0xFFFFE8DA.toInt(), m.arm.leftColor)
    }

    @Test
    fun parsesMinimalManifestWithDefaults() {
        val json = """
            {
              "schemaVersion": 1,
              "id": "minimal_01",
              "name": "Minimal",
              "layers": {
                "body": "body.png"
              }
            }
        """.trimIndent()
        val res = ManifestParser.parse(json) as ManifestParseResult.Success
        val m = res.manifest
        assertEquals("minimal_01", m.id)
        assertEquals(512, m.canvasSize)
        assertEquals("body.png", m.layers.body)
        assertNull(m.layers.eyeWhite)
        assertNull(m.layers.exprShy)
        assertNull(m.layers.handLeft)
        assertNull(m.layers.particle)
        assertEquals(68f, m.display.baseSizeDp, 0.001f)
    }

    @Test
    fun rejectsUnsupportedSchemaVersion() {
        val json = """{"schemaVersion":2,"id":"ok","name":"Bad","layers":{"body":"body.webp"}}"""
        assertTrue(ManifestParser.parse(json) is ManifestParseResult.Error)
    }

    @Test
    fun rejectsInvalidPackId() {
        val json = """{"schemaVersion":1,"id":"../escape","name":"Bad","layers":{"body":"body.webp"}}"""
        assertTrue(ManifestParser.parse(json) is ManifestParseResult.Error)
        val upper = """{"schemaVersion":1,"id":"UpperCase","name":"Bad","layers":{"body":"body.webp"}}"""
        assertTrue(ManifestParser.parse(upper) is ManifestParseResult.Error)
    }

    @Test
    fun rejectsPathTraversalInLayers() {
        val badBody = """{"schemaVersion":1,"id":"ok","name":"Bad","layers":{"body":"../secret.webp"}}"""
        assertTrue(ManifestParser.parse(badBody) is ManifestParseResult.Error)

        val badOpt = """{"schemaVersion":1,"id":"ok","name":"Bad","layers":{"body":"body.webp","exprShy":"sub/evil.webp"}}"""
        assertTrue(ManifestParser.parse(badOpt) is ManifestParseResult.Error)

        assertFalse(ManifestParser.isSafeRelativeFileName("..\\win.webp"))
        assertFalse(ManifestParser.isSafeRelativeFileName("/etc/passwd"))
        assertFalse(ManifestParser.isSafeRelativeFileName("bad\u0000.webp"))
        assertTrue(ManifestParser.isSafeRelativeFileName("body_01.webp"))
    }

    @Test
    fun rejectsOutOfRangeCanvasSize() {
        val tooSmall = """{"schemaVersion":1,"id":"ok","name":"S","canvasSize":64,"layers":{"body":"body.webp"}}"""
        val tooBig = """{"schemaVersion":1,"id":"ok","name":"L","canvasSize":2048,"layers":{"body":"body.webp"}}"""
        assertTrue(ManifestParser.parse(tooSmall) is ManifestParseResult.Error)
        assertTrue(ManifestParser.parse(tooBig) is ManifestParseResult.Error)
    }

    @Test
    fun clampsNormalizedCoordsAndParsesHexColors() {
        val json = """
            {
              "schemaVersion": 1,
              "id": "clamped",
              "name": "Clamp",
              "layers": { "body": "body.webp" },
              "display": { "anchorY": 1.7 },
              "anchors": { "eyeLeft": { "x": -0.2, "y": 0.5 } },
              "arm": { "leftColor": "#112233", "rightColor": "#80AABBCC", "outlineColor": "nope" }
            }
        """.trimIndent()
        val m = (ManifestParser.parse(json) as ManifestParseResult.Success).manifest
        assertEquals(1.0f, m.display.anchorY, 0.0001f)
        assertEquals(0.0f, m.anchors.eyeLeft.x, 0.0001f)
        assertEquals(0xFF112233.toInt(), m.arm.leftColor)
        assertEquals(0x80AABBCC.toInt(), m.arm.rightColor)
        assertEquals(0xFF3A2C34.toInt(), m.arm.outlineColor)
    }

    @Test
    fun parsesOptionalForegroundLayerAndValidatesSafety() {
        val valid = """{"schemaVersion":1,"id":"glasses","name":"Glasses","layers":{"body":"body.webp","foreground":"foreground.webp"}}"""
        val m = (ManifestParser.parse(valid) as ManifestParseResult.Success).manifest
        assertEquals("foreground.webp", m.layers.foreground)

        val unsafe = """{"schemaVersion":1,"id":"glasses","name":"Bad","layers":{"body":"body.webp","foreground":"../glasses.webp"}}"""
        assertTrue(ManifestParser.parse(unsafe) is ManifestParseResult.Error)
    }
}
