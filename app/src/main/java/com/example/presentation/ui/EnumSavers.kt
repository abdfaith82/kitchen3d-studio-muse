package com.example.presentation.ui

import androidx.compose.runtime.saveable.Saver
import com.example.domain.model.MaterialFinish

/**
 * Phase D Slice 1 (audit F2 follow-up) — enums have no built-in
 * rememberSaveable saver, so every dialog selection held as an enum
 * (cabinet style, material, render mood, wall side, stroke type...)
 * silently reset to its default on rotation.
 *
 * These savers persist the selection as the enum entry's [Enum.name] and
 * restore it by name. An unknown name (e.g. an entry renamed between app
 * versions) restores to null, and rememberSaveable then falls back to the
 * init value instead of crashing.
 *
 * Shape note (verified against the Compose source): the `stateSaver`
 * overload of rememberSaveable takes `Saver<T, …>` where T is the VALUE
 * inside the MutableState — the framework wraps it with
 * `mutableStateSaver` itself. A saver typed for the MutableState object
 * does NOT type-check. Usage:
 * ```
 * var doorStyle by rememberSaveable(stateSaver = enumStateSaver(DoorStyle.entries)) {
 *     mutableStateOf(DoorStyle.SLAB_MODERN)
 * }
 * ```
 */
internal fun <T : Enum<T>> enumStateSaver(entries: List<T>): Saver<T, String> =
    Saver(
        save = { it.name },
        restore = { name -> entries.firstOrNull { it.name == name } }
    )

/**
 * Nullable variant for selections that may be "none" (e.g. the catalog's
 * category filter). A null selection saves as the empty string — a
 * nullable Saveable type (`String?`) is illegal for [Saver] — and an
 * empty or unknown name restores to null.
 */
internal fun <T : Enum<T>> nullableEnumStateSaver(entries: List<T>): Saver<T?, String> =
    Saver(
        save = { it?.name ?: "" },
        restore = { name -> if (name.isEmpty()) null else entries.firstOrNull { it.name == name } }
    )

/**
 * MaterialFinish is a data class, not an enum — it has no `entries`, so the
 * enum saver above cannot cover it. It persists by its stable `id` against
 * [MaterialFinish.ALL_FINISHES]; an unknown id restores to null and
 * rememberSaveable falls back to the init value.
 */
internal val materialFinishStateSaver: Saver<MaterialFinish, String> =
    Saver(
        save = { it.id },
        restore = { id -> MaterialFinish.ALL_FINISHES.firstOrNull { it.id == id } }
    )
