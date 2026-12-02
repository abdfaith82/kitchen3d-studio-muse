package com.example.core.filament.live

/**
 * Phase B Slice 4 — the Filament live-view material, now textured.
 *
 * Slice 3: plain lit PBR (baseColor / roughness / metallic from the
 * project's [com.example.domain.model.MaterialFinish]).
 *
 * Slice 4 adds, all honoured by the shader:
 *  - `baseColorMap`: a procedural modulation texture (wood grain,
 *    marble veins, granite flecks, brushed streaks — see
 *    [com.example.core.filament.ProceduralTexture]), generated once
 *    per finish and cached beside the material instances. It is a
 *    *modulation* map (~1.0), multiplied by the finish's linear base
 *    colour, so catalogue colours stay exact.
 *  - `roughnessMap`: an absolute grey roughness map (same noise, so a
 *    grain groove is rougher than its ridge).
 *  - `uvScale`: tiles per face, set per part from its size in metres
 *    (one tile ≈ 1 m), so grain scale does not stretch with cabinet size.
 *  - `anisotropy`: Filament lit `material.anisotropy` (float −1..1),
 *    from the finish — brushed steel/brass get directional highlights.
 *    The mesh carries tangents (see [FilamentLiveMesh]), which
 *    anisotropy needs.
 *
 * Phase F Slice 1 — real PBR sets + emissive:
 *  - `normalMap`: a tangent-space normal map. For kinds with a real
 *    Poly Haven set ([PhotorealAssets]) it is the real normal map; for
 *    procedural kinds it is a shared flat normal texture (no bump).
 *    The mesh already carries tangents, which normal mapping needs.
 *  - `emissive`: HDR emissive colour (0,0,0 for ordinary parts). The
 *    LED-strip parts carry a warm white HDR value, and the view's bloom
 *    (MEDIUM tier and up) turns it into the D5 glow. The base colour
 *    of an emissive part is black so the strip reads as light, not paint.
 *  - For real-texture parts the albedo map IS the material colour, so
 *    the renderer sets the `baseColor` parameter to white and the map
 *    shows true; procedural parts keep the finish-colour modulation.
 *    `useRealAlbedo` (float 0/1) selects which path the shader takes —
 *    one material, two behaviours, no second compile.
 *
 * Compiled at runtime by filamat (see [FilamentLiveConfig]: kept
 * deliberately — Slice 1 proved runtime compile works, and the renderer
 * reports its init time so the phone pass can judge whether build-time
 * `matc` precompilation is ever needed).
 */
object FilamentLiveMaterial {

    const val SOURCE: String = """
        material {
            name : kitchenLive,
            shadingModel : lit,
            cullingMode : none,
            parameters : [
                { type : float3, name : baseColor },
                { type : float, name : roughness },
                { type : float, name : metallic },
                { type : float, name : anisotropy },
                { type : float2, name : uvScale },
                { type : sampler2d, name : baseColorMap },
                { type : sampler2d, name : roughnessMap },
                { type : sampler2d, name : normalMap },
                { type : float3, name : emissive },
                { type : float, name : useRealAlbedo },
                { type : float, name : clearCoat },
                { type : float, name : clearCoatRoughness }
            ]
        }

        fragment {
            void material(inout MaterialInputs material) {
                prepareMaterial(material);
                vec2 uv = getUV0() * materialParams.uvScale;
                vec3 albedo = texture(materialParams.baseColorMap, uv).rgb;
                // Real PBR sets carry their own colour (white tint); the
                // procedural modulation map is multiplied by the finish colour.
                material.baseColor = mix(albedo * materialParams.baseColor, albedo, materialParams.useRealAlbedo);
                material.roughness = clamp(materialParams.roughness * texture(materialParams.roughnessMap, uv).g, 0.04, 1.0);
                material.metallic = materialParams.metallic;
                material.anisotropy = materialParams.anisotropy;
                material.normal = texture(materialParams.normalMap, uv).rgb;
                material.emissive = vec4(materialParams.emissive, 1.0);
                // Phase F Slice 3 — clear-coat top layer: the wet/glossy
                // look on polished floor and countertop parts (0 for
                // everything else, so ordinary parts are untouched).
                material.clearCoat = materialParams.clearCoat;
                material.clearCoatRoughness = materialParams.clearCoatRoughness;
            }
        }
    """

    /**
     * Phase F Slice 3 — clear-coat roughness for the glossy parts (a
     * polished stone / tile top layer). One fixed value: the per-part
     * variation lives in `clearCoat` (0 = off).
     */
    const val CLEAR_COAT_ROUGHNESS: Float = 0.1f
}
