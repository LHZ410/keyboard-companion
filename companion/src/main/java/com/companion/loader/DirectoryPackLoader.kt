package com.companion.loader

import android.graphics.Bitmap
import com.companion.protocol.CharacterManifest
import com.companion.protocol.ManifestParseResult
import com.companion.protocol.ManifestParser
import java.io.File
import java.io.IOException

/**
 * Loads unpacked character packs from an external app-owned directory (`<baseDir>/<packId>/`).
 * Enforces canonical-path containment, file size limits, and image dimension guards.
 */
class DirectoryPackLoader(
    private val baseDir: File,
    private val config: PackLoaderConfig = PackLoaderConfig()
) : CharacterPackLoader {

    override fun listManifests(): List<CharacterManifest> {
        if (!baseDir.exists() || !baseDir.isDirectory) return emptyList()
        val children = baseDir.listFiles { f -> f.isDirectory } ?: return emptyList()
        val result = ArrayList<CharacterManifest>()
        for (dir in children.sortedBy { it.name }) {
            val manifest = readManifest(dir) ?: continue
            result.add(manifest)
        }
        return result
    }

    override fun loadPack(id: String): LoadedCharacterPack? {
        if (!ManifestParser.isSafeRelativeFileName(id)) return null
        val packDir = resolveContained(baseDir, id) ?: return null
        if (!packDir.exists() || !packDir.isDirectory) return null

        val manifest = readManifest(packDir) ?: return null
        val body = decodeFile(packDir, manifest.layers.body) ?: return null
        val eyeWhite = manifest.layers.eyeWhite?.let { decodeFile(packDir, it) }
        val pupilLeft = manifest.layers.pupilLeft?.let { decodeFile(packDir, it) }
        val pupilRight = manifest.layers.pupilRight?.let { decodeFile(packDir, it) }
        val exprBlink = manifest.layers.exprBlink?.let { decodeFile(packDir, it) }
        val exprAngry = manifest.layers.exprAngry?.let { decodeFile(packDir, it) }
        val exprShy = manifest.layers.exprShy?.let { decodeFile(packDir, it) }
        val foreground = manifest.layers.foreground?.let { decodeFile(packDir, it) }
        val handLeft = manifest.layers.handLeft?.let { decodeFile(packDir, it) }
        val handRight = manifest.layers.handRight?.let { decodeFile(packDir, it) }
        val particle = manifest.layers.particle?.let { decodeFile(packDir, it) }

        val handLeftSprite = BitmapDecoder.extractHandSprite(handLeft, manifest.anchors.handRestLeft)
        val handRightSprite = BitmapDecoder.extractHandSprite(handRight, manifest.anchors.handRestRight)

        return LoadedCharacterPack(
            manifest = manifest,
            body = body,
            eyeWhite = eyeWhite,
            pupilLeft = pupilLeft,
            pupilRight = pupilRight,
            exprBlink = exprBlink,
            exprAngry = exprAngry,
            exprShy = exprShy,
            foreground = foreground,
            handLeft = handLeft,
            handRight = handRight,
            handLeftSprite = handLeftSprite,
            handRightSprite = handRightSprite,
            particle = particle
        )
    }

    private fun readManifest(packDir: File): CharacterManifest? {
        val file = resolveContained(packDir, "manifest.json") ?: return null
        if (!file.isFile || file.length() > 64L * 1024L) return null
        val text = try {
            file.readText(Charsets.UTF_8)
        } catch (_: IOException) {
            return null
        }
        return when (val parsed = ManifestParser.parse(text)) {
            is ManifestParseResult.Success -> parsed.manifest
            is ManifestParseResult.Error -> null
        }
    }

    private fun decodeFile(packDir: File, fileName: String): Bitmap? {
        if (!ManifestParser.isSafeRelativeFileName(fileName)) return null
        val file = resolveContained(packDir, fileName) ?: return null
        if (!file.isFile || file.length() <= 0L || file.length() > config.maxFileSizeBytes) return null
        val bytes = try {
            file.readBytes()
        } catch (_: IOException) {
            return null
        }
        return BitmapDecoder.decodeSafe(bytes, config)
    }

    private fun resolveContained(parent: File, childName: String): File? {
        return try {
            val parentCanon = parent.canonicalPath
            val targetCanon = File(parent, childName).canonicalPath
            if (targetCanon.startsWith(parentCanon + File.separator)) File(targetCanon) else null
        } catch (_: IOException) {
            null
        }
    }
}
