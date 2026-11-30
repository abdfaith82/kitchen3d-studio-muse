package com.example.presentation.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AmberBg
import com.example.ui.theme.AmberDark
import com.example.ui.theme.AmberDeep
import com.example.ui.theme.AmberDeepest
import com.example.ui.theme.AmberLight
import com.example.ui.theme.AmberPale
import com.example.ui.theme.AmberSoft
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.Blue300
import com.example.ui.theme.Blue600
import com.example.ui.theme.Blue900
import com.example.ui.theme.CoralDeep
import com.example.ui.theme.CoralDeepest
import com.example.ui.theme.CoralError
import com.example.ui.theme.CoralLight
import com.example.ui.theme.CoralPale
import com.example.ui.theme.CoralSoft
import com.example.ui.theme.Cyan500
import com.example.ui.theme.CyanBright
import com.example.ui.theme.CyanCAD
import com.example.ui.theme.CyanCADHighlight
import com.example.ui.theme.CyanDeep
import com.example.ui.theme.CyanSkyFaint
import com.example.ui.theme.CyanSkyLight
import com.example.ui.theme.CyanSkyPale
import com.example.ui.theme.CyanSkySoft
import com.example.ui.theme.EmeraldBg
import com.example.ui.theme.EmeraldDark
import com.example.ui.theme.EmeraldDeep
import com.example.ui.theme.EmeraldLight
import com.example.ui.theme.EmeraldPale
import com.example.ui.theme.EmeraldPalest
import com.example.ui.theme.EmeraldSnap
import com.example.ui.theme.Fuchsia500
import com.example.ui.theme.Gold
import com.example.ui.theme.GrayMuted
import com.example.ui.theme.GreenDeep
import com.example.ui.theme.GreenSoft
import com.example.ui.theme.Indigo500
import com.example.ui.theme.Pink400
import com.example.ui.theme.Pink500
import com.example.ui.theme.Pink600
import com.example.ui.theme.Purple300
import com.example.ui.theme.Purple400
import com.example.ui.theme.Purple500
import com.example.ui.theme.Purple600
import com.example.ui.theme.Purple900
import com.example.ui.theme.PurpleBg
import com.example.ui.theme.PurpleBright
import com.example.ui.theme.PurpleFaint
import com.example.ui.theme.PurpleMist
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateDark700
import com.example.ui.theme.SlateDark800
import com.example.ui.theme.SlateDark850
import com.example.ui.theme.SlateDark900
import com.example.ui.theme.SlateDark950
import com.example.ui.theme.SlateDeep
import com.example.ui.theme.SlateDisabled
import com.example.ui.theme.SlateLight100
import com.example.ui.theme.SlateLight200
import com.example.ui.theme.SlateMuted300
import com.example.ui.theme.Teal400
import com.example.ui.theme.Teal500
import com.example.ui.theme.Teal600
import com.example.ui.theme.Yellow200
import com.example.ui.theme.Yellow300

/**
 * Phase C Slice 3 — central design system (audit F10, F11, F17).
 *
 * ONE place for every recurring color and text size in presentation/ui.
 * The raw hex lives in com.example.ui.theme (Color.kt); these semantic
 * tokens are what ui/ code must use — no more `Color(0xFF...)` literals.
 *
 * Contrast (audit F11, WCAG AA 4.5:1 for text, 3:1 for icons/borders):
 * - Secondary text is [TextSecondary] = 0xFFCBD5E1 (~12:1 on [Background]).
 *   The old 0xFF94A3B8 was dimmer and is GONE as a text color.
 * - 0xFF64748B ([Border]) is ~3.8:1 on the dark background — below AA for
 *   text, so it is used ONLY for borders, dividers and icon tints, never
 *   for text. See AppDesignSystemTest, which asserts every [TextTokens]
 *   entry at >= 4.5:1 against [Background] and [BackgroundDeep].
 * - [Disabled] (0xFF475569) is for disabled/inactive UI only, which WCAG
 *   exempts from the contrast requirement; it is not a text token.
 */
object AppColors {
    // Backgrounds & surfaces (dark studio theme).
    val Background: Color = SlateDark900        // 0xFF0F172A — main app/dialog background
    val BackgroundDeep: Color = SlateDeep       // 0xFF090D16 — dialog surface
    val BackgroundDeepest: Color = SlateDark950 // 0xFF020617 — scaffold background
    val Surface: Color = SlateDark800           // 0xFF1E293B — cards, panels
    val SurfaceDark: Color = SlateDark850       // 0xFF111827 — darker card
    val SurfaceVariant: Color = SlateDark700    // 0xFF334155 — raised surface / outline

    // Text — all >= 4.5:1 against Background and BackgroundDeep (tested).
    val TextPrimary: Color = SlateLight100      // 0xFFF1F5F9 — headings, primary text
    val TextBright: Color = SlateLight200       // 0xFFE2E8F0 — bright secondary text
    val TextSecondary: Color = SlateMuted300    // 0xFFCBD5E1 — secondary text (raised, was 0xFF94A3B8)
    val TextOnAccent: Color = Color.Black       // text on the light accent fills
    val TextOnWarning: Color = Color.Black      // text on the amber fills

    // Borders, dividers, disabled — NOT text colors.
    val Border: Color = SlateBorder             // 0xFF64748B — borders/dividers/icon tints only
    val Disabled: Color = SlateDisabled         // 0xFF475569 — disabled state only
    val GrayMuted: Color = com.example.ui.theme.GrayMuted // 0xFF9CA3AF — alias of TextSecondary (kept for clarity)

    // Primary accent (sky/cyan).
    val Accent: Color = CyanCADHighlight        // 0xFF38BDF8
    val AccentDark: Color = CyanCAD             // 0xFF0284C7 — button fills
    val AccentDeep: Color = CyanDeep            // 0xFF0369A1
    val AccentLight: Color = CyanSkyLight       // 0xFF0EA5E9
    val AccentSoft: Color = CyanSkySoft         // 0xFF7DD3FC
    val AccentPale: Color = CyanSkyPale         // 0xFFBAE6FD
    val AccentFaint: Color = CyanSkyFaint       // 0xFFE0F2FE
    val CyanBright: Color = com.example.ui.theme.CyanBright // 0xFF22D3EE
    val Cyan: Color = Cyan500                   // 0xFF06B6D4

    // Teal.
    val Teal: Color = Teal600                   // 0xFF0D9488
    val TealLight: Color = Teal400              // 0xFF2DD4BF
    val TealBright: Color = Teal500             // 0xFF14B8A6

    // Success (emerald/green).
    val Success: Color = EmeraldSnap            // 0xFF10B981
    val SuccessLight: Color = EmeraldLight      // 0xFF34D399
    val SuccessDark: Color = EmeraldDark        // 0xFF059669
    val SuccessDeep: Color = EmeraldDeep        // 0xFF064E3B — dark success background
    val SuccessBg: Color = EmeraldBg            // 0xFF065F46 — dark success background
    val SuccessPale: Color = EmeraldPale        // 0xFF6EE7B7
    val SuccessPalest: Color = EmeraldPalest    // 0xFFA7F3D0
    val SuccessMint: Color = GreenSoft          // 0xFF86EFAC
    val SuccessDeepest: Color = GreenDeep       // 0xFF14532D — darkest green background

    // Warning (amber/yellow).
    val Warning: Color = AmberWarm              // 0xFFF59E0B
    val WarningLight: Color = AmberLight        // 0xFFFBBF24
    val WarningPale: Color = AmberPale          // 0xFFFDE68A
    val WarningDark: Color = AmberDark          // 0xFFD97706
    val WarningDeep: Color = AmberDeep          // 0xFF78350F — dark amber background
    val WarningDeepest: Color = AmberDeepest    // 0xFF451A03 — darkest amber background
    val WarningSoft: Color = AmberSoft          // 0xFFFCD34D
    val WarningBg: Color = AmberBg              // 0xFFFFFBEB — light amber background
    val Yellow: Color = Yellow300               // 0xFFFDE047
    val YellowLight: Color = Yellow200          // 0xFFFEF08A
    val Gold: Color = com.example.ui.theme.Gold // 0xFFD4AF37

    // Error (red/coral).
    val Error: Color = CoralError               // 0xFFEF4444
    val ErrorLight: Color = CoralLight          // 0xFFF87171
    val ErrorPale: Color = CoralPale            // 0xFFFCA5A5
    val ErrorDeep: Color = CoralDeep            // 0xFFDC2626
    val ErrorDeepest: Color = CoralDeepest      // 0xFF7F1D1D — dark red background
    val ErrorSoft: Color = CoralSoft            // 0xFFFECACA

    // Purple / violet.
    val Purple: Color = Purple600               // 0xFF7C3AED
    val PurpleLight: Color = Purple500          // 0xFF8B5CF6
    val PurplePale: Color = Purple300           // 0xFFA78BFA
    val PurpleBright: Color = com.example.ui.theme.PurpleBright // 0xFFA855F7
    val PurpleSoft: Color = Purple400           // 0xFFC084FC
    val PurpleDeep: Color = Purple900           // 0xFF4C1D95 — dark purple background
    val PurpleMist: Color = com.example.ui.theme.PurpleMist // 0xFFC4B5FD
    val PurpleFaint: Color = com.example.ui.theme.PurpleFaint // 0xFFE9D5FF
    val PurpleBg: Color = com.example.ui.theme.PurpleBg // 0xFFF3E8FF — light purple background

    // Blue / indigo / pink.
    val Blue: Color = Blue600                   // 0xFF2563EB
    val BlueLight: Color = Blue300              // 0xFF93C5FD
    val BlueDeep: Color = Blue900               // 0xFF1E3A8A — dark blue background
    val Indigo: Color = Indigo500               // 0xFF6366F1
    val Pink: Color = Pink500                   // 0xFFEC4899
    val PinkLight: Color = Pink400              // 0xFFF472B6
    val PinkDark: Color = Pink600               // 0xFFDB2777
    val Fuchsia: Color = Fuchsia500             // 0xFFD946EF

    /**
     * Colors used as TEXT on the dark backgrounds. AppDesignSystemTest
     * asserts every entry here at >= 4.5:1 (WCAG AA) against [Background]
     * and [BackgroundDeep]. Dark fills (SuccessDeep, WarningDeep, …) and
     * [Disabled] are NOT in this list: they are backgrounds / inactive
     * states, never text.
     */
    val TextTokens: Map<String, Color> = mapOf(
        "TextPrimary" to TextPrimary,
        "TextSecondary" to TextSecondary,
        "TextBright" to TextBright,
        "Accent" to Accent,
        "AccentLight" to AccentLight,
        "AccentSoft" to AccentSoft,
        "AccentPale" to AccentPale,
        "AccentFaint" to AccentFaint,
        "CyanBright" to CyanBright,
        "Cyan" to Cyan,
        "Teal" to Teal,
        "TealLight" to TealLight,
        "TealBright" to TealBright,
        "Success" to Success,
        "SuccessLight" to SuccessLight,
        "SuccessDark" to SuccessDark,
        "SuccessPale" to SuccessPale,
        "SuccessPalest" to SuccessPalest,
        "SuccessMint" to SuccessMint,
        "Warning" to Warning,
        "WarningLight" to WarningLight,
        "WarningPale" to WarningPale,
        "WarningDark" to WarningDark,
        "WarningSoft" to WarningSoft,
        "Error" to Error,
        "ErrorLight" to ErrorLight,
        "ErrorPale" to ErrorPale,
        "ErrorSoft" to ErrorSoft,
        "PurplePale" to PurplePale,
        "PurpleBright" to PurpleBright,
        "PurpleSoft" to PurpleSoft,
        "PurpleMist" to PurpleMist,
        "PurpleFaint" to PurpleFaint,
        "BlueLight" to BlueLight,
        "Pink" to Pink,
        "PinkLight" to PinkLight,
        "Fuchsia" to Fuchsia,
        "Gold" to Gold,
        "Yellow" to Yellow,
        "YellowLight" to YellowLight
    )

    /** Core body text — the only text that also sits on [Surface] cards. */
    val CoreTextTokens: Map<String, Color> = mapOf(
        "TextPrimary" to TextPrimary,
        "TextSecondary" to TextSecondary,
        "TextBright" to TextBright
    )

    /**
     * Colors used for icons, borders and fills on dark backgrounds.
     * WCAG non-text contrast is 3:1; AppDesignSystemTest asserts it.
     */
    val IconTokens: Map<String, Color> = mapOf(
        "AccentDark" to AccentDark,
        "AccentDeep" to AccentDeep,
        "Purple" to Purple,
        "PurpleLight" to PurpleLight,
        "Blue" to Blue,
        "Indigo" to Indigo,
        "ErrorDeep" to ErrorDeep,
        "PinkDark" to PinkDark,
        "Border" to Border
    )

    /** The dark surfaces text sits on. */
    val BackgroundTokens: Map<String, Color> = mapOf(
        "Background" to Background,
        "BackgroundDeep" to BackgroundDeep,
        "BackgroundDeepest" to BackgroundDeepest,
        "Surface" to Surface,
        "SurfaceDark" to SurfaceDark,
        "SurfaceVariant" to SurfaceVariant
    )
}

/**
 * Type scale (audit F10). Floor: 12sp body, 11sp smallest secondary
 * label — 8sp and 9sp are GONE from the whole ui/ tree. 10sp survives
 * only for the smallest secondary labels.
 */
object AppTypography {
    val DialogTitle: TextStyle = TextStyle(fontWeight = FontWeight.Bold, fontSize = 15.sp)
    val Title: TextStyle = TextStyle(fontWeight = FontWeight.Bold, fontSize = 17.sp)
    val SectionTitle: TextStyle = TextStyle(fontWeight = FontWeight.Bold, fontSize = 14.sp)
    val Body: TextStyle = TextStyle(fontWeight = FontWeight.Normal, fontSize = 12.sp)
    val BodyBold: TextStyle = TextStyle(fontWeight = FontWeight.Bold, fontSize = 12.sp)
    val Label: TextStyle = TextStyle(fontWeight = FontWeight.Normal, fontSize = 11.sp)
    val LabelBold: TextStyle = TextStyle(fontWeight = FontWeight.Bold, fontSize = 11.sp)
}
