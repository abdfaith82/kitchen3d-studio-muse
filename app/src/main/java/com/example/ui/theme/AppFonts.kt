package com.example.ui.theme

import androidx.compose.material3.Typography as MaterialTypography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.example.R
import com.example.core.i18n.AppLanguage

/**
 * Phase D Slice 7 — bundled fonts + locale-aware typography (TRUE GLOBAL).
 *
 * The audit (05-global.md F14) found `FontFamily.Default` everywhere and
 * no bundled Arabic or CJK font. This file fixes that:
 *
 * - Arabic UI renders in bundled Noto Sans Arabic (Regular 400 + Bold 700,
 *   OFL, googlefonts/noto-fonts) instead of whatever the device ships.
 * - Chinese / Japanese / Korean UI renders in a bundled CJK font: a
 *   pyftsubset subset of Noto Sans CJK JP Regular (notofonts/noto-cjk,
 *   OFL), cut to exactly the 1,352 glyphs the shipped zh/ja/ko strings
 *   and dictionary use — ~0.5 MB instead of the full 16.5 MB. Glyphs
 *   outside the subset (future strings, the ⟳ symbol) fall back to the
 *   system CJK font at render time, never tofu.
 * - Latin languages keep the system font (`FontFamily.Default`): no
 *   reason to ship a Latin font the device already has.
 *
 * Why this mechanism works: a `FontFamily` list does NOT do
 * script-based fallback — it resolves by weight/style only. So the
 * font must be chosen by the active locale, not by listing several
 * fonts in one family. [MyApplicationTheme] reads the locale from the
 * Slice 3 wrapped configuration ([LocalConfiguration], i.e. the
 * persisted app language) and applies [typographyFor] with the mapped
 * family, so the whole app — including [AppTypography] styles, which
 * leave `fontFamily` unspecified and inherit it from
 * `MaterialTheme.typography.bodyLarge` via `LocalTextStyle` — renders
 * in the locale font. The two `FontFamily.Monospace` usages (JSON/DXF
 * code views) are intentional and untouched.
 *
 * [fontResFor] is pure Kotlin (resource ids only) so unit tests can
 * prove the mapping without a device; [fontFamilyFor] is the thin
 * Compose wrapper that builds the real family from it.
 */
object AppFonts {

    /** One bundled font file + the weight it provides. */
    data class FontRes(val resId: Int, val weight: FontWeight)

    /**
     * Bundled font files for [language], or empty when the language
     * should use the system default font (all Latin languages).
     */
    fun fontResFor(language: AppLanguage): List<FontRes> =
        when (language) {
            AppLanguage.ARABIC -> listOf(
                FontRes(R.font.noto_sans_arabic_regular, FontWeight.Normal),
                FontRes(R.font.noto_sans_arabic_bold, FontWeight.Bold)
            )
            AppLanguage.CHINESE,
            AppLanguage.JAPANESE,
            AppLanguage.KOREAN -> listOf(
                FontRes(R.font.noto_sans_cjk_subset, FontWeight.Normal)
            )
            else -> emptyList()
        }

    /** Compose [FontFamily] for [language]; [FontFamily.Default] for Latin. */
    fun fontFamilyFor(language: AppLanguage): FontFamily {
        val res = fontResFor(language)
        if (res.isEmpty()) return FontFamily.Default
        return FontFamily(res.map { Font(it.resId, it.weight) })
    }

    /**
     * Full Material typography with [fontFamily] applied to every style.
     * `bodyLarge` keeps the app's custom size/line-height from [Typography];
     * the other 14 styles are the Material defaults with the family swapped.
     */
    fun typographyFor(fontFamily: FontFamily): MaterialTypography {
        val defaults = MaterialTypography()
        return MaterialTypography(
            displayLarge = defaults.displayLarge.copy(fontFamily = fontFamily),
            displayMedium = defaults.displayMedium.copy(fontFamily = fontFamily),
            displaySmall = defaults.displaySmall.copy(fontFamily = fontFamily),
            headlineLarge = defaults.headlineLarge.copy(fontFamily = fontFamily),
            headlineMedium = defaults.headlineMedium.copy(fontFamily = fontFamily),
            headlineSmall = defaults.headlineSmall.copy(fontFamily = fontFamily),
            titleLarge = defaults.titleLarge.copy(fontFamily = fontFamily),
            titleMedium = defaults.titleMedium.copy(fontFamily = fontFamily),
            titleSmall = defaults.titleSmall.copy(fontFamily = fontFamily),
            bodyLarge = Typography.bodyLarge.copy(fontFamily = fontFamily),
            bodyMedium = defaults.bodyMedium.copy(fontFamily = fontFamily),
            bodySmall = defaults.bodySmall.copy(fontFamily = fontFamily),
            labelLarge = defaults.labelLarge.copy(fontFamily = fontFamily),
            labelMedium = defaults.labelMedium.copy(fontFamily = fontFamily),
            labelSmall = defaults.labelSmall.copy(fontFamily = fontFamily)
        )
    }
}
