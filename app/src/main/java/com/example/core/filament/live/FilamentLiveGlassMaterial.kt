package com.example.core.filament.live

/**
 * Phase F Slice 3 — the transmission-glass material for glass-front
 * cabinets and vitrines (the v2.0 carried limit "glass glossy not
 * transparent", fixed here).
 *
 * A SECOND filamat material: blending mode is fixed at compile time,
 * so transparency cannot be a per-instance parameter of the opaque
 * lit material. Compiled at runtime by filamat next to the lit
 * material (see [FilamentKitchenRenderer.ensureEngine]); a failed
 * compile only disables real glass (parts fall back to the lit
 * material — glossy, never a hole).
 *
 * The material block follows Filament's glass pattern exactly:
 *  - `blending : transparent` — rendered in the transparent pass,
 *    sorted back-to-front, so the cabinet interior / carcass behind
 *    the panel stays visible.
 *  - `refractionMode : screenSpace` — the transmitted light refracts
 *    the scene behind the panel. The view must enable it
 *    (`View.setScreenSpaceRefractionEnabled`, MEDIUM/HIGH in
 *    [settingsForQuality]); without it the panel would refract
 *    nothing.
 *  - `refractionType : solid` — the panel has real thickness (18 mm),
 *    so refraction uses [THICKNESS_M], not the thin-surface shortcut.
 *
 * The fragment sets the standard transmission trio: `transmission`
 * (how much light passes through), `thickness` (optical depth in
 * metres) and `ior` (index of refraction, 1.5 = real glass). The
 * base colour tints the transmitted light — a pale blue-grey, so a
 * vitrine reads as clear glass, not paint. No texture samplers: a
 * glass panel has no albedo map to sample.
 */
object FilamentLiveGlassMaterial {

    /** 95% of the light passes through (5% stays as the surface sheen). */
    const val TRANSMISSION: Float = 0.95f

    /** The door panel is 18 mm thick — the real optical depth. */
    const val THICKNESS_M: Float = 0.018f

    /** Index of refraction of real glass. */
    const val IOR: Float = 1.5f

    /** Near-mirror surface roughness (the 5% that reflects, reflects sharp). */
    const val ROUGHNESS: Float = 0.05f

    const val SOURCE: String = """
        material {
            name : kitchenLiveGlass,
            shadingModel : lit,
            cullingMode : none,
            blending : transparent,
            refractionMode : screenSpace,
            refractionType : solid,
            parameters : [
                { type : float3, name : baseColor },
                { type : float, name : roughness },
                { type : float, name : transmission },
                { type : float, name : thickness },
                { type : float, name : ior }
            ]
        }

        fragment {
            void material(inout MaterialInputs material) {
                prepareMaterial(material);
                material.baseColor = materialParams.baseColor;
                material.roughness = materialParams.roughness;
                material.metallic = 0.0;
                material.transmission = materialParams.transmission;
                material.thickness = materialParams.thickness;
                material.ior = materialParams.ior;
            }
        }
    """
}
