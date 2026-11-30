package com.example.core.units

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Supports toggling between Metric (mm / cm / m / m²) and Imperial (in / ft / sq.ft)
 * across the 2D floorplan, 3D gizmos, Virtual Ruler, and Bill of Materials cost estimator.
 */
enum class MeasurementUnitSystem(
    val displayNameAr: String,
    val badgeLabelAr: String,
    val lengthSuffixAr: String,
    val linearRateLabelAr: String,
    val areaRateLabelAr: String
) {
    METRIC(
        displayNameAr = "النظام المتري (سم / مم / م²)",
        badgeLabelAr = "متري (سم/مم)",
        lengthSuffixAr = "سم",
        linearRateLabelAr = "$ / متر طولي",
        areaRateLabelAr = "$ / م²"
    ),
    IMPERIAL(
        displayNameAr = "النظام الإمبراطوري (بوصة / قدم / ft²)",
        badgeLabelAr = "إمبراطوري (in/ft)",
        lengthSuffixAr = "in",
        linearRateLabelAr = "$ / ft طولي",
        areaRateLabelAr = "$ / sq.ft"
    );

    fun toggle(): MeasurementUnitSystem = if (this == METRIC) IMPERIAL else METRIC

    companion object {
        const val MM_PER_INCH = 25.4f
        const val MM_PER_FOOT = 304.8f
        const val METERS_TO_FEET = 3.28084f
        const val SQ_METERS_TO_SQ_FEET = 10.7639f

        // Base manufacturing rates
        const val BASE_RATE_PER_LINEAR_METER_USD = 320f
        const val COUNTERTOP_RATE_PER_SQ_METER_USD = 185f
        const val UPPER_CABINET_UNIT_AVERAGE_USD = 145f

        /**
         * Formats a length in millimeters into either Metric ("80 سم" or "800 مم")
         * or Imperial ("31.5\"" or "2' 7.5\"").
         */
        fun formatLength(
            mm: Float,
            unitSystem: MeasurementUnitSystem,
            preferCmInMetric: Boolean = true
        ): String {
            return when (unitSystem) {
                METRIC -> {
                    if (preferCmInMetric) {
                        val cm = mm / 10f
                        if (cm % 1f == 0f) {
                            "${cm.roundToInt()} سم"
                        } else {
                            String.format(Locale.US, "%.1f سم", cm)
                        }
                    } else {
                        "${mm.roundToInt()} مم"
                    }
                }
                IMPERIAL -> {
                    val totalInches = mm / MM_PER_INCH
                    if (totalInches >= 36f) {
                        val feet = (totalInches / 12f).toInt()
                        val remInches = totalInches - feet * 12f
                        String.format(Locale.US, "%d' %.1f\"", feet, remInches)
                    } else {
                        String.format(Locale.US, "%.1f\"", totalInches)
                    }
                }
            }
        }

        /**
         * Formats W x H x D dimensions in millimeters according to the active unit system.
         */
        fun formatDimensions(
            widthMm: Float,
            heightMm: Float,
            depthMm: Float,
            unitSystem: MeasurementUnitSystem
        ): String {
            return when (unitSystem) {
                METRIC -> "${widthMm.roundToInt()} × ${heightMm.roundToInt()} × ${depthMm.roundToInt()} مم"
                IMPERIAL -> {
                    val wIn = widthMm / MM_PER_INCH
                    val hIn = heightMm / MM_PER_INCH
                    val dIn = depthMm / MM_PER_INCH
                    String.format(Locale.US, "%.1f\" × %.1f\" × %.1f\" in", wIn, hIn, dIn)
                }
            }
        }

        /**
         * Formats linear length (stored in meters) as either meters ("4.20 م.ط") or feet ("13.8 ft").
         */
        fun formatLinearLength(meters: Float, unitSystem: MeasurementUnitSystem): String {
            return when (unitSystem) {
                METRIC -> String.format(Locale.US, "%.2f م.ط", meters)
                IMPERIAL -> String.format(Locale.US, "%.2f ft", meters * METERS_TO_FEET)
            }
        }

        /**
         * Formats surface area (stored in m²) as either square meters ("2.50 م²") or square feet ("26.9 sq.ft").
         */
        fun formatArea(sqMeters: Float, unitSystem: MeasurementUnitSystem): String {
            return when (unitSystem) {
                METRIC -> String.format(Locale.US, "%.2f م²", sqMeters)
                IMPERIAL -> String.format(Locale.US, "%.2f sq.ft", sqMeters * SQ_METERS_TO_SQ_FEET)
            }
        }

        /**
         * Converts a linear rate (per metre, already in the display
         * currency — see [com.example.core.i18n.RegionCurrency]) to the
         * active unit system rate (per metre or per foot). The currency
         * symbol comes from the active region, never a hardcoded `$`.
         */
        fun formatLinearRate(
            ratePerMeter: Float,
            unitSystem: MeasurementUnitSystem,
            currencySymbol: String = "$"
        ): String {
            return when (unitSystem) {
                METRIC -> String.format(Locale.US, "$currencySymbol%.0f / م.ط", ratePerMeter)
                IMPERIAL -> String.format(Locale.US, "$currencySymbol%.1f / ft", ratePerMeter / METERS_TO_FEET)
            }
        }

        /**
         * Converts an area rate (per m², already in the display currency)
         * to the active unit system rate (per m² or per sq.ft).
         */
        fun formatAreaRate(
            ratePerSqMeter: Float,
            unitSystem: MeasurementUnitSystem,
            currencySymbol: String = "$"
        ): String {
            return when (unitSystem) {
                METRIC -> String.format(Locale.US, "$currencySymbol%.0f / م²", ratePerSqMeter)
                IMPERIAL -> String.format(Locale.US, "$currencySymbol%.1f / sq.ft", ratePerSqMeter / SQ_METERS_TO_SQ_FEET)
            }
        }

        // ------------------------------------------------------------------
        // Phase D Slice 6 — real imperial input. Storage stays metric (mm);
        // these helpers translate between the stored mm value and the text
        // the user types in the active unit system.
        //
        // ONE input style, used by every length field:
        //   10'6"   10' 6"   10 ft 6 in   10 ft   6 in   6"   6 1/2"   10.5 ft
        // A bare number in imperial mode means inches (the field always
        // shows its unit, so the user sees the notation). Fractional inches
        // (6 1/2") are supported because workshop tape measures read that
        // way. Curly quotes are normalised to straight ones. Metric input
        // is a bare number in cm (the existing convention), with an
        // optional سم/cm suffix.
        //
        // Rounding rule: the converted value is rounded to the NEAREST
        // whole millimetre (1 in = 25.4 mm exactly); .5 rounds up. All
        // stored lengths are whole mm, so 10 ft -> 3048 mm exactly,
        // 6 in -> 152 mm (152.4) and 5'6" -> 1676 mm (1676.4).
        //
        // Display rounds inches to ONE decimal (same style as
        // [formatLength]), so the task round-trips read exactly as typed:
        // 3048 mm shows as 10' 0", 152 mm as 6", 1676 mm as 5' 6".
        // Honest limit: a stored value whose inch value is not near a
        // one-decimal boundary displays rounded (600 mm -> 23.6"), and
        // re-parsing that display can move it by at most 1 mm
        // (23.6" -> 599 mm). The field only stores a value when the user
        // edits the text, so merely opening a dialog never changes a
        // stored dimension.
        // ------------------------------------------------------------------

        private val FEET_PATTERN = Regex("""^(\d+(?:\.\d+)?)\s*(?:'|ft|feet)\s*(.*)$""")
        private val INCHES_DECIMAL_PATTERN = Regex("""^(\d+(?:\.\d+)?)\s*(?:"|in|inch|inches)?$""")
        private val INCHES_FRACTION_PATTERN = Regex("""^(\d+)\s+(\d+)/(\d+)\s*(?:"|in|inch|inches)?$""")
        private val INCHES_PURE_FRACTION_PATTERN = Regex("""^(\d+)/(\d+)\s*(?:"|in|inch|inches)?$""")

        /**
         * Parses a length the user typed, in the active unit system, into
         * stored millimetres (whole mm, see the rounding rule above).
         * Returns null for empty, non-numeric, negative or zero input —
         * callers keep the last good value, so invalid text never stores
         * garbage and never crashes.
         */
        fun parseLengthInput(text: String, unitSystem: MeasurementUnitSystem): Float? {
            val cleaned = text.trim()
            if (cleaned.isEmpty() || '-' in cleaned) return null
            return when (unitSystem) {
                METRIC -> parseMetricLength(cleaned)
                IMPERIAL -> parseImperialLength(cleaned)
            }
        }

        /** Metric input is a bare number in cm, with an optional سم/cm suffix. */
        fun parseMetricLength(text: String): Float? {
            val lower = text.trim().lowercase(Locale.US)
            val stripped = lower.removeSuffix("سم").removeSuffix("cm").trim()
            val cm = stripped.toFloatOrNull() ?: return null
            if (!cm.isFinite() || cm <= 0f) return null
            return (cm * 10f).roundToInt().toFloat()
        }

        /** Imperial input: feet/inches notation (see the Slice 6 note above). */
        fun parseImperialLength(text: String): Float? {
            val lower = text.trim().lowercase(Locale.US)
                .replace('’', '\'').replace('”', '"').replace('“', '"')
            if (lower.isEmpty() || '-' in lower) return null
            val feetMatch = FEET_PATTERN.matchEntire(lower)
            val totalInches: Float = if (feetMatch != null) {
                val feet = feetMatch.groupValues[1].toFloatOrNull() ?: return null
                val rest = feetMatch.groupValues[2].trim()
                val inches = if (rest.isEmpty()) 0f else parseInchesPart(rest) ?: return null
                feet * 12f + inches
            } else {
                parseInchesPart(lower) ?: return null
            }
            if (!totalInches.isFinite() || totalInches <= 0f) return null
            return (totalInches * MM_PER_INCH).roundToInt().toFloat()
        }

        /** Parses an inches-only part: `6`, `6.5`, `6"`, `6 in`, `6 1/2"`, `1/2"`. */
        private fun parseInchesPart(s: String): Float? {
            val t = s.trim()
            INCHES_FRACTION_PATTERN.matchEntire(t)?.let {
                val whole = it.groupValues[1].toFloatOrNull() ?: return null
                val num = it.groupValues[2].toFloatOrNull() ?: return null
                val den = it.groupValues[3].toFloatOrNull() ?: return null
                if (den == 0f) return null
                return whole + num / den
            }
            INCHES_PURE_FRACTION_PATTERN.matchEntire(t)?.let {
                val num = it.groupValues[1].toFloatOrNull() ?: return null
                val den = it.groupValues[2].toFloatOrNull() ?: return null
                if (den == 0f) return null
                return num / den
            }
            INCHES_DECIMAL_PATTERN.matchEntire(t)?.let {
                return it.groupValues[1].toFloatOrNull()
            }
            return null
        }

        /**
         * Formats a stored mm value as the text of an input field in the
         * active unit system. The text always carries its unit
         * ("400 سم" / "10' 0\"" / "6\""), so the user sees the notation
         * the field expects.
         */
        fun formatLengthForInput(mm: Float, unitSystem: MeasurementUnitSystem): String {
            return when (unitSystem) {
                METRIC -> {
                    val cm = mm / 10f
                    if (cm % 1f == 0f) "${cm.roundToInt()} سم"
                    else String.format(Locale.US, "%.1f سم", cm)
                }
                IMPERIAL -> formatImperialLengthForInput(mm)
            }
        }

        /** Imperial input text: "10' 0\"", "5' 6\"", "6\"", "3.9\"". */
        fun formatImperialLengthForInput(mm: Float): String {
            val totalInches = mm / MM_PER_INCH
            if (totalInches >= 12f) {
                val feet = (totalInches / 12f).toInt()
                val remInches = totalInches - feet * 12f
                return "$feet' ${formatInchesValue(remInches)}\""
            }
            return "${formatInchesValue(totalInches)}\""
        }

        /** Inches with one decimal, trailing ".0" dropped ("6", "5.5", "11.6"). */
        private fun formatInchesValue(inches: Float): String {
            val rounded = (inches * 10f).roundToInt() / 10f
            if (rounded % 1f == 0f) return rounded.toInt().toString()
            return String.format(Locale.US, "%.1f", rounded)
        }
    }
}
