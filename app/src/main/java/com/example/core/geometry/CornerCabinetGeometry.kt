package com.example.core.geometry

import com.example.core.math.Vector3
import com.example.domain.model.ElementCategory
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenElementType
import kotlin.math.cos
import kotlin.math.sin

/**
 * Corner-cabinet L-shape geometry (2026-12-02, Abd's correction:
 * "خزانة الزاوية يجب ان تكون كورنر").
 *
 * The L-Corner types (BASE_CORNER_L / WALL_CORNER_L /
 * BRIDGE_CORNER_L_90) rendered as plain rectangular boxes, so a corner
 * unit was indistinguishable from an ordinary cabinet. A real corner
 * unit is an L in plan: two wings at 90 degrees hugging the two walls,
 * with the inner corner empty (dead space behind the diagonal).
 *
 * Local-space convention (same axes as [KitchenElement.getOBB]: the
 * element's front faces local +Z rotated by rotationY):
 * - Wing A is the full-width strip along the back (-Z local side).
 * - Wing B is the remaining leg along the -X local side; it starts
 *   where wing A ends, so the two wings NEVER overlap — no coplanar
 *   faces to z-fight in Filament, no double-draw in the Canvas view.
 * - The notch (empty inner corner) sits at local (+X, +Z), the side
 *   facing the room. Rotating the element rotates the whole L rigidly,
 *   so the notch always faces the room the same way the cabinet does.
 *
 * Wing depth is the standard cabinet depth of the category: 600 mm
 * for base cabinets, 350 mm for wall / bridge cabinets.
 *
 * Deliberately NOT applied to the other corner types: the diagonal
 * types (BASE_CORNER_DIAGONAL_90, WALL_CORNER_DIAGONAL_65) have a
 * 45-degree chamfered front (a pentagonal footprint, not an L), and
 * the magic / blind / carousel / sink corners are rectangular units
 * that happen to sit in a corner. Only the three types literally
 * named "L-Corner" get the L.
 *
 * Collision, ergonomics and the cut list still use the element's full
 * bounding box on purpose: the notch is dead space a neighbouring
 * cabinet must not enter, and the L is a visual shape, not a new
 * collision model.
 */
object CornerCabinetGeometry {

    /** The three L-Corner types. Every other corner type keeps its box. */
    fun isLShapeCorner(type: KitchenElementType): Boolean =
        type == KitchenElementType.BASE_CORNER_L ||
            type == KitchenElementType.WALL_CORNER_L ||
            type == KitchenElementType.BRIDGE_CORNER_L_90

    /** Standard wing depth for the type's category: 600 mm base, 350 mm wall/bridge. */
    fun wingDepthMm(type: KitchenElementType): Float =
        if (type.category == ElementCategory.BASE_CABINET) 600f else 350f

    /**
     * One wing of the L, in element-local coordinates: [centerOffsetLocal]
     * is the (x, 0, z) offset in millimetres from the element centre along
     * the element's local axes, [size] is the wing's (width, height, depth)
     * in millimetres. Wing A is index 0, wing B index 1.
     */
    data class WingBox(val centerOffsetLocal: Vector3, val size: Vector3)

    /**
     * The two wing boxes of an L-corner element, or null when the element
     * is not an L-corner or its footprint is too small to hold two wings
     * (either side must exceed the wing depth, otherwise the L degenerates
     * back into a single box).
     */
    fun wingBoxes(element: KitchenElement): List<WingBox>? {
        if (!isLShapeCorner(element.type)) return null
        val w = element.dimensions.x
        val h = element.dimensions.y
        val d = element.dimensions.z
        val wd = wingDepthMm(element.type)
        if (w <= wd || d <= wd) return null
        return listOf(
            // Wing A: full-width strip along the back (-Z local side).
            WingBox(Vector3(0f, 0f, -d / 2f + wd / 2f), Vector3(w, h, wd)),
            // Wing B: leg along the -X local side, starting where wing A ends.
            WingBox(Vector3(-w / 2f + wd / 2f, 0f, wd / 2f), Vector3(wd, h, d - wd))
        )
    }

    /** Plan footprint area of the L in square millimetres (always less than w * d). */
    fun footprintAreaMm2(widthMm: Float, depthMm: Float, wingDepthMm: Float): Float =
        widthMm * wingDepthMm + wingDepthMm * (depthMm - wingDepthMm)

    /**
     * World-space centre of a wing's carcass in millimetres
     * (y = element bottom + half height, the same centre [FilamentLiveSceneMapper]
     * uses for a whole element).
     */
    fun wingWorldCenterMm(element: KitchenElement, wing: WingBox): Vector3 {
        val theta = Math.toRadians(element.rotationY.toDouble()).toFloat()
        val cosT = cos(theta)
        val sinT = sin(theta)
        val lx = wing.centerOffsetLocal.x
        val lz = wing.centerOffsetLocal.z
        return Vector3(
            element.position.x + cosT * lx + sinT * lz,
            element.position.y + element.dimensions.y * 0.5f,
            element.position.z - sinT * lx + cosT * lz
        )
    }

    /**
     * The element rendered as two wing elements (same material, same
     * countertop, same rotation, ids suffixed ":wing-a" / ":wing-b") for
     * renderers that draw one box per element, such as the Canvas
     * projector. A wing copy is always degenerate for [wingBoxes] (one of
     * its sides equals the wing depth), so splitting a wing again returns
     * null — a recursive split terminates.
     */
    fun wingElements(element: KitchenElement): List<KitchenElement>? {
        val wings = wingBoxes(element) ?: return null
        return wings.mapIndexed { index, wing ->
            val centre = wingWorldCenterMm(element, wing)
            element.copy(
                id = "${element.id}:wing-${if (index == 0) "a" else "b"}",
                position = Vector3(centre.x, element.position.y, centre.z),
                dimensions = wing.size
            )
        }
    }
}
