package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Architectural CAD Studio Palette
val SlateDark950 = Color(0xFF020617)
val SlateDark900 = Color(0xFF0F172A)
val SlateDark800 = Color(0xFF1E293B)
val SlateDark700 = Color(0xFF334155)
val SlateMuted400 = Color(0xFF94A3B8)
val SlateLight100 = Color(0xFFF1F5F9)

// Accent Colors
val CyanCAD = Color(0xFF0284C7)
val CyanCADHighlight = Color(0xFF38BDF8)
val AmberWarm = Color(0xFFF59E0B)
val EmeraldSnap = Color(0xFF10B981)
val CoralError = Color(0xFFEF4444)

// Phase C Slice 3 — full design-system palette (audit F11/F17).
// Single source of truth for every recurring color: presentation/ui reads
// these ONLY through AppColors (AppDesignSystem.kt), never as raw literals.
// SlateMuted300 is the raised secondary text (0xFFCBD5E1, ~12:1 on the dark
// background); the old SlateMuted400 (0xFF94A3B8) stays defined for compat
// but must not be used for text any more.
val SlateMuted300 = Color(0xFFCBD5E1)
val SlateLight200 = Color(0xFFE2E8F0)
val SlateDark850 = Color(0xFF111827)
val SlateDeep = Color(0xFF090D16)
val SlateDisabled = Color(0xFF475569)
val SlateBorder = Color(0xFF64748B)
val GrayMuted = Color(0xFF9CA3AF)

val CyanSkyLight = Color(0xFF0EA5E9)
val CyanSkySoft = Color(0xFF7DD3FC)
val CyanSkyPale = Color(0xFFBAE6FD)
val CyanSkyFaint = Color(0xFFE0F2FE)
val CyanDeep = Color(0xFF0369A1)
val CyanBright = Color(0xFF22D3EE)
val Cyan500 = Color(0xFF06B6D4)

val Teal600 = Color(0xFF0D9488)
val Teal400 = Color(0xFF2DD4BF)
val Teal500 = Color(0xFF14B8A6)

val EmeraldLight = Color(0xFF34D399)
val EmeraldDark = Color(0xFF059669)
val EmeraldDeep = Color(0xFF064E3B)
val EmeraldBg = Color(0xFF065F46)
val EmeraldPale = Color(0xFF6EE7B7)
val EmeraldPalest = Color(0xFFA7F3D0)
val GreenSoft = Color(0xFF86EFAC)
val GreenDeep = Color(0xFF14532D)

val AmberLight = Color(0xFFFBBF24)
val AmberPale = Color(0xFFFDE68A)
val AmberDark = Color(0xFFD97706)
val AmberDeep = Color(0xFF78350F)
val AmberDeepest = Color(0xFF451A03)
val AmberSoft = Color(0xFFFCD34D)
val AmberBg = Color(0xFFFFFBEB)

val CoralLight = Color(0xFFF87171)
val CoralPale = Color(0xFFFCA5A5)
val CoralDeep = Color(0xFFDC2626)
val CoralDeepest = Color(0xFF7F1D1D)
val CoralSoft = Color(0xFFFECACA)

val Purple600 = Color(0xFF7C3AED)
val Purple500 = Color(0xFF8B5CF6)
val Purple300 = Color(0xFFA78BFA)
val PurpleBright = Color(0xFFA855F7)
val Purple400 = Color(0xFFC084FC)
val Purple900 = Color(0xFF4C1D95)
val PurpleMist = Color(0xFFC4B5FD)
val PurpleFaint = Color(0xFFE9D5FF)
val PurpleBg = Color(0xFFF3E8FF)

val Blue600 = Color(0xFF2563EB)
val Blue300 = Color(0xFF93C5FD)
val Blue900 = Color(0xFF1E3A8A)
val Indigo500 = Color(0xFF6366F1)

val Yellow300 = Color(0xFFFDE047)
val Yellow200 = Color(0xFFFEF08A)

val Pink500 = Color(0xFFEC4899)
val Pink400 = Color(0xFFF472B6)
val Pink600 = Color(0xFFDB2777)
val Fuchsia500 = Color(0xFFD946EF)

val Gold = Color(0xFFD4AF37)
