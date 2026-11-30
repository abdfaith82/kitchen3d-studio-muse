package com.example

import com.example.core.units.MeasurementUnitSystem
import com.example.data.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase D Slice 6 — real imperial input. Pure-Kotlin guarantees, no
 * Android needed: the same parser the room and cabinet fields use
 * converts typed feet/inches text to stored whole millimetres
 * (1 in = 25.4 mm exactly, rounded to the nearest mm), and the
 * formatter shows the stored value back in the same notation.
 *
 * Storage stays metric — nothing here touches the project model; the
 * conversion lives only between the text field and the stored mm value.
 * Persistence of the unit choice itself is covered by
 * [SettingsRepositoryTest] (DataStore round-trip + ViewModel restore);
 * the last test here pins that the persisted value is what selects
 * the parser, so a stored IMPERIAL really drives imperial input.
 */
class ImperialLengthInputTest {

    private val IMP = MeasurementUnitSystem.IMPERIAL
    private val MET = MeasurementUnitSystem.METRIC

    @Test
    fun testTenFeetIs3048mmExactly() {
        assertEquals(3048f, MeasurementUnitSystem.parseLengthInput("10 ft", IMP))
        assertEquals(3048f, MeasurementUnitSystem.parseLengthInput("10'", IMP))
        assertEquals(3048f, MeasurementUnitSystem.parseLengthInput("10 ft", IMP))
        assertEquals(3048f, MeasurementUnitSystem.parseLengthInput("10' 0\"", IMP))
    }

    @Test
    fun testSixInchesRoundsTo152mm() {
        // 6 in = 152.4 mm -> nearest whole mm is 152.
        assertEquals(152f, MeasurementUnitSystem.parseLengthInput("6 in", IMP))
        assertEquals(152f, MeasurementUnitSystem.parseLengthInput("6\"", IMP))
        assertEquals(152f, MeasurementUnitSystem.parseLengthInput("6", IMP))
    }

    @Test
    fun testFeetAndInchesValue() {
        // 5'6" = 66 in = 1676.4 mm -> 1676 mm.
        assertEquals(1676f, MeasurementUnitSystem.parseLengthInput("5'6\"", IMP))
        assertEquals(1676f, MeasurementUnitSystem.parseLengthInput("5' 6\"", IMP))
        assertEquals(1676f, MeasurementUnitSystem.parseLengthInput("5 ft 6 in", IMP))
        assertEquals(1676f, MeasurementUnitSystem.parseLengthInput("5ft6in", IMP))
        assertEquals(152f, MeasurementUnitSystem.parseLengthInput("0'6\"", IMP))
    }

    @Test
    fun testFractionalInchesAndDecimalFeet() {
        // 6 1/2" = 165.1 mm -> 165 mm; 1/2" = 12.7 mm -> 13 mm.
        assertEquals(165f, MeasurementUnitSystem.parseLengthInput("6 1/2\"", IMP))
        assertEquals(13f, MeasurementUnitSystem.parseLengthInput("1/2\"", IMP))
        // 10.5 ft = 3200.4 mm -> 3200 mm.
        assertEquals(3200f, MeasurementUnitSystem.parseLengthInput("10.5 ft", IMP))
        assertEquals(3200f, MeasurementUnitSystem.parseLengthInput("10'6\"", IMP))
    }

    @Test
    fun testDisplayRoundTripForTheTaskExamples() {
        // Enter 10 ft -> stored 3048 mm -> displays 10 ft.
        assertEquals("10' 0\"", MeasurementUnitSystem.formatLengthForInput(3048f, IMP))
        assertEquals(3048f, MeasurementUnitSystem.parseLengthInput(
            MeasurementUnitSystem.formatLengthForInput(3048f, IMP), IMP))
        // Enter 6 in -> stored 152 mm -> displays 6 in.
        assertEquals("6\"", MeasurementUnitSystem.formatLengthForInput(152f, IMP))
        assertEquals(152f, MeasurementUnitSystem.parseLengthInput(
            MeasurementUnitSystem.formatLengthForInput(152f, IMP), IMP))
        // Enter 5'6" -> stored 1676 mm -> displays 5'6".
        assertEquals("5' 6\"", MeasurementUnitSystem.formatLengthForInput(1676f, IMP))
        assertEquals(1676f, MeasurementUnitSystem.parseLengthInput(
            MeasurementUnitSystem.formatLengthForInput(1676f, IMP), IMP))
    }

    @Test
    fun testDisplayRoundsInchesToOneDecimalWithinOneMillimetre() {
        // 600 mm = 23.622" displays as 23.6" (1' 11.6"); re-parsing that
        // display moves it by at most 1 mm (599 mm) — the documented
        // honest limit of the one-decimal display. The field only stores
        // a value when the user edits the text, so opening a dialog
        // never changes a stored dimension.
        val displayed = MeasurementUnitSystem.formatLengthForInput(600f, IMP)
        assertEquals("1' 11.6\"", displayed)
        val reparsed = MeasurementUnitSystem.parseLengthInput(displayed, IMP)!!
        assertTrue(reparsed in 599f..601f)
    }

    @Test
    fun testMetricInputIsCentimetresAsBefore() {
        assertEquals(1200f, MeasurementUnitSystem.parseLengthInput("120", MET))
        assertEquals(125f, MeasurementUnitSystem.parseLengthInput("12.5", MET))
        assertEquals(4000f, MeasurementUnitSystem.parseLengthInput("400 سم", MET))
        assertEquals(600f, MeasurementUnitSystem.parseLengthInput("60 cm", MET))
        assertEquals("400 سم", MeasurementUnitSystem.formatLengthForInput(4000f, MET))
        assertEquals("405.5 سم", MeasurementUnitSystem.formatLengthForInput(4055f, MET))
        assertEquals("304.8 سم", MeasurementUnitSystem.formatLengthForInput(3048f, MET))
    }

    @Test
    fun testInvalidInputParsesToNullNeverCrashesNeverStoresGarbage() {
        assertNull(MeasurementUnitSystem.parseLengthInput("", IMP))
        assertNull(MeasurementUnitSystem.parseLengthInput("   ", IMP))
        assertNull(MeasurementUnitSystem.parseLengthInput("abc", IMP))
        assertNull(MeasurementUnitSystem.parseLengthInput("-5 ft", IMP))
        assertNull(MeasurementUnitSystem.parseLengthInput("0", IMP))
        assertNull(MeasurementUnitSystem.parseLengthInput("0'0\"", IMP))
        assertNull(MeasurementUnitSystem.parseLengthInput("10/0", IMP))
        assertNull(MeasurementUnitSystem.parseLengthInput("10'abc", IMP))
        assertNull(MeasurementUnitSystem.parseLengthInput("5 ft -2 in", IMP))
        assertNull(MeasurementUnitSystem.parseLengthInput("12.5.3", IMP))
        assertNull(MeasurementUnitSystem.parseLengthInput("10 1/2 ft", IMP))
        assertNull(MeasurementUnitSystem.parseLengthInput("", MET))
        assertNull(MeasurementUnitSystem.parseLengthInput("abc", MET))
        assertNull(MeasurementUnitSystem.parseLengthInput("-3", MET))
        assertNull(MeasurementUnitSystem.parseLengthInput("0", MET))
    }

    @Test
    fun testPersistedUnitPreferenceDrivesTheInputMode() {
        // The persisted value (AppSettings.unitSystem, restored from
        // DataStore — see SettingsRepositoryTest) is what selects the
        // parser: the same typed "10" is 10 inches when IMPERIAL is
        // stored and 10 cm when METRIC is stored.
        val imperial = AppSettings(unitSystemName = "IMPERIAL")
        assertEquals(MeasurementUnitSystem.IMPERIAL, imperial.unitSystem)
        assertEquals(254f, MeasurementUnitSystem.parseLengthInput("10", imperial.unitSystem))

        val metric = AppSettings(unitSystemName = "METRIC")
        assertEquals(MeasurementUnitSystem.METRIC, metric.unitSystem)
        assertEquals(100f, MeasurementUnitSystem.parseLengthInput("10", metric.unitSystem))

        // Fresh installs default to metric, as before.
        assertEquals(MeasurementUnitSystem.METRIC, AppSettings().unitSystem)
    }
}
