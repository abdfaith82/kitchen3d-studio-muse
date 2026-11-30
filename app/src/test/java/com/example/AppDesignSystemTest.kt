package com.example

import androidx.compose.ui.graphics.Color
import com.example.presentation.ui.AppColors
import com.example.presentation.ui.AppTypography
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/**
 * Phase C Slice 3 — central design system guards (audit F10, F11, F17).
 *
 * The contrast fix is genuinely testable: WCAG relative luminance is pure
 * math, so these tests compute the real ratio from the actual token
 * values — no mocks, no screenshots.
 *
 * - Every [AppColors.TextTokens] entry must reach WCAG AA 4.5:1 against
 *   both dark backgrounds ([AppColors.Background] and
 *   [AppColors.BackgroundDeep]). The old secondary text 0xFF94A3B8 was
 *   ~7:1 (readable but dim); the raised 0xFFCBD5E1 is ~12:1.
 * - 0xFF64748B (~3.8:1) is below AA for text, so it must never appear as
 *   a text token — it lives in [AppColors.Border] only.
 * - Icon/border colors need only the 3:1 non-text ratio.
 * - The type scale floor is 11sp: no style in [AppTypography] may be
 *   smaller (8sp/9sp are gone from ui/).
 */
class AppDesignSystemTest {

    /** WCAG 2.x relative luminance of an sRGB color. */
    private fun luminance(color: Color): Double {
        fun linear(channel: Float): Double {
            val c = channel.toDouble()
            return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linear(color.red) +
            0.7152 * linear(color.green) +
            0.0722 * linear(color.blue)
    }

    /** WCAG contrast ratio between two colors (1.0 .. 21.0). */
    private fun contrastRatio(foreground: Color, background: Color): Double {
        val l1 = luminance(foreground)
        val l2 = luminance(background)
        val (lighter, darker) = if (l1 >= l2) l1 to l2 else l2 to l1
        return (lighter + 0.05) / (darker + 0.05)
    }

    @Test
    fun textTokensMeetAaContrastOnDarkBackgrounds() {
        val backgrounds = listOf(
            "Background" to AppColors.Background,
            "BackgroundDeep" to AppColors.BackgroundDeep
        )
        for ((tokenName, tokenColor) in AppColors.TextTokens) {
            for ((bgName, bgColor) in backgrounds) {
                val ratio = contrastRatio(tokenColor, bgColor)
                assertTrue(
                    "$tokenName on $bgName is ${"%.2f".format(ratio)}:1, below WCAG AA 4.5:1",
                    ratio >= 4.5
                )
            }
        }
    }

    @Test
    fun coreTextTokensMeetAaContrastOnSurfaceCards() {
        // Body text also sits on Surface cards, so the three core text
        // tokens must pass AA there too (the accent/status tokens only
        // promise AA on the two darkest backgrounds).
        for ((tokenName, tokenColor) in AppColors.CoreTextTokens) {
            val ratio = contrastRatio(tokenColor, AppColors.Surface)
            assertTrue(
                "$tokenName on Surface is ${"%.2f".format(ratio)}:1, below WCAG AA 4.5:1",
                ratio >= 4.5
            )
        }
    }

    @Test
    fun iconTokensMeetNonTextContrastOnDarkBackground() {
        for ((tokenName, tokenColor) in AppColors.IconTokens) {
            val ratio = contrastRatio(tokenColor, AppColors.Background)
            assertTrue(
                "$tokenName (icon/border) on Background is ${"%.2f".format(ratio)}:1, below WCAG non-text 3:1",
                ratio >= 3.0
            )
        }
    }

    @Test
    fun textTokensAreDistinctFromBackgroundsAndRetiredDimColors() {
        val retiredDimText = listOf(
            "old secondary 0xFF94A3B8" to Color(0xFF94A3B8),
            "dim gray 0xFF64748B" to Color(0xFF64748B)
        )
        for ((tokenName, tokenColor) in AppColors.TextTokens) {
            for ((bgName, bgColor) in AppColors.BackgroundTokens) {
                assertTrue("$tokenName must differ from background $bgName", tokenColor != bgColor)
            }
            for ((retiredName, retiredColor) in retiredDimText) {
                assertTrue("$tokenName must not be the retired $retiredName", tokenColor != retiredColor)
            }
        }
        // The raised secondary text really is the new value, not the old one.
        assertTrue(
            "TextSecondary must be the raised 0xFFCBD5E1",
            AppColors.TextSecondary == Color(0xFFCBD5E1)
        )
    }

    @Test
    fun typographyScaleHasNoSub11spSizes() {
        val styles = mapOf(
            "DialogTitle" to AppTypography.DialogTitle,
            "Title" to AppTypography.Title,
            "SectionTitle" to AppTypography.SectionTitle,
            "Body" to AppTypography.Body,
            "BodyBold" to AppTypography.BodyBold,
            "Label" to AppTypography.Label,
            "LabelBold" to AppTypography.LabelBold
        )
        for ((name, style) in styles) {
            assertTrue("$name is ${style.fontSize}, below the 11sp floor", style.fontSize.value >= 11f)
        }
    }
}
