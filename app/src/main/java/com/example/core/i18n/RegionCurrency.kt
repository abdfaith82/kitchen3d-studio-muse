package com.example.core.i18n

import com.example.core.units.MeasurementUnitSystem
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/**
 * Phase D Slice 5 — real currency in costing / BOM.
 *
 * Before this slice every price in the app was a hardcoded US-dollar
 * amount (`"$%.0f"` on a USD base rate of $320 / linear metre), while
 * the region's own currency (`KitchenRegion.currencyCode` /
 * `currencySymbol`) appeared only as a label in the Global Studio card.
 * All cost displays now convert the stored USD amount into the active
 * region's currency and format it with that region's locale
 * conventions (grouping / decimal separators, currency symbol) via
 * [NumberFormat.getCurrencyInstance].
 *
 * Conversion approach — FIXED REFERENCE RATES, not live rates.
 * The app has no network rate feed and must never claim live prices, so
 * conversion uses the fixed reference rates below, dated
 * [REFERENCE_RATES_AS_OF]. They are approximate showroom reference
 * rates (AED is pegged to the dollar, so its rate is exact; the others
 * are rounded reference values, not market rates and not for commercial
 * quotes). The reference date is shown next to the costs in the BOM
 * dialog ([referenceNote]), so the user always sees that the numbers
 * are reference conversions. All stored costs stay in USD
 * (`totalCostUsd`, `BASE_RATE_PER_LINEAR_METER_USD`, …); conversion
 * happens only at display time, so changing the region re-renders every
 * visible cost in the new currency with no stale `$` left on screen.
 */
object RegionCurrency {

    /** Date of the fixed reference rates below (ISO). Shown to the user. */
    const val REFERENCE_RATES_AS_OF = "2026-11-30"

    /**
     * Fixed reference units of the region currency per 1 USD, as of
     * [REFERENCE_RATES_AS_OF]. Approximate reference rates, NOT live
     * market rates: AED 3.6725 (the dirham is pegged to the dollar),
     * EUR 0.92, BRL 5.45, JPY 157.0. USD is 1.0 by definition.
     */
    fun ratePerUsd(region: KitchenRegion): Double =
        when (region.currencyCode) {
            "AED" -> 3.6725
            "EUR" -> 0.92
            "BRL" -> 5.45
            "JPY" -> 157.0
            else -> 1.0 // USD and any future USD-pegged region
        }

    /** Converts a stored USD amount into the region currency (reference rate). */
    fun convertFromUsd(amountUsd: Double, region: KitchenRegion): Double =
        amountUsd * ratePerUsd(region)

    /** Locale used to format amounts for [region] (its default language). */
    fun localeFor(region: KitchenRegion): Locale =
        Locale.forLanguageTag(region.defaultLanguage.code)

    /**
     * Formats a stored USD amount as money in the region currency:
     * converted at the reference rate, rendered with the region locale's
     * grouping/decimal conventions and the region currency symbol/code.
     * Whole units by default (matches the old `"$%.0f"` style); pass
     * [fractionDigits] for per-foot/per-m² rates that need a decimal.
     */
    fun formatCost(
        amountUsd: Double,
        region: KitchenRegion,
        locale: Locale = localeFor(region),
        fractionDigits: Int = 0
    ): String {
        val format = NumberFormat.getCurrencyInstance(locale).apply {
            currency = Currency.getInstance(region.currencyCode)
            maximumFractionDigits = fractionDigits
            minimumFractionDigits = fractionDigits
        }
        return format.format(convertFromUsd(amountUsd, region))
    }

    /** [formatCost] for Float amounts (all stored costs are Float). */
    fun formatCost(
        amountUsd: Float,
        region: KitchenRegion,
        locale: Locale = localeFor(region),
        fractionDigits: Int = 0
    ): String = formatCost(amountUsd.toDouble(), region, locale, fractionDigits)

    /**
     * Region-aware linear rate label ("AED1,175 / م.ط" / "$98 / ft"):
     * the USD $/m rate is converted to the region currency first, then
     * [MeasurementUnitSystem.formatLinearRate] divides by feet for the
     * imperial system. The rate label keeps the US number style (the
     * underlying formatter is `Locale.US`); [formatCost] is the
     * locale-aware formatter for money amounts.
     */
    fun formatLinearRate(
        ratePerMeterUsd: Float,
        unitSystem: MeasurementUnitSystem,
        region: KitchenRegion
    ): String {
        val converted = convertFromUsd(ratePerMeterUsd.toDouble(), region).toFloat()
        return MeasurementUnitSystem.formatLinearRate(converted, unitSystem, region.currencySymbol)
    }

    /** Region-aware area rate label ("AED680 / م²" / "€85 / sq.ft"). */
    fun formatAreaRate(
        ratePerSqMeterUsd: Float,
        unitSystem: MeasurementUnitSystem,
        region: KitchenRegion
    ): String {
        val converted = convertFromUsd(ratePerSqMeterUsd.toDouble(), region).toFloat()
        return MeasurementUnitSystem.formatAreaRate(converted, unitSystem, region.currencySymbol)
    }

    /**
     * Short honest note shown next to costs, in the region's language
     * (Arabic, otherwise English): reference rates, dated, not live.
     */
    fun referenceNote(language: AppLanguage): String =
        when (language) {
            AppLanguage.ARABIC ->
                "الأسعار بعملة المنطقة بسعر صرف مرجعي بتاريخ $REFERENCE_RATES_AS_OF — ليست أسعار صرف حية."
            else ->
                "Prices in the region currency at a reference rate dated " +
                    "$REFERENCE_RATES_AS_OF — not live exchange rates."
        }
}
