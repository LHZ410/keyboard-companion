package com.companion.loader

import android.content.res.AssetManager
import com.companion.protocol.CharacterManifest
import com.companion.protocol.ManifestParseResult
import com.companion.protocol.ManifestParser
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Loads bundled character packs from APK `assets/<rootFolder>/<packId>/`.
 */
class AssetPackLoader(
    private val assets: AssetManager,
    private val rootFolder: String = DEFAULT_ROOT_FOLDER,
    private val config: PackLoaderConfig = PackLoaderConfig()
) : CharacterPackLoader {

    companion object {
        const val DEFAULT_ROOT_FOLDER = "companions"
        const val DEFAULT_PLACEHOLDER_ID = "template_placeholder"
    }

    override fun listManifests(): List<CharacterManifest> {
        val entries = try {
            assets.list(rootFolder) ?: emptyArray()
        } catch (_: IOException) {
            return emptyList()
        }
        val result = ArrayList<CharacterManifest>()
        for (entry in entries.sorted()) {
            val manifest = readManifest(entry) ?: continue
            result.add(manifest)
        }
        return result
    }

    override fun loadPack(id: String): LoadedCharacterPack? {
        if (!ManifestParser.isSafeRelativeFileName(id)) return null
        val manifest = readManifest(id) ?: return null
        val dir = "$rootFolder/$id"

        val body = decodeAsset("$dir/${manifest.layers.body}") ?: return null
        val eyeWhite = manifest.layers.eyeWhite?.let { decodeAsset("$dir/$it") }
        val pupilLeft = manifest.layers.pupilLeft?.let { decodeAsset("$dir/$it") }
        val pupilRight = manifest.layers.pupilRight?.let { decodeAsset("$dir/$it") }
        val exprBlink = manifest.layers.exprBlink?.let { decodeAsset("$dir/$it") }
        val exprAngry = manifest.layers.exprAngry?.let { decodeAsset("$dir/$it") }
        val exprShy = manifest.layers.exprShy?.let { decodeAsset("$dir/$it") }
        val foreground = manifest.layers.foreground?.let { decodeAsset("$dir/$it") }
        val handLeft = manifest.layers.handLeft?.let { decodeAsset("$dir/$it") }
        val handRight = manifest.layers.handRight?.let { decodeAsset("$dir/$it") }
        val particle = manifest.layers.particle?.let { decodeAsset("$dir/$it") }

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

    private fun readManifest(id: String): CharacterManifest? {
        if (!ManifestParser.isSafeRelativeFileName(id)) return null
        val bytes = readBytesLimited("$rootFolder/$id/manifest.json", 64L * 1024L) ?: return null
        return when (val parsed = ManifestParser.parse(String(bytes, Charsets.UTF_8))) {
            is ManifestParseResult.Success -> parsed.manifest
            is ManifestParseResult.Error -> null
        }
    }

    private fun decodeAsset(path: String): android.graphics.Bitmap? {
        val bytes = readBytesLimited(path, config.maxFileSizeBytes) ?: return null
        return BitmapDecoder.decodeSafe(bytes, config)
    }

    private fun readBytesLimited(path: String, maxBytes: Long): ByteArray? {
        return try {
            assets.open(path).use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0L
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) return null
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            }
        } catch (_: IOException) {
            null
        }
    }
}
