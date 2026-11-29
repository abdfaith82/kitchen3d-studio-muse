package com.example.core.filament.live

/**
 * Phase B Slice 3 — the Filament live-view material.
 *
 * A plain lit PBR material whose roughness and metallic come from the
 * project's [com.example.domain.model.MaterialFinish] — unlike the old
 * Canvas projector, which ignored both (audit findings 6/7: floor
 * roughness forced glossy, roughness/metallic ignored in the live view).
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
                { type : float, name : metallic }
            ]
        }

        fragment {
            void material(inout MaterialInputs material) {
                prepareMaterial(material);
                material.baseColor = materialParams.baseColor;
                material.roughness = materialParams.roughness;
                material.metallic = materialParams.metallic;
            }
        }
    """
}
