# keyboard-companion

Pure-Kotlin, zero-dependency Android Library providing an animated layered-sprite companion overlay for Android IME keyboards (`minSdk = 24`, `compileSdk = 34`, JVM 17).

## Highlights

- **Standard Character Pack Protocol (`manifest.json` v1)**: Same-canvas aligned `512×512` transparent WebP/PNG layers (`body`, `eye_white`, `pupil_l/r`, `expr_blink/angry/shy`, optional `foreground`, `hand_l/r`, `particle`) with normalized `0..1` anchors.
- **Graceful Degradation**: Missing optional layers automatically fall back (e.g., missing `expr_shy` raises procedural arms + hand sprites over the eye anchors; missing `particle` uses a zero-GC vector star).
- **Dual Loaders**:
  - `AssetPackLoader` — reads bundled packs from APK `assets/companions/<id>/`.
  - `DirectoryPackLoader` — reads unpacked packs from app-owned storage with canonical path-traversal checks, file-size limits, and image dimension guards.
- **Zero-GC Physics & Privacy**:
  - Concurrent dual-arm strike scheduler (`38ms` extend / `26ms` hold / `120ms` quadratic Bezier whip retraction) with wrist-pivoted hand sprite rotation along the curve tangent.
  - Real-time eye tracking clipped inside sclera ovals, beneath optional `foreground` accessories (e.g., eyeglasses).
  - Rapid-typing sweat drops, combo popups (`×30 / ×50 / ×100`), 40-slot particle pool.
  - `setPasswordMode(true)` immediately covers eyes (outside `foreground`) and blocks all particle/keystroke leaks.
  - Auto-stops `Choreographer` and idle blink timers when hidden or idle (0% background CPU).
- **Bundled Packs**:
  - `tsubasa` (**翼**) — 11 lossless `512×512` WebP layers including `foreground.webp` eyeglasses and cream-white feather particle (230.1 KiB total).
  - `template_placeholder` — 10 lossless `512×512` WebP layers (74.0 KiB total) + `tools/generate_placeholder_pack.py`.

## Module Structure

```text
companion/
├── src/main/assets/companions/template_placeholder/
├── src/main/java/com/companion/
│   ├── protocol/   # CharacterManifest, ManifestParser, CompanionModels
│   ├── loader/     # CharacterPackLoader, AssetPackLoader, DirectoryPackLoader, BitmapDecoder
│   └── render/     # CompanionGeometry, CompanionSimulation, CompanionOverlayView
└── src/test/java/com/companion/
    ├── ManifestParserTest.kt
    └── CompanionSimulationTest.kt
```

## Submodule Integration

In the host keyboard's `settings.gradle.kts`:

```kotlin
include(":companion")
project(":companion").projectDir = file("third_party/keyboard-companion/companion")
```

In `app/build.gradle.kts`:

```kotlin
dependencies {
    implementation(project(":companion"))
}
```

## Build & Test

```bash
./gradlew :companion:testDebugUnitTest :companion:assembleRelease
```
