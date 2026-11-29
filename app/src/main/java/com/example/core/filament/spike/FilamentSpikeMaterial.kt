package com.example.core.filament.spike

/**
 * Phase B Slice 1 — the Filament material source compiled at runtime by
 * filamat (MaterialBuilder). A plain lit material with one `baseColor`
 * parameter; the box instance uses a warm wood tone, the ground instance
 * a dark grey. `cullingMode : none` is deliberate for the spike: a
 * single wrongly-wound face must not make the box invisible, it only
 * affects nothing (normals come from the per-face tangents).
 */
object FilamentSpikeMaterial {

    const val SOURCE: String = """
        material {
            name : spikeBox,
            shadingModel : lit,
            cullingMode : none,
            parameters : [
                { type : float3, name : baseColor }
            ]
        }

        fragment {
            void material(inout MaterialInputs material) {
                prepareMaterial(material);
                material.baseColor = materialParams.baseColor;
                material.roughness = 0.55;
                material.metallic = 0.0;
            }
        }
    """

    /** Warm wood tone for the cabinet-sized box (linear sRGB-ish). */
    val BOX_BASE_COLOR: FloatArray = floatArrayOf(0.72f, 0.45f, 0.22f)

    /** Dark grey for the ground plane that receives the sun shadow. */
    val GROUND_BASE_COLOR: FloatArray = floatArrayOf(0.16f, 0.15f, 0.14f)
}
