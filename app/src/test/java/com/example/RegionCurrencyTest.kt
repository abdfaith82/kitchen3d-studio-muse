package com.example

import com.example.core.i18n.AppLanguage
import com.example.core.i18n.KitchenRegion
import com.example.core.i18n.RegionCurrency
import com.example.core.units.MeasurementUnitSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * Phase D Slice 5 — real currency in costing / BOM. Pure-Kotlin
 * guarantees, no Android needed: every region converts the stored USD
 * amount at its fixed reference rate, formats with its own currency
 * symbol/code, and a region change changes the displayed currency.
 * The rates are fixed references dated [RegionCurrency.REFERENCE_RATES_AS_OF],
 * never live rates — the note test pins that honesty in place.
 */
class RegionCurrencyTest {

    @Test
    fun testUsdRegionIsIdentity() {
        assertEquals(1.0, RegionCurrency.ratePerUsd(KitchenRegion.NORTH_AMERICA), 0.0)
        assertEquals(250.0, RegionCurrency.convertFromUsd(250.0, KitchenRegion.NORTH_AMERICA), 0.0)
    }

    @Test
    fun testAedConversionUsesPeggedRate() {
        // AED is pegged to the dollar: 1 USD = 3.6725 AED, exact.
        assertEquals(367.25, RegionCurrency.convertFromUsd(100.0, KitchenRegion.MENA_GULF), 0.001)
    }

    @Test
    fun testEuroConversion() {
        assertEquals(92.0, RegionCurrency.convertFromUsd(100.0, KitchenRegion.EUROPE), 0.001)
    }

    @Test
    fun testYenConversion() {
        assertEquals(15_700.0, RegionCurrency.convertFromUsd(100.0, KitchenRegion.EAST_ASIA), 0.001)
    }

    @Test
    fun testRealConversion() {
        assertEquals(545.0, RegionCurrency.convertFromUsd(100.0, KitchenRegion.BRAZIL_LATAM), 0.001)
    }

    @Test
    fun testUsdFormatsWithDollarAndGrouping() {
        assertEquals("$1,234", RegionCurrency.formatCost(1234.0, KitchenRegion.NORTH_AMERICA, Locale.US))
        assertEquals("$100", RegionCurrency.formatCost(100.0, KitchenRegion.NORTH_AMERICA, Locale.US))
    }

    @Test
    fun testEuroFormatsWithEuroSymbolNotDollar() {
        val formatted = RegionCurrency.formatCost(100.0, KitchenRegion.EUROPE, Locale.US)
        assertTrue("Expected € in '$formatted'", formatted.contains("€"))
        assertTrue("Expected 92 in '$formatted'", formatted.contains("92"))
        assertFalse("Dollar leaked into euro price '$formatted'", formatted.contains("$"))
    }

    @Test
    fun testAedFormatsWithAedCode() {
        val formatted = RegionCurrency.formatCost(100.0, KitchenRegion.MENA_GULF, Locale.US)
        assertTrue("Expected AED in '$formatted'", formatted.contains("AED"))
        assertTrue("Expected 367 in '$formatted'", formatted.contains("367"))
        assertFalse("Dollar leaked into dirham price '$formatted'", formatted.contains("$"))
    }

    @Test
    fun testYenFormatsWithYenSymbolAndGrouping() {
        val formatted = RegionCurrency.formatCost(100.0, KitchenRegion.EAST_ASIA, Locale.US)
        assertTrue("Expected ¥ in '$formatted'", formatted.contains("¥"))
        assertTrue("Expected grouped 15,700 in '$formatted'", formatted.contains("15,700"))
    }

    @Test
    fun testRealFormatsWithRealSymbol() {
        val formatted = RegionCurrency.formatCost(100.0, KitchenRegion.BRAZIL_LATAM, Locale.US)
        assertTrue("Expected R$ in '$formatted'", formatted.contains("R$"))
        assertTrue("Expected 545 in '$formatted'", formatted.contains("545"))
    }

    @Test
    fun testRegionDefaultLocaleFormatsWithRegionSymbol() {
        // Default locale path (no explicit locale): MENA renders the
        // dirham symbol with Arabic locale conventions.
        val formatted = RegionCurrency.formatCost(100.0, KitchenRegion.MENA_GULF)
        assertTrue("Expected د.إ in '$formatted'", formatted.contains("د.إ"))
        assertFalse("Dollar leaked into default-locale price '$formatted'", formatted.contains("$"))
    }

    @Test
    fun testChangingRegionChangesDisplayedCurrency() {
        val usd = Locale.US
        val mena = RegionCurrency.formatCost(100.0, KitchenRegion.MENA_GULF, usd)
        val europe = RegionCurrency.formatCost(100.0, KitchenRegion.EUROPE, usd)
        val northAmerica = RegionCurrency.formatCost(100.0, KitchenRegion.NORTH_AMERICA, usd)
        val eastAsia = RegionCurrency.formatCost(100.0, KitchenRegion.EAST_ASIA, usd)
        val brazil = RegionCurrency.formatCost(100.0, KitchenRegion.BRAZIL_LATAM, usd)
        assertNotEquals(mena, europe)
        assertNotEquals(europe, northAmerica)
        assertNotEquals(northAmerica, eastAsia)
        assertNotEquals(eastAsia, brazil)
        assertTrue(mena.contains("AED"))
        assertTrue(europe.contains("€"))
        assertTrue(northAmerica.contains("$"))
        assertTrue(eastAsia.contains("¥"))
        assertTrue(brazil.contains("R$"))
    }

    @Test
    fun testGermanLocaleUsesEuroGroupingConventions() {
        val formatted = RegionCurrency.formatCost(100.0, KitchenRegion.EUROPE, Locale.GERMANY)
        assertTrue("Expected € in '$formatted'", formatted.contains("€"))
        assertTrue("Expected 92 in '$formatted'", formatted.contains("92"))
    }

    @Test
    fun testReferenceRatesAreDatedAndDeclaredNotLive() {
        assertEquals("2026-11-30", RegionCurrency.REFERENCE_RATES_AS_OF)
        val arNote = RegionCurrency.referenceNote(AppLanguage.ARABIC)
        assertTrue(arNote.contains("2026-11-30"))
        assertTrue(arNote.contains("ليست أسعار صرف حية"))
        val enNote = RegionCurrency.referenceNote(AppLanguage.ENGLISH)
        assertTrue(enNote.contains("2026-11-30"))
        assertTrue(enNote.contains("not live"))
    }

    @Test
    fun testRateLabelsUseRegionCurrency() {
        // $320 / linear metre -> AED1,175 / م.ط at the reference rate.
        val linearMena = RegionCurrency.formatLinearRate(
            320f, MeasurementUnitSystem.METRIC, KitchenRegion.MENA_GULF
        )
        assertTrue("Expected د.إ in '$linearMena'", linearMena.contains("د.إ"))
        assertTrue("Expected 1175 in '$linearMena'", linearMena.contains("1175"))
        assertFalse("Dollar leaked into rate label '$linearMena'", linearMena.contains("$"))
        // $185 / m² -> €170 / م².
        val areaEurope = RegionCurrency.formatAreaRate(
            185f, MeasurementUnitSystem.METRIC, KitchenRegion.EUROPE
        )
        assertTrue("Expected € in '$areaEurope'", areaEurope.contains("€"))
        assertTrue("Expected 170 in '$areaEurope'", areaEurope.contains("170"))
        // Imperial USD rate still divides by feet: $320/m -> $97.5/ft.
        val linearUs = RegionCurrency.formatLinearRate(
            320f, MeasurementUnitSystem.IMPERIAL, KitchenRegion.NORTH_AMERICA
        )
        assertTrue("Expected \$97.5 / ft in '$linearUs'", linearUs.contains("\$97.5 / ft"))
    }
}
