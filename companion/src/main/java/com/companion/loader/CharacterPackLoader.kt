package com.companion.loader

import com.companion.protocol.CharacterManifest

/**
 * Security and memory-budget parameters enforced by built-in loaders.
 */
data class PackLoaderConfig(
    val maxFileSizeBytes: Long = 2L * 1024L * 1024L,
    val maxImageDimension: Int = CharacterManifest.MAX_CANVAS_SIZE,
    val targetDecodeSizePx: Int = 256
)

/**
 * Dual-source contract for enumerating and loading character packs.
 */
interface CharacterPackLoader {
    /** Enumerates valid manifests without decoding bitmaps. */
    fun listManifests(): List<CharacterManifest>

    /**
     * Decodes a character pack by id. Should be called on a background thread.
     * Returns `null` if the pack does not exist or fails validation.
     */
    fun loadPack(id: String): LoadedCharacterPack?
}
