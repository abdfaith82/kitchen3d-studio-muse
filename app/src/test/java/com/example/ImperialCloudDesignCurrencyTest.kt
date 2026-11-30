package com.example

import com.example.core.i18n.KitchenRegion
import com.example.core.i18n.RegionCurrency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Phase E step 4 — cloud-designs list `$` fix.
 *
 * The cloud-designs list used to print the stored historical USD amount
 * with a hardcoded "$" (`"Total: $%4$.0f"`) in every region. Decision:
 * CONVERT, not just relabel — the data model carries exactly what the
 * conversion needs (CloudDesign.totalCostUsd, a stored USD amount) and
 * the dialog already has the user's region (uiState.kitchenRegion, the
 * same value the save-to-cloud button just above already converts
 * with). So the list now formats through the SAME Phase D Slice 5
 * mechanism ([RegionCurrency.formatCost]) with the SAME fixed reference
 * rates dated 2026-11-30 — not live rates, and never silently relabelled
 * as another currency: a USD-region user still sees "$", a Gulf user
 * sees the AED-converted amount, a European user sees euros.
 *
 * Pure-Kotlin guarantees, no Android needed: the conversion/formatting
 * behaviour, plus a direct read of the two strings.xml files pinning
 * that the template itself no longer contains a "$" and now takes the
 * pre-formatted cost as %4$s.
 */
class ImperialCloudDesignCurrencyTest {

    // -- The conversion the list now applies -----------------------------

    @Test
    fun testCloudTotalConvertsToRegionCurrency() {
        // 1200 USD at the pegged AED rate (3.6725) = 4407 AED.
        assertEquals(4407.0, RegionCurrency.convertFromUsd(1200.0, KitchenRegion.MENA_GULF), 0.001)
        // 1200 USD in euros at the reference rate (0.92) = 1104 EUR.
        assertEquals(1104.0, RegionCurrency.convertFromUsd(1200.0, KitchenRegion.EUROPE), 0.001)
        // The USD region is the identity: 1200 USD stays 1200 USD.
        assertEquals(1200.0, RegionCurrency.convertFromUsd(1200.0, KitchenRegion.NORTH_AMERICA), 0.0)
    }

    @Test
    fun testCloudTotalFormatsWithRegionCurrencyNotDollar() {
        val aed = RegionCurrency.formatCost(1200.0, KitchenRegion.MENA_GULF, Locale.US)
        assertTrue("Expected AED in '$aed'", aed.contains("AED"))
        assertTrue("Expected 4,407 in '$aed'", aed.contains("4,407"))
        assertFalse("Dollar leaked into dirham total '$aed'", aed.contains("$"))

        val eur = RegionCurrency.formatCost(1200.0, KitchenRegion.EUROPE, Locale.US)
        assertTrue("Expected € in '$eur'", eur.contains("€"))
        assertTrue("Expected 1,104 in '$eur'", eur.contains("1,104"))
        assertFalse("Dollar leaked into euro total '$eur'", eur.contains("$"))

        val jpy = RegionCurrency.formatCost(1200.0, KitchenRegion.EAST_ASIA, Locale.US)
        assertTrue("Expected ¥ in '$jpy'", jpy.contains("¥"))
        assertTrue("Expected 188,400 in '$jpy'", jpy.contains("188,400"))
        assertFalse("Dollar leaked into yen total '$jpy'", jpy.contains("$"))
    }

    @Test
    fun testCloudTotalInUsdRegionStillShowsDollarHonestly() {
        // Conversion is honest, not a relabel: the USD region keeps "$"
        // because the amount really is dollars there.
        val usd = RegionCurrency.formatCost(1200.0, KitchenRegion.NORTH_AMERICA, Locale.US)
        assertEquals("\$1,200", usd)
    }

    @Test
    fun testReferenceRatesAreDatedNotLive() {
        // The conversion the list uses is the dated reference-rate
        // mechanism, pinned so a future "live rates" change cannot
        // silently alter what the list shows.
        assertEquals("2026-11-30", RegionCurrency.REFERENCE_RATES_AS_OF)
    }

    // -- The template itself no longer hardcodes "$" ---------------------

    private fun loadStrings(relative: String): Map<String, String> {
        val candidates = listOf(File(relative), File("app/$relative"))
        val found = candidates.firstOrNull { it.exists() }
        assertTrue("strings file not found: $relative", found != null)
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(found!!)
        val out = mutableMapOf<String, String>()
        val nodes = doc.getElementsByTagName("string")
        for (i in 0 until nodes.length) {
            val el = nodes.item(i)
            out[el.attributes.getNamedItem("name").nodeValue] = el.textContent ?: ""
        }
        return out
    }

    @Test
    fun testCloudDesignsTemplateHasNoHardcodedDollar() {
        // Both locales that carry the key: the "$" is gone and the cost
        // arrives pre-formatted as %4$s (RegionCurrency.formatCost).
        for (locale in listOf("values", "values-en")) {
            val strings = loadStrings("src/main/res/$locale/strings.xml")
            val template = strings["projects_cloud_design_dims"]
            assertTrue("missing projects_cloud_design_dims in $locale", template != null)
            // A "$" directly before a format specifier ("$%4$.0f") is the
            // hardcoded currency sign. (Every positional placeholder
            // legitimately contains "$" — "%1$", "%2$" — so a bare
            // contains("$") would always fail.)
            assertFalse(
                "Hardcoded \$ still in $locale template: '$template'",
                template!!.contains("\$%")
            )
            assertTrue(
                "Expected pre-formatted cost %4\$s in $locale template: '$template'",
                template.contains("%4\$s")
            )
            // The other placeholders are untouched.
            assertTrue(template.contains("%1\$"))
            assertTrue(template.contains("%2\$"))
            assertTrue(template.contains("%3\$d"))
        }
    }
}
