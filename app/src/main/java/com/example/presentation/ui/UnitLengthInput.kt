package com.example.presentation.ui

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.sp
import com.example.core.units.MeasurementUnitSystem

/**
 * Phase D Slice 6 — one length input field for both unit systems.
 *
 * The field is a view of a stored millimetre value: it shows the value
 * formatted for the active unit system
 * ([MeasurementUnitSystem.formatLengthForInput]) and pushes a new mm
 * value through [onMmChange] whenever the typed text parses
 * ([MeasurementUnitSystem.parseLengthInput]). Invalid text (empty,
 * non-numeric, negative) only turns the field red ([OutlinedTextField]
 * `isError`) — it never calls [onMmChange], so no garbage is stored
 * and nothing crashes; the last good value stays.
 *
 * Sync rules (the field must not fight the user while typing):
 * - Typing a value that parses updates [onMmChange] immediately, and
 *   the sync effect ignores that change (it came from this text).
 * - An external change (slider drag, preset pick, wall switch, unit
 *   switch) re-formats the text from the new value — even if the text
 *   is currently invalid, because the slider/preset is authoritative
 *   then. This is why the caller must NOT key this field by the value
 *   itself: a key change would reset the text mid-notation (typing
 *   `10'` sets the value to 3048 mm, which would wipe the `'`).
 */
@Composable
fun UnitLengthField(
    mmValue: Float,
    unitSystem: MeasurementUnitSystem,
    label: String,
    onMmChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    testTag: String? = null,
    range: ClosedFloatingPointRange<Float>? = null
) {
    var text by rememberSaveable {
        mutableStateOf(MeasurementUnitSystem.formatLengthForInput(mmValue, unitSystem))
    }
    // The mm value this text last produced (typing) or last synced to
    // (external change): the effect below only re-formats when the value
    // moved for another reason.
    var lastSyncedMm by remember { mutableFloatStateOf(mmValue) }
    var lastUnitSystem by remember { mutableStateOf(unitSystem) }

    LaunchedEffect(mmValue, unitSystem) {
        if (unitSystem != lastUnitSystem) {
            // Unit switch: the old notation no longer parses the same way.
            text = MeasurementUnitSystem.formatLengthForInput(mmValue, unitSystem)
            lastUnitSystem = unitSystem
            lastSyncedMm = mmValue
        } else if (mmValue != lastSyncedMm) {
            // External change (slider / preset / wall switch): re-sync.
            text = MeasurementUnitSystem.formatLengthForInput(mmValue, unitSystem)
            lastSyncedMm = mmValue
        }
    }

    val parsed = MeasurementUnitSystem.parseLengthInput(text, unitSystem)
    val isError = text.isNotBlank() && parsed == null

    OutlinedTextField(
        value = text,
        onValueChange = { new ->
            text = new
            MeasurementUnitSystem.parseLengthInput(new, unitSystem)?.let { mm ->
                val clamped = range?.let { mm.coerceIn(it.start, it.endInclusive) } ?: mm
                lastSyncedMm = clamped
                onMmChange(clamped)
            }
        },
        label = { Text(label, fontSize = 11.sp) },
        keyboardOptions = KeyboardOptions(
            keyboardType = if (unitSystem == MeasurementUnitSystem.IMPERIAL) KeyboardType.Text
            else KeyboardType.Decimal
        ),
        singleLine = true,
        isError = isError,
        modifier = (if (testTag != null) modifier.testTag(testTag) else modifier)
    )
}
