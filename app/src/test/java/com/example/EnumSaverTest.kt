package com.example

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import com.example.core.cam.DoorStyle
import com.example.core.filament.CinematicMoodPreset
import com.example.core.filament.RenderResolutionPreset
import com.example.domain.model.MaterialFinish
import com.example.domain.model.WallSide
import com.example.presentation.ui.ExportTab
import com.example.presentation.ui.enumStateSaver
import com.example.presentation.ui.materialFinishStateSaver
import com.example.presentation.ui.nullableEnumStateSaver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Phase D Slice 1 — enum Savers (audit F2 follow-up).
 *
 * Dialog enum selections (cabinet style, material, render mood...) reset on
 * rotation because rememberSaveable has no built-in saver for enums. The
 * [enumStateSaver] / [nullableEnumStateSaver] / [materialFinishStateSaver]
 * helpers persist the entry name (or the material's stable id) and restore
 * by name. These tests prove the save/restore round-trip for the enums
 * actually converted in the dialogs — pure JVM, no UI: save must return
 * the entry name, restore must return the same entry, and an unknown name
 * (renamed entry) must restore to null so rememberSaveable falls back to
 * the init value instead of crashing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EnumSaverTest {

    // Saver.save is declared as `fun SaverScope.save(value: T)` — it only
    // resolves inside a SaverScope receiver. Run it in a trivial scope
    // that accepts every value (production save never hits canBeSaved here:
    // rememberSaveable supplies the real scope).
    private val testSaverScope = object : SaverScope {
        override fun canBeSaved(value: Any): Boolean = true
    }

    private fun <T> Saver<T, String>.saveValue(value: T): String =
        with(testSaverScope) { save(value) } ?: ""

    @Test
    fun enumSaver_roundTripsEveryConvertedEnum() {
        assertEquals(
            MaterialFinish.NATURAL_OAK,
            materialFinishStateSaver.restore(
                materialFinishStateSaver.saveValue(MaterialFinish.NATURAL_OAK)
            )
        )
        assertEquals(
            WallSide.NORTH,
            enumStateSaver(WallSide.entries).restore(
                enumStateSaver(WallSide.entries).saveValue(WallSide.NORTH)
            )
        )
        assertEquals(
            CinematicMoodPreset.ARCHITECTURAL_ULTRA_8K,
            enumStateSaver(CinematicMoodPreset.entries).restore(
                enumStateSaver(CinematicMoodPreset.entries).saveValue(CinematicMoodPreset.ARCHITECTURAL_ULTRA_8K)
            )
        )
        assertEquals(
            RenderResolutionPreset.UHD_4K,
            enumStateSaver(RenderResolutionPreset.entries).restore(
                enumStateSaver(RenderResolutionPreset.entries).saveValue(RenderResolutionPreset.UHD_4K)
            )
        )
        assertEquals(
            DoorStyle.SLAB_MODERN,
            enumStateSaver(DoorStyle.entries).restore(
                enumStateSaver(DoorStyle.entries).saveValue(DoorStyle.SLAB_MODERN)
            )
        )
        assertEquals(
            ExportTab.PDF_BLUEPRINT,
            enumStateSaver(ExportTab.entries).restore(
                enumStateSaver(ExportTab.entries).saveValue(ExportTab.PDF_BLUEPRINT)
            )
        )
    }

    @Test
    fun enumSaver_saveIsTheEntryName() {
        assertEquals(
            "SOUTH",
            enumStateSaver(WallSide.entries).saveValue(WallSide.SOUTH)
        )
    }

    @Test
    fun enumSaver_unknownNameRestoresNull() {
        // A renamed/removed entry must not crash restore: null lets
        // rememberSaveable fall back to the dialog's init value.
        assertNull(materialFinishStateSaver.restore("no_such_finish"))
        assertNull(enumStateSaver(WallSide.entries).restore("NO_SUCH_SIDE"))
        assertNull(enumStateSaver(CinematicMoodPreset.entries).restore("NO_SUCH_MOOD"))
    }

    @Test
    fun materialFinishSaver_roundTripsByStableId() {
        // MaterialFinish is a data class, not an enum: it persists by `id`.
        assertEquals(
            "walnut",
            materialFinishStateSaver.saveValue(MaterialFinish.WALNUT_DARK)
        )
        assertEquals(
            MaterialFinish.WALNUT_DARK,
            materialFinishStateSaver.restore("walnut")
        )
        assertEquals(
            MaterialFinish.NATURAL_OAK,
            materialFinishStateSaver.restore("oak")
        )
        // Unknown id restores to null (rememberSaveable falls back to init).
        assertNull(materialFinishStateSaver.restore("no_such_finish"))
    }

    @Test
    fun nullableEnumSaver_roundTripsNullAndEntry() {
        val saver = nullableEnumStateSaver(WallSide.entries)
        // Null saves as the empty-string sentinel (Saver forbids String?).
        assertEquals("", saver.saveValue(null))
        assertNull(saver.restore(""))
        assertEquals(
            WallSide.EAST,
            saver.restore(saver.saveValue(WallSide.EAST))
        )
        assertNull(saver.restore("NO_SUCH_SIDE"))
    }
}
