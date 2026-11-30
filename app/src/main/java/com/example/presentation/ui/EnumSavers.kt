package com.example.presentation.ui

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import com.example.domain.model.MaterialFinish

/**
 * Phase D Slice 1 (audit F2 follow-up) — enums have no built-in
 * rememberSaveable saver, so every dialog selection held as an enum
 * (cabinet style, material, render mood, wall side, stroke type...)
 * silently reset to its default on rotation.
 *
 * These savers persist the selection as the enum entry's [Enum.name] and
 * restore it with [Enum.valueOf]-by-name. An unknown name (e.g. an entry
 * renamed between app versions) restores to null, and rememberSaveable
 * then falls back to the init value instead of crashing.
 *
 * Usage — replace `remember` with `rememberSaveable` on the selection:
 * ```
 * var doorStyle by rememberSaveable(stateSaver = enumStateSaver(DoorStyle.entries)) {
 *     mutableStateOf(DoorStyle.SLAB_MODERN)
 * }
 * ```
 * The saver is typed for the [MutableState] itself: rememberSaveable saves
 * the state object, so the saver must read/write `it.value`.
 */
internal fun <T : Enum<T>> enumStateSaver(entries: Array<T>): Saver<MutableState<T>, String> =
    Saver(
        save = { it.value.name },
        restore = { name -> entries.firstOrNull { it.name == name }?.let { mutableStateOf(it) } }
    )

/**
 * Nullable variant for selections that may be "none" (e.g. the catalog's
 * category filter). A null selection saves as null and restores as null.
 */
/**
 * MaterialFinish is a data class, not an enum — it has no `entries`, so the
 * enum saver above cannot cover it. It persists by its stable `id` against
 * [MaterialFinish.ALL_FINISHES]; an unknown id restores to null and
 * rememberSaveable falls back to the init value.
 */
internal val materialFinishStateSaver: Saver<MutableState<MaterialFinish>, String> =
    Saver(
        save = { it.value.id },
        restore = { id -> MaterialFinish.ALL_FINISHES.firstOrNull { it.id == id }?.let { mutableStateOf(it) } }
    )

internal fun <T : Enum<T>> nullableEnumStateSaver(entries: Array<T>): Saver<MutableState<T?>, String?> =
    Saver(
        save = { it.value?.name },
        restore = { name ->
            if (name == null) mutableStateOf(null)
            else entries.firstOrNull { it.name == name }?.let { mutableStateOf(it) }
        }
    )
