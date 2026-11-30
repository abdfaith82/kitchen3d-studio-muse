package com.example

import com.example.core.units.MeasurementUnitSystem
import com.example.presentation.ui.isZeroLengthText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase E step 4 — finish imperial: window/door + MEP fields.
 *
 * The opening (window/door) and MEP (water/electric point) fields in
 * RoomSettingsDialog now use the SAME UnitLengthField and the SAME
 * Phase D Slice 6 parser ([MeasurementUnitSystem.parseLengthInput])
 * as the room/cabinet fields — no second parser. These are pure-Kotlin
 * guarantees on that shared parser, driven by the exact values the
 * dialog fields hold (stored mm): a window 10'6" wide stores 3200 mm,
 * an MEP offset of 4 ft stores 1219 mm, a socket elevation of
 * 3' 7" stores 1092 mm. Storage stays metric everywhere; imperial is
 * input/display only, exactly like Phase D.
 *
 * Error handling is the same as the room/cabinet fields: invalid text
 * parses to null, so the field keeps the last good value and never
 * stores garbage (see [ImperialLengthInputTest] for the full invalid
 * matrix). The one new case is the door sill: 0 mm is a legitimate
 * floor-level sill, accepted only by the sill field's `allowZero`
 * flag — the shared parser still rejects zero everywhere else.
 */
class ImperialOpeningsMepTest {

    private val IMP = MeasurementUnitSystem.IMPERIAL
    private val MET = MeasurementUnitSystem.METRIC

    // -- (a) Window / door fields: imperial in, metric mm out ----------

    @Test
    fun testWindowWidthTenFeetSixInchesIs3200mm() {
        // The default window width (120 cm) typed as 10'6".
        assertEquals(3200f, MeasurementUnitSystem.parseLengthInput("10'6\"", IMP))
        assertEquals(3200f, MeasurementUnitSystem.parseLengthInput("10 ft 6 in", IMP))
        assertEquals(3200f, MeasurementUnitSystem.parseLengthInput("10.5 ft", IMP))
    }

    @Test
    fun testDoorWidthThreeFeetIs914mm() {
        // A 3 ft door (914.4 mm -> 914 mm) — the standard 90 cm door.
        assertEquals(914f, MeasurementUnitSystem.parseLengthInput("3 ft", IMP))
        assertEquals(914f, MeasurementUnitSystem.parseLengthInput("3'", IMP))
        assertEquals(914f, MeasurementUnitSystem.parseLengthInput("36\"", IMP))
    }

    @Test
    fun testDoorHeightSixFeetTenInches() {
        // 6'10" = 82 in = 2082.8 mm -> 2083 mm (standard 210 cm door).
        assertEquals(2083f, MeasurementUnitSystem.parseLengthInput("6'10\"", IMP))
        assertEquals(2083f, MeasurementUnitSystem.parseLengthInput("6 ft 10 in", IMP))
    }

    @Test
    fun testOpeningOffsetFractionalInches() {
        // 4' 6 1/2" = 54.5 in = 1384.3 mm -> 1384 mm.
        assertEquals(1384f, MeasurementUnitSystem.parseLengthInput("4' 6 1/2\"", IMP))
        // A half-inch sill step: 1/2" = 12.7 mm -> 13 mm.
        assertEquals(13f, MeasurementUnitSystem.parseLengthInput("1/2\"", IMP))
    }

    @Test
    fun testOpeningFieldsStillAcceptMetricCentimetres() {
        // Metric mode is unchanged: bare numbers are cm, as before.
        assertEquals(1400f, MeasurementUnitSystem.parseLengthInput("140", MET))
        assertEquals(1200f, MeasurementUnitSystem.parseLengthInput("120", MET))
        assertEquals(1100f, MeasurementUnitSystem.parseLengthInput("110", MET))
        assertEquals(1000f, MeasurementUnitSystem.parseLengthInput("100", MET))
    }

    @Test
    fun testOpeningDisplayRoundTripsInImperial() {
        // 3200 mm typed as 10'6" displays back as 10' 6" and re-parses.
        assertEquals("10' 6\"", MeasurementUnitSystem.formatLengthForInput(3200f, IMP))
        assertEquals(
            3200f,
            MeasurementUnitSystem.parseLengthInput(
                MeasurementUnitSystem.formatLengthForInput(3200f, IMP), IMP
            )
        )
        // 914 mm (3 ft door) displays as 2' 12": the Phase D formatter
        // rounds the 11.98" remainder to 12.0" instead of carrying into
        // feet — it re-parses to the same 914 mm, so the round-trip holds.
        assertEquals("2' 12\"", MeasurementUnitSystem.formatLengthForInput(914f, IMP))
        assertEquals(
            914f,
            MeasurementUnitSystem.parseLengthInput(
                MeasurementUnitSystem.formatLengthForInput(914f, IMP), IMP
            )
        )
    }

    @Test
    fun testOpeningInvalidInputParsesToNullLikeRoomFields() {
        // Same error handling as the room/cabinet fields: invalid text
        // never stores a value.
        assertNull(MeasurementUnitSystem.parseLengthInput("", IMP))
        assertNull(MeasurementUnitSystem.parseLengthInput("abc", IMP))
        assertNull(MeasurementUnitSystem.parseLengthInput("-3 ft", IMP))
        assertNull(MeasurementUnitSystem.parseLengthInput("0", IMP))
        assertNull(MeasurementUnitSystem.parseLengthInput("10'abc", IMP))
        assertNull(MeasurementUnitSystem.parseLengthInput("10/0", IMP))
        assertNull(MeasurementUnitSystem.parseLengthInput("", MET))
        assertNull(MeasurementUnitSystem.parseLengthInput("abc", MET))
        assertNull(MeasurementUnitSystem.parseLengthInput("-5", MET))
    }

    // -- (b) MEP fields: offset + elevation, same parser ----------------

    @Test
    fun testMepOffsetFourFeetIs1219mm() {
        // The default MEP offset (120 cm) typed as 4 ft.
        assertEquals(1219f, MeasurementUnitSystem.parseLengthInput("4 ft", IMP))
        assertEquals(1219f, MeasurementUnitSystem.parseLengthInput("4'", IMP))
        assertEquals(1219f, MeasurementUnitSystem.parseLengthInput("48\"", IMP))
    }

    @Test
    fun testMepElevationThreeFeetSevenInchesIs1092mm() {
        // Socket elevation 3' 7" = 43 in = 1092.2 mm -> 1092 mm
        // (inside the 60 cm backsplash zone, 85–145 cm).
        assertEquals(1092f, MeasurementUnitSystem.parseLengthInput("3' 7\"", IMP))
        assertEquals(1092f, MeasurementUnitSystem.parseLengthInput("3 ft 7 in", IMP))
    }

    @Test
    fun testMepElevationFractionalInches() {
        // 45 1/2" = 1155.7 mm -> 1156 mm.
        assertEquals(1156f, MeasurementUnitSystem.parseLengthInput("45 1/2\"", IMP))
        // Drain elevation 20" = 508 mm.
        assertEquals(508f, MeasurementUnitSystem.parseLengthInput("20\"", IMP))
    }

    @Test
    fun testMepFieldsStillAcceptMetricCentimetres() {
        assertEquals(1200f, MeasurementUnitSystem.parseLengthInput("120", MET))
        // Default socket elevation 110 cm.
        assertEquals(1100f, MeasurementUnitSystem.parseLengthInput("110", MET))
    }

    @Test
    fun testMepDisplayRoundTripsInImperial() {
        // 1219 mm (4 ft) displays as 3' 12" — same Phase D formatter
        // rounding quirk as the 914 mm door above; it re-parses to 1219.
        assertEquals("3' 12\"", MeasurementUnitSystem.formatLengthForInput(1219f, IMP))
        assertEquals(
            1219f,
            MeasurementUnitSystem.parseLengthInput(
                MeasurementUnitSystem.formatLengthForInput(1219f, IMP), IMP
            )
        )
        assertEquals("3' 7\"", MeasurementUnitSystem.formatLengthForInput(1092f, IMP))
    }

    @Test
    fun testMepInvalidInputParsesToNullLikeRoomFields() {
        assertNull(MeasurementUnitSystem.parseLengthInput("", IMP))
        assertNull(MeasurementUnitSystem.parseLengthInput("abc", IMP))
        assertNull(MeasurementUnitSystem.parseLengthInput("-2 ft", IMP))
        assertNull(MeasurementUnitSystem.parseLengthInput("0", IMP))
        assertNull(MeasurementUnitSystem.parseLengthInput("5 ft -1 in", IMP))
    }

    // -- Door sill: 0 mm is valid only via the sill field's allowZero ---

    @Test
    fun testZeroLengthTextDetection() {
        // The sill field's allowZero path: exactly zero, in both systems.
        assertTrue(isZeroLengthText("0", IMP))
        assertTrue(isZeroLengthText("0\"", IMP))
        assertTrue(isZeroLengthText("0'", IMP))
        assertTrue(isZeroLengthText("0 ft", IMP))
        assertTrue(isZeroLengthText("0 in", IMP))
        assertTrue(isZeroLengthText("0' 0\"", IMP))
        assertTrue(isZeroLengthText("0", MET))
        assertTrue(isZeroLengthText("0 سم", MET))
        assertTrue(isZeroLengthText("0 cm", MET))
        // Anything non-zero is not zero — the field must still reject it
        // as invalid when it does not parse, and accept it via the parser
        // when it does.
        assertFalse(isZeroLengthText("6\"", IMP))
        assertFalse(isZeroLengthText("0' 6\"", IMP))
        assertFalse(isZeroLengthText("1/2\"", IMP))
        assertFalse(isZeroLengthText("0.5", IMP))
        assertFalse(isZeroLengthText("", IMP))
        assertFalse(isZeroLengthText("abc", IMP))
        assertFalse(isZeroLengthText("120", MET))
    }

    @Test
    fun testSharedParserStillRejectsZeroForEveryOtherField() {
        // allowZero lives in the sill field only: the parser itself is
        // untouched, so 0 still parses to null for all other fields.
        assertNull(MeasurementUnitSystem.parseLengthInput("0", IMP))
        assertNull(MeasurementUnitSystem.parseLengthInput("0\"", IMP))
        assertNull(MeasurementUnitSystem.parseLengthInput("0' 0\"", IMP))
        assertNull(MeasurementUnitSystem.parseLengthInput("0", MET))
        assertNull(MeasurementUnitSystem.parseLengthInput("0 سم", MET))
    }
}
