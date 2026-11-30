package com.example

import androidx.compose.runtime.mutableStateOf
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
 * [enumStateSaver] / [nullableEnumStateSaver] helpers persist the entry
 * name and restore by name. These tests prove the save/restore round-trip
 * for the enums actually converted in the dialogs — pure JVM, no UI:
 * save must return the entry name, restore must return the same entry,
 * and an unknown name (renamed entry) must restore to null so
 * rememberSaveable falls back to the init value instead of crashing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EnumSaverTest {

    @Test
    fun enumSaver_roundTripsEveryConvertedEnum() {
        assertEquals(
            MaterialFinish.NATURAL_OAK,
            materialFinishStateSaver.restore(
                materialFinishStateSaver.save(mutableStateOf(MaterialFinish.NATURAL_OAK))
            )?.value
        )
        assertEquals(
            WallSide.NORTH,
            enumStateSaver(WallSide.entries).restore(
                enumStateSaver(WallSide.entries).save(mutableStateOf(WallSide.NORTH))
            )?.value
        )
        assertEquals(
            CinematicMoodPreset.ARCHITECTURAL_ULTRA_8K,
            enumStateSaver(CinematicMoodPreset.entries).restore(
                enumStateSaver(CinematicMoodPreset.entries).save(mutableStateOf(CinematicMoodPreset.ARCHITECTURAL_ULTRA_8K))
            )?.value
        )
        assertEquals(
            RenderResolutionPreset.UHD_4K,
            enumStateSaver(RenderResolutionPreset.entries).restore(
                enumStateSaver(RenderResolutionPreset.entries).save(mutableStateOf(RenderResolutionPreset.UHD_4K))
            )?.value
        )
        assertEquals(
            DoorStyle.SLAB_MODERN,
            enumStateSaver(DoorStyle.entries).restore(
                enumStateSaver(DoorStyle.entries).save(mutableStateOf(DoorStyle.SLAB_MODERN))
            )?.value
        )
        assertEquals(
            ExportTab.PDF_BLUEPRINT,
            enumStateSaver(ExportTab.entries).restore(
                enumStateSaver(ExportTab.entries).save(mutableStateOf(ExportTab.PDF_BLUEPRINT))
            )?.value
        )
    }

    @Test
    fun enumSaver_saveIsTheEntryName() {
        assertEquals(
            "SOUTH",
            enumStateSaver(WallSide.entries).save(mutableStateOf(WallSide.SOUTH))
        )
    }

    @Test
    fun materialFinishSaver_roundTripsByStableId() {
        // MaterialFinish is a data class, not an enum: it persists by `id`.
        assertEquals(
            "walnut",
            materialFinishStateSaver.save(mutableStateOf(MaterialFinish.WALNUT_DARK))
        )
        assertEquals(
            MaterialFinish.WALNUT_DARK,
            materialFinishStateSaver.restore("walnut")?.value
        )
        assertEquals(
            MaterialFinish.NATURAL_OAK,
            materialFinishStateSaver.restore("oak")?.value
        )
        // Unknown id restores to null (rememberSaveable falls back to init).
        assertNull(materialFinishStateSaver.restore("no_such_finish"))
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
    fun nullableEnumSaver_roundTripsNullAndEntry() {
        val saver = nullableEnumStateSaver(WallSide.entries)
        assertNull(saver.save(mutableStateOf<WallSide?>(null)))
        assertNull(saver.restore(null)?.value)
        assertEquals(
            WallSide.EAST,
            saver.restore(saver.save(mutableStateOf<WallSide?>(WallSide.EAST)))?.value
        )
        assertNull(saver.restore("NO_SUCH_SIDE"))
    }
}
