package com.example.domain.model

import com.example.R

enum class FinishCategory(val title: String, val titleRes: Int) {
    WOOD("أخشاب طبيعية وقشرة / Wood", R.string.fincat_wood),
    STONE("رخام وجرانيت وكوارتز / Stone", R.string.fincat_stone),
    SOLID_COLOR("أكريليك ومطفي حديث / Acrylic & Matte", R.string.fincat_solid),
    METAL("معادن وزجاج مؤطر / Metal & Glass", R.string.fincat_metal),
    FLOOR_TILES("بورسلان وسيراميك وأرضيات / Flooring", R.string.fincat_floor)
}

data class WallFloorHarmonyPreset(
    val id: String,
    val titleRes: Int,
    val subtitleRes: Int,
    val wallFinish: MaterialFinish,
    val floorMaterial: MaterialFinish,
    val recommendedCabinetFinish: MaterialFinish
)

data class MaterialFinish(
    val id: String,
    val name: String,
    /**
     * Localized display name. 0 for custom (camera-captured / live) finishes
     * built outside the palette — [displayName] falls back to [name] then.
     */
    val nameRes: Int = 0,
    val category: FinishCategory,
    val colorHex: Long,
    val roughness: Float = 0.5f,
    val metallic: Float = 0.0f,
    /**
     * Phase B Slice 4 — directional brushed reflection, -1..1 (Filament
     * lit `material.anisotropy`). Honoured by the live material and by
     * the exporter's brushed-steel streak. 0 for everything unbrushed.
     */
    val anisotropy: Float = 0.0f,
    /**
     * Phase B Slice 4 — relief depth, 0..1. Honoured by the exporter
     * (scales the procedural grain/vein amplitude) and by the live
     * roughness texture (scales its contrast). 0 = flat, no relief.
     */
    val bumpDepth: Float = 0.0f
) {
    /**
     * Localized display name: resolves [nameRes] when present, else the
     * Arabic data name (custom camera-captured finishes carry no resource).
     */
    fun displayName(resolve: (Int) -> String): String =
        if (nameRes != 0) resolve(nameRes) else name

    companion object {
        // Wood finishes
        val NATURAL_OAK = MaterialFinish("oak", "بلوط طبيعي معرق (Natural Oak)", R.string.fin_oak, FinishCategory.WOOD, 0xFFC8A165, 0.55f, 0.0f, 0.0f, 0.55f)
        val WALNUT_DARK = MaterialFinish("walnut", "جوز أمريكي داكن (Dark Walnut)", R.string.fin_walnut, FinishCategory.WOOD, 0xFF4A3525, 0.50f, 0.0f, 0.0f, 0.40f)
        val ASH_WOOD = MaterialFinish("ash", "خشب الدردار الفاتح (Nordic Ash)", R.string.fin_ash, FinishCategory.WOOD, 0xFFDECDB4, 0.60f, 0.0f, 0.0f, 0.45f)
        val SMOKED_ELM = MaterialFinish("smoked_elm", "خشب دردار مدخن دافئ (Smoked Elm)", R.string.fin_smoked_elm, FinishCategory.WOOD, 0xFF8C6D53, 0.55f, 0.0f, 0.0f, 0.50f)

        // Modern Solid, Acrylic & Architectural Wall Paint colors
        val WHITE_HIGH_GLOSS = MaterialFinish("white_gloss", "أبيض أكريليك ناصع (Pure White)", R.string.fin_white_gloss, FinishCategory.SOLID_COLOR, 0xFFF8FAFC, 0.08f, 0.05f)
        val CHAMPAGNE_GLOSS = MaterialFinish("champagne_gloss", "شامبين أكريليك مرآتي (Champagne Gloss)", R.string.fin_champagne_gloss, FinishCategory.SOLID_COLOR, 0xFFE6DEC8, 0.08f, 0.06f)
        val CAPPUCCINO_MATTE = MaterialFinish("cappuccino_matte", "بيج كابتشينو حريري (Cappuccino Silk)", R.string.fin_cappuccino_matte, FinishCategory.SOLID_COLOR, 0xFFD5C7B4, 0.32f, 0.02f)
        val CHARCOAL_MATTE = MaterialFinish("charcoal_matte", "رمادي فحمي مطفي (Charcoal Matte)", R.string.fin_charcoal_matte, FinishCategory.SOLID_COLOR, 0xFF282C34, 0.80f, 0.04f)
        val ANTHRACITE_BLACK = MaterialFinish("anthracite_black", "أسود أنثراسيت مطفي (Anthracite Black)", R.string.fin_anthracite_black, FinishCategory.SOLID_COLOR, 0xFF1A1D24, 0.75f, 0.05f)
        val SAGE_GREEN = MaterialFinish("sage_green", "أخضر مريمية هادئ (Sage Matte)", R.string.fin_sage_green, FinishCategory.SOLID_COLOR, 0xFF6B8E78, 0.70f, 0.0f)
        val NAVY_BLUE = MaterialFinish("navy_blue", "أزرق ملكي (Midnight Navy)", R.string.fin_navy_blue, FinishCategory.SOLID_COLOR, 0xFF1E293B, 0.65f, 0.0f)

        // Dedicated Architectural Wall Paint Shades (ألوان دهانات الحوائط المعمارية)
        val WALL_WARM_IVORY = MaterialFinish("wall_warm_ivory", "دهان عاجي دافئ (Warm Ivory)", R.string.fin_wall_ivory, FinishCategory.SOLID_COLOR, 0xFFF6F1E6, 0.65f, 0.0f)
        val WALL_GREIGE_CASHMERE = MaterialFinish("wall_greige", "دهان جريج كشمير (Greige Cashmere)", R.string.fin_wall_greige, FinishCategory.SOLID_COLOR, 0xFFD8D0C5, 0.68f, 0.0f)
        val WALL_SOFT_TAUPE = MaterialFinish("wall_soft_taupe", "دهان توب رملي ناعم (Soft Taupe)", R.string.fin_wall_taupe, FinishCategory.SOLID_COLOR, 0xFFC2B5A5, 0.70f, 0.0f)
        val WALL_PEARL_GREY = MaterialFinish("wall_pearl_grey", "دهان رمادي لؤلؤي فاتح (Pearl Grey)", R.string.fin_wall_pearl, FinishCategory.SOLID_COLOR, 0xFFE2E8F0, 0.62f, 0.0f)
        val WALL_TERRACOTTA_CLAY = MaterialFinish("wall_terracotta", "دهان تيراكوتا طيني دافئ (Terracotta)", R.string.fin_wall_terracotta, FinishCategory.SOLID_COLOR, 0xFFB86B52, 0.74f, 0.0f)
        val WALL_OLIVE_SAGE = MaterialFinish("wall_olive_sage", "دهان زيتوني مريمية (Olive Sage)", R.string.fin_wall_olive, FinishCategory.SOLID_COLOR, 0xFF7D8C78, 0.72f, 0.0f)

        // Stone / Countertops
        val CARRARA_MARBLE = MaterialFinish("carrara", "رخام كرارا أبيض بعروق (Carrara)", R.string.fin_carrara, FinishCategory.STONE, 0xFFEFF3F8, 0.12f, 0.08f, 0.0f, 0.05f)
        val BLACK_GRANITE = MaterialFinish("black_granite", "جرانيت جالاكسي أسود لامع (Black Galaxy)", R.string.fin_black_granite, FinishCategory.STONE, 0xFF141518, 0.10f, 0.18f, 0.0f, 0.15f)
        val CALACATTA_GOLD = MaterialFinish("calacatta_gold", "كوارتز كالاكاتا جولد (Calacatta Gold)", R.string.fin_calacatta, FinishCategory.STONE, 0xFFF5F2EB, 0.10f, 0.08f, 0.0f, 0.05f)
        val TERRAZZO = MaterialFinish("terrazzo", "تيرازو إيطالي عصري (Terrazzo)", R.string.fin_terrazzo, FinishCategory.STONE, 0xFFD8D2C2, 0.35f, 0.05f, 0.0f, 0.30f)

        // Metal & Smoked Glass
        val STAINLESS_STEEL = MaterialFinish("stainless", "ستانلس ستيل مصقول (Brushed Inox)", R.string.fin_steel, FinishCategory.METAL, 0xFF94A3B8, 0.22f, 0.88f, 0.60f, 0.10f)
        val BRUSHED_BRASS = MaterialFinish("brass", "نحاس ذهبي مفرش (Brushed Brass)", R.string.fin_brass, FinishCategory.METAL, 0xFFD4AF37, 0.28f, 0.85f, 0.50f, 0.10f)
        val SMOKED_GLASS_ALU = MaterialFinish("smoked_glass", "زجاج فحمي بإطار ألومنيوم أسود (Smoked Vitrine)", R.string.fin_smoked_glass, FinishCategory.METAL, 0xFF1E252D, 0.05f, 0.35f)

        // Flooring (ألوان وخامات الأرضيات)
        val PARQUET_OAK_FLOOR = MaterialFinish("floor_parquet", "باركيه خشب سنديان دافئ", R.string.fin_parquet, FinishCategory.FLOOR_TILES, 0xFFB9935A, 0.40f, 0.0f, 0.0f, 0.50f)
        val HERRINGBONE_OAK_FLOOR = MaterialFinish("floor_herringbone", "باركيه شيفرون عسلي فاخر (Herringbone)", R.string.fin_herringbone, FinishCategory.FLOOR_TILES, 0xFFA47B48, 0.38f, 0.0f, 0.0f, 0.50f)
        val GREY_SLATE_FLOOR = MaterialFinish("floor_slate", "بورسلان رمادي فحمي مطفي", R.string.fin_slate, FinishCategory.FLOOR_TILES, 0xFF3F4E58, 0.50f, 0.0f, 0.0f, 0.30f)
        val MARBLE_WHITE_FLOOR = MaterialFinish("floor_marble", "بورسلان رخامي كالاكاتا لامع", R.string.fin_marble_floor, FinishCategory.FLOOR_TILES, 0xFFF4F1EA, 0.08f, 0.05f, 0.0f, 0.05f)
        val BEIGE_TRAVERTINE_FLOOR = MaterialFinish("floor_travertine", "بورسلان بيج ترافرتين دافئ (Warm Cream)", R.string.fin_travertine, FinishCategory.FLOOR_TILES, 0xFFE5DAC9, 0.12f, 0.03f, 0.0f, 0.35f)
        val CONCRETE_LOFT_FLOOR = MaterialFinish("floor_concrete", "بورسلان خرساني مودرن (Microcement Loft)", R.string.fin_concrete, FinishCategory.FLOOR_TILES, 0xFF949A9E, 0.55f, 0.02f, 0.0f, 0.40f)
        val DARK_EMPERADOR_FLOOR = MaterialFinish("floor_emperador", "رخام إمبرادور بني داكن لامع", R.string.fin_emperador, FinishCategory.FLOOR_TILES, 0xFF3D2E26, 0.10f, 0.06f, 0.0f, 0.05f)

        val WALL_PALETTE = listOf(
            WHITE_HIGH_GLOSS,
            WALL_WARM_IVORY,
            WALL_GREIGE_CASHMERE,
            WALL_SOFT_TAUPE,
            WALL_PEARL_GREY,
            CAPPUCCINO_MATTE,
            WALL_OLIVE_SAGE,
            SAGE_GREEN,
            WALL_TERRACOTTA_CLAY,
            NAVY_BLUE,
            CHARCOAL_MATTE,
            CARRARA_MARBLE,
            CALACATTA_GOLD
        )

        val FLOOR_PALETTE = listOf(
            PARQUET_OAK_FLOOR,
            HERRINGBONE_OAK_FLOOR,
            MARBLE_WHITE_FLOOR,
            BEIGE_TRAVERTINE_FLOOR,
            GREY_SLATE_FLOOR,
            CONCRETE_LOFT_FLOOR,
            DARK_EMPERADOR_FLOOR,
            TERRAZZO,
            BLACK_GRANITE
        )

        val HARMONY_PRESETS = listOf(
            WallFloorHarmonyPreset(
                id = "scandi_warm",
                titleRes = R.string.harm_scandi,
                subtitleRes = R.string.harm_scandi_sub,
                wallFinish = WALL_WARM_IVORY,
                floorMaterial = PARQUET_OAK_FLOOR,
                recommendedCabinetFinish = NATURAL_OAK
            ),
            WallFloorHarmonyPreset(
                id = "royal_marble",
                titleRes = R.string.harm_royal,
                subtitleRes = R.string.harm_royal_sub,
                wallFinish = WALL_GREIGE_CASHMERE,
                floorMaterial = MARBLE_WHITE_FLOOR,
                recommendedCabinetFinish = WALNUT_DARK
            ),
            WallFloorHarmonyPreset(
                id = "modern_industrial",
                titleRes = R.string.harm_industrial,
                subtitleRes = R.string.harm_industrial_sub,
                wallFinish = WALL_PEARL_GREY,
                floorMaterial = GREY_SLATE_FLOOR,
                recommendedCabinetFinish = WHITE_HIGH_GLOSS
            ),
            WallFloorHarmonyPreset(
                id = "botanical_sage",
                titleRes = R.string.harm_botanical,
                subtitleRes = R.string.harm_botanical_sub,
                wallFinish = WALL_OLIVE_SAGE,
                floorMaterial = BEIGE_TRAVERTINE_FLOOR,
                recommendedCabinetFinish = ASH_WOOD
            ),
            WallFloorHarmonyPreset(
                id = "mediterranean_clay",
                titleRes = R.string.harm_mediterranean,
                subtitleRes = R.string.harm_mediterranean_sub,
                wallFinish = WALL_TERRACOTTA_CLAY,
                floorMaterial = TERRAZZO,
                recommendedCabinetFinish = CHAMPAGNE_GLOSS
            ),
            WallFloorHarmonyPreset(
                id = "executive_dark",
                titleRes = R.string.harm_executive,
                subtitleRes = R.string.harm_executive_sub,
                wallFinish = WALL_SOFT_TAUPE,
                floorMaterial = DARK_EMPERADOR_FLOOR,
                recommendedCabinetFinish = CAPPUCCINO_MATTE
            )
        )

        val ALL_FINISHES = listOf(
            NATURAL_OAK, WALNUT_DARK, ASH_WOOD, SMOKED_ELM,
            WHITE_HIGH_GLOSS, CHAMPAGNE_GLOSS, CAPPUCCINO_MATTE, CHARCOAL_MATTE, ANTHRACITE_BLACK, SAGE_GREEN, NAVY_BLUE,
            WALL_WARM_IVORY, WALL_GREIGE_CASHMERE, WALL_SOFT_TAUPE, WALL_PEARL_GREY, WALL_TERRACOTTA_CLAY, WALL_OLIVE_SAGE,
            CARRARA_MARBLE, BLACK_GRANITE, CALACATTA_GOLD, TERRAZZO,
            STAINLESS_STEEL, BRUSHED_BRASS, SMOKED_GLASS_ALU,
            MARBLE_WHITE_FLOOR, BEIGE_TRAVERTINE_FLOOR, PARQUET_OAK_FLOOR, HERRINGBONE_OAK_FLOOR,
            GREY_SLATE_FLOOR, CONCRETE_LOFT_FLOOR, DARK_EMPERADOR_FLOOR
        )
    }
}
