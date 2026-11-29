package com.example.core.filament

import com.example.core.math.AABB
import com.example.core.math.Vector3
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Phase B Slice 2 — BVH for the CPU ray tracer.
 *
 * Audit finding 2 (03-realism.md): OffscreenRenderer4K.intersectScene did a
 * LINEAR scan over every BoxCollider per ray — a 4K render is ~232M
 * intersections, minutes of waiting. This file adds a bounding volume
 * hierarchy over the same colliders so each ray only visits the boxes in
 * its path, plus the counters the benchmark test uses to prove it.
 *
 * Design:
 * - Median split on the LONGEST centroid axis, leaf size 4. The split is
 *   balanced by construction (median), so traversal depth is O(log N) and
 *   a degenerate scene (all centroids equal on every axis) falls back to
 *   one leaf instead of recursing forever.
 * - Flat node array, iterative stack traversal (no recursion in the hot
 *   path, no allocation per ray): the result is packed into one Long
 *   (distance bits in the high 32, collider index in the low 32).
 * - The traversal is EXACTLY equivalent to the linear scan: same slab
 *   test ([rayAabbIntersect], shared with the linear path), same 0.1 mm
 *   near cut, and the same tie rule — on an exact-distance tie the
 *   LATER collider index wins, which is what the linear scan's inclusive
 *   `dist in 0.1f..closestDist` check does. A node is skipped only when
 *   no collider inside it can win (node tmin > best distance, or node
 *   tmax < 0.1 mm), so the closest hit is identical.
 */

/** Counters threaded through the ray tracer for the benchmark test. */
internal class RayTraceStats {
    /** Every ray-vs-box slab test, linear path and BVH leaf tests alike. */
    val aabbTests = AtomicLong(0L)

    /** Every ray-vs-BVH-node slab test (BVH path only). */
    val bvhNodeTests = AtomicLong(0L)
}

/**
 * Slab-method ray vs AABB test, shared by the linear scan and the BVH so
 * the two paths can never drift apart. Returns the entry distance, or null
 * on a miss (a ray starting inside the box returns the exit distance).
 * Bit-identical to the old private OffscreenRenderer4K.intersectAabb.
 */
internal fun rayAabbIntersect(origin: Vector3, direction: Vector3, aabb: AABB): Float? {
    val invDx = if (abs(direction.x) > 1e-6f) 1.0f / direction.x else 1e6f
    val invDy = if (abs(direction.y) > 1e-6f) 1.0f / direction.y else 1e6f
    val invDz = if (abs(direction.z) > 1e-6f) 1.0f / direction.z else 1e6f

    val t1 = (aabb.min.x - origin.x) * invDx
    val t2 = (aabb.max.x - origin.x) * invDx
    val t3 = (aabb.min.y - origin.y) * invDy
    val t4 = (aabb.max.y - origin.y) * invDy
    val t5 = (aabb.min.z - origin.z) * invDz
    val t6 = (aabb.max.z - origin.z) * invDz

    val tmin = max(max(min(t1, t2), min(t3, t4)), min(t5, t6))
    val tmax = min(min(max(t1, t2), max(t3, t4)), max(t5, t6))

    if (tmax < 0 || tmin > tmax) return null
    return if (tmin > 0) tmin else tmax
}

/**
 * Bounding volume hierarchy over a fixed list of AABBs (index i in [boxes]
 * is collider i in the renderer's list). Built once per render; read-only
 * and thread-safe afterwards, so all tile workers can traverse it in
 * parallel without locks.
 */
internal class ColliderBvh(private val boxes: List<AABB>) {

    companion object {
        /** Max colliders per leaf: small enough to prune well, big enough that leaves stay cheap. */
        const val LEAF_SIZE = 4
    }

    private class Node(
        val bounds: AABB,
        val left: Int, // child node id, or -1 for a leaf
        val right: Int, // child node id, or -1 for a leaf
        val first: Int, // first collider in [order] (leaves only)
        val count: Int // collider count (leaves only)
    )

    private val nodes = ArrayList<Node>()

    /** Permutation of collider indices; each leaf owns a contiguous range. */
    private val order = IntArray(boxes.size) { it }

    /** Number of colliders this BVH covers. */
    val size: Int get() = boxes.size

    /** Number of BVH nodes (1 for a single-leaf scene). */
    val nodeCount: Int get() = nodes.size

    init {
        if (boxes.isNotEmpty()) {
            buildNode(0, boxes.size)
        }
    }

    private fun boundsOf(start: Int, end: Int): AABB {
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var maxZ = -Float.MAX_VALUE
        for (i in start until end) {
            val b = boxes[order[i]]
            minX = min(minX, b.min.x)
            minY = min(minY, b.min.y)
            minZ = min(minZ, b.min.z)
            maxX = max(maxX, b.max.x)
            maxY = max(maxY, b.max.y)
            maxZ = max(maxZ, b.max.z)
        }
        return AABB(Vector3(minX, minY, minZ), Vector3(maxX, maxY, maxZ))
    }

    private fun centroidAxisValue(box: AABB, axis: Int): Float {
        return when (axis) {
            0 -> (box.min.x + box.max.x) * 0.5f
            1 -> (box.min.y + box.max.y) * 0.5f
            else -> (box.min.z + box.max.z) * 0.5f
        }
    }

    private fun buildNode(start: Int, end: Int): Int {
        val nodeId = nodes.size
        val bounds = boundsOf(start, end)
        // Placeholder leaf; replaced with an interior node below if we split.
        nodes.add(Node(bounds, left = -1, right = -1, first = start, count = end - start))
        val count = end - start
        if (count <= LEAF_SIZE) return nodeId

        // Longest centroid axis: splitting along it separates the scene best.
        var cMinX = Float.MAX_VALUE
        var cMinY = Float.MAX_VALUE
        var cMinZ = Float.MAX_VALUE
        var cMaxX = -Float.MAX_VALUE
        var cMaxY = -Float.MAX_VALUE
        var cMaxZ = -Float.MAX_VALUE
        for (i in start until end) {
            val b = boxes[order[i]]
            val cx = (b.min.x + b.max.x) * 0.5f
            val cy = (b.min.y + b.max.y) * 0.5f
            val cz = (b.min.z + b.max.z) * 0.5f
            cMinX = min(cMinX, cx)
            cMinY = min(cMinY, cy)
            cMinZ = min(cMinZ, cz)
            cMaxX = max(cMaxX, cx)
            cMaxY = max(cMaxY, cy)
            cMaxZ = max(cMaxZ, cz)
        }
        val dx = cMaxX - cMinX
        val dy = cMaxY - cMinY
        val dz = cMaxZ - cMinZ
        val axis = when {
            dx >= dy && dx >= dz -> 0
            dy >= dz -> 1
            else -> 2
        }
        // All centroids identical on the split axis: cannot split, stay a leaf.
        if (when (axis) {
                0 -> dx
                1 -> dy
                else -> dz
            } <= 0f
        ) {
            return nodeId
        }

        // Median split: sort this range by centroid on the axis.
        val sorted = (start until end).map { order[it] }
            .sortedBy { centroidAxisValue(boxes[it], axis) }
        for (i in sorted.indices) {
            order[start + i] = sorted[i]
        }
        val mid = (start + end) / 2
        if (mid == start || mid == end) return nodeId

        val leftId = buildNode(start, mid)
        val rightId = buildNode(mid, end)
        nodes[nodeId] = Node(bounds, left = leftId, right = rightId, first = -1, count = 0)
        return nodeId
    }

    /**
     * Closest hit, packed into one Long: distance bits in the high 32 bits,
     * collider index in the low 32 (-1 when nothing is hit within
     * [maxDist]). Decode with `Float.fromBits((packed shr 32).toInt())` for
     * the distance and `packed.toInt()` for the index.
     */
    fun intersectClosest(
        origin: Vector3,
        direction: Vector3,
        maxDist: Float,
        stats: RayTraceStats? = null
    ): Long {
        if (nodes.isEmpty()) return pack(Float.MAX_VALUE, -1)
        val invDx = if (abs(direction.x) > 1e-6f) 1.0f / direction.x else 1e6f
        val invDy = if (abs(direction.y) > 1e-6f) 1.0f / direction.y else 1e6f
        val invDz = if (abs(direction.z) > 1e-6f) 1.0f / direction.z else 1e6f

        var bestDist = maxDist
        var bestIdx = -1
        // Depth is O(log N) by the median split; 64 slots is far more than
        // any real kitchen scene needs (a 10,000-collider scene is ~12 deep).
        val stack = IntArray(64)
        var sp = 0
        stack[sp++] = 0
        while (sp > 0) {
            val node = nodes[stack[--sp]]
            stats?.bvhNodeTests?.incrementAndGet()
            // Slab test against the node bounds (same math as rayAabbIntersect).
            val bMin = node.bounds.min
            val bMax = node.bounds.max
            val t1 = (bMin.x - origin.x) * invDx
            val t2 = (bMax.x - origin.x) * invDx
            val t3 = (bMin.y - origin.y) * invDy
            val t4 = (bMax.y - origin.y) * invDy
            val t5 = (bMin.z - origin.z) * invDz
            val t6 = (bMax.z - origin.z) * invDz
            val tmin = max(max(min(t1, t2), min(t3, t4)), min(t5, t6))
            val tmax = min(min(max(t1, t2), max(t3, t4)), max(t5, t6))
            // Skip the whole subtree when no collider inside it can win:
            // everything inside is behind the current best hit, or closer
            // than the 0.1 mm near cut the linear scan also applies.
            if (tmax < 0.1f || tmin > bestDist || tmax < 0f || tmin > tmax) continue
            if (node.left < 0) {
                for (i in node.first until node.first + node.count) {
                    val idx = order[i]
                    stats?.aabbTests?.incrementAndGet()
                    val dist = rayAabbIntersect(origin, direction, boxes[idx])
                    // Tie rule matches the linear scan: on an exact-distance
                    // tie the later collider index wins, so the result does
                    // not depend on traversal order.
                    if (dist != null && dist >= 0.1f && dist <= bestDist &&
                        (dist < bestDist || idx > bestIdx)
                    ) {
                        bestDist = dist
                        bestIdx = idx
                    }
                }
            } else {
                stack[sp++] = node.left
                stack[sp++] = node.right
            }
        }
        return pack(bestDist, bestIdx)
    }

    private fun pack(dist: Float, idx: Int): Long {
        return (dist.toBits().toLong() shl 32) or (idx.toLong() and 0xFFFFFFFFL)
    }
}
