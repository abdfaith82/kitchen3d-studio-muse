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
                { type : sampler2d, name : roughnessMap }
            ]
        }

        fragment {
            void material(inout MaterialInputs material) {
                prepareMaterial(material);
                vec2 uv = getUV0() * materialParams.uvScale;
                material.baseColor = texture(materialParams.baseColorMap, uv).rgb * materialParams.baseColor;
                material.roughness = clamp(materialParams.roughness * texture(materialParams.roughnessMap, uv).g, 0.04, 1.0);
                material.metallic = materialParams.metallic;
                material.anisotropy = materialParams.anisotropy;
            }
        }
    """
}
