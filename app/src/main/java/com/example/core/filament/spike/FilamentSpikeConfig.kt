package com.example.core.filament.spike

/**
 * Phase B Slice 1 — Filament feasibility spike (2026-11-29).
 *
 * Feature flag: the spike screen is reachable ONLY through the "Filament"
 * chip in the Render Studio dialog, and only while [ENABLED] is true.
 * The live 3D view (Viewport3D / RealisticKitchenRenderer3D) and the
 * 4K offscreen renderer (OffscreenRenderer4K) are NOT touched by this
 * slice — the old renderer stays the default.
 *
 * Filament 1.81.0 was chosen because it is the latest stable on Maven
 * Central and all four AARs declare minCompileSdk=37, which the project
 * (compileSdk 37.1) satisfies. See the spike report for the full check.
 */
object FilamentSpikeConfig {

    /** Master switch for the spike entry point. Turn off to hide it. */
    const val ENABLED: Boolean = true

    /** Pinned Filament version (libs.versions.toml: filament). */
    const val FILAMENT_VERSION: String = "1.81.0"

    /** What the spike renders: one cabinet-sized box on a ground plane. */
    data class SceneSpec(
        val boxWidthM: Float,
        val boxHeightM: Float,
        val boxDepthM: Float,
        val groundSizeM: Float,
        val cameraFovDeg: Float,
        val cameraEye: FloatArray,
        val cameraTarget: FloatArray,
        val sunIntensityLux: Float,
        val sunCastsShadows: Boolean,
        val iblIntensity: Float,
    )

    val SCENE_SPEC: SceneSpec = SceneSpec(
        boxWidthM = 0.6f, // cabinet-width box
        boxHeightM = 0.9f, // base-cabinet height
        boxDepthM = 0.6f,
        groundSizeM = 4.0f,
        cameraFovDeg = 45f,
        cameraEye = floatArrayOf(1.7f, 1.5f, 2.4f),
        cameraTarget = floatArrayOf(0f, 0.45f, 0f),
        sunIntensityLux = 100_000f,
        sunCastsShadows = true,
        iblIntensity = 1.2f,
    )
}
