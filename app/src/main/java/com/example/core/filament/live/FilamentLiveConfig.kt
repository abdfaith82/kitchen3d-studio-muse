package com.example.core.filament.live

/**
 * Phase B Slice 3 — Filament live view (the core slice).
 *
 * The live 3D viewport (Viewport3D) can now render the real kitchen with
 * Filament instead of the hand-rolled Canvas projector. The flag defaults
 * to the OLD view and is persisted in DataStore (SettingsRepository):
 *
 *  - [DEFAULT_ENABLED] = false: a fresh install keeps the old Canvas view.
 *  - The user flips it with the "Filament" chip at the top of the 3D
 *    viewport; the choice survives a restart.
 *  - If Filament fails to initialise on a device, the viewport falls back
 *    to the old view automatically ([shouldUseFilamentLive]) — never a
 *    black screen or a crash. Toggling the chip off and on retries.
 *
 * The old Viewport3D Canvas code is NOT deleted in this slice; it stays
 * as the fallback behind the same flag until the Filament view is proven
 * on a real phone pass.
 *
 * Decisions (evidence-based, not assumed):
 *  - Runtime filamat compile is KEPT: Slice 1 proved it works on device
 *    and there is no evidence it is slow or flaky. The renderer reports
 *    its init time (ms) in the status line so the phone pass can judge;
 *    only if that number is bad do we precompile with `matc` into assets.
 *  - `cullingMode : none` in the live material, same as the spike: the
 *    unit-box winding was never validated against back-face culling, and
 *    a wrongly-wound face must not make a cabinet invisible.
 */
object FilamentLiveConfig {

    /** Master switch for the live-view code path. Turn off to hide it. */
    const val ENABLED: Boolean = true

    /** A fresh install starts on the old Canvas view (safe default). */
    const val DEFAULT_ENABLED: Boolean = false

    /** Pinned Filament version (libs.versions.toml: filament). */
    const val FILAMENT_VERSION: String = "1.81.0"

    /**
     * Phase F Slice 1 — default photoreal quality tier (MEDIUM: SSAO +
     * bloom, no MSAA). A fresh install starts here; the user cycles it
     * from the quality chip in Viewport3D, and the choice is persisted
     * in DataStore like the Filament flag.
     */
    val DEFAULT_QUALITY: PhotorealQuality = PhotorealQuality.MEDIUM

    /**
     * The live view is used only when the flag is on AND Filament has not
     * failed to initialise. Any init failure means the old view.
     */
    fun shouldUseFilamentLive(enabled: Boolean, initFailed: Boolean): Boolean =
        enabled && !initFailed
}
