package org.endera.rayedantixray.trace

import kotlin.math.abs
import kotlin.math.floor

fun interface OcclusionSource {
    fun isOccluding(x: Int, y: Int, z: Int): Boolean
}

/** Line of sight over a voxel grid where only occluding blocks stop a ray. */
object Raytracer {
    private const val FACE_INSET = 0.001
    private const val CORNER_INSET = 0.1
    private val FACE_POINTS = doubleArrayOf(0.5, 0.5, CORNER_INSET, CORNER_INSET, CORNER_INSET, 1 - CORNER_INSET,
        1 - CORNER_INSET, CORNER_INSET, 1 - CORNER_INSET, 1 - CORNER_INSET)

    /**
     * True when any face of block ([bx], [by], [bz]) that points at the eye and borders a
     * see-through block has a clear line to the eye.
     */
    fun canSeeBlock(src: OcclusionSource, ex: Double, ey: Double, ez: Double, bx: Int, by: Int, bz: Int): Boolean {
        val insideX = ex >= bx && ex <= bx + 1
        val insideY = ey >= by && ey <= by + 1
        val insideZ = ez >= bz && ez <= bz + 1
        if (insideX && insideY && insideZ) return true

        if (ex < bx && !src.isOccluding(bx - 1, by, bz) &&
            face(src, ex, ey, ez, bx, by, bz, axis = 0, plane = bx + FACE_INSET)) return true
        if (ex > bx + 1 && !src.isOccluding(bx + 1, by, bz) &&
            face(src, ex, ey, ez, bx, by, bz, axis = 0, plane = bx + 1 - FACE_INSET)) return true
        if (ey < by && !src.isOccluding(bx, by - 1, bz) &&
            face(src, ex, ey, ez, bx, by, bz, axis = 1, plane = by + FACE_INSET)) return true
        if (ey > by + 1 && !src.isOccluding(bx, by + 1, bz) &&
            face(src, ex, ey, ez, bx, by, bz, axis = 1, plane = by + 1 - FACE_INSET)) return true
        if (ez < bz && !src.isOccluding(bx, by, bz - 1) &&
            face(src, ex, ey, ez, bx, by, bz, axis = 2, plane = bz + FACE_INSET)) return true
        if (ez > bz + 1 && !src.isOccluding(bx, by, bz + 1) &&
            face(src, ex, ey, ez, bx, by, bz, axis = 2, plane = bz + 1 - FACE_INSET)) return true
        return false
    }

    private fun face(
        src: OcclusionSource, ex: Double, ey: Double, ez: Double,
        bx: Int, by: Int, bz: Int, axis: Int, plane: Double,
    ): Boolean {
        var i = 0
        while (i < FACE_POINTS.size) {
            val u = FACE_POINTS[i]
            val v = FACE_POINTS[i + 1]
            val clear = when (axis) {
                0 -> clearLine(src, ex, ey, ez, plane, by + u, bz + v, bx, by, bz)
                1 -> clearLine(src, ex, ey, ez, bx + u, plane, bz + v, bx, by, bz)
                else -> clearLine(src, ex, ey, ez, bx + u, by + v, plane, bx, by, bz)
            }
            if (clear) return true
            i += 2
        }
        return false
    }

    /** True when the center or any corner of the box has a clear line to the eye. */
    fun canSeeBox(
        src: OcclusionSource, ex: Double, ey: Double, ez: Double,
        minX: Double, minY: Double, minZ: Double, maxX: Double, maxY: Double, maxZ: Double,
    ): Boolean {
        if (clearLine(src, ex, ey, ez, (minX + maxX) / 2, (minY + maxY) / 2, (minZ + maxZ) / 2)) return true
        for (corner in 0 until 8) {
            val x = if (corner and 1 == 0) minX else maxX
            val y = if (corner and 2 == 0) minY else maxY
            val z = if (corner and 4 == 0) minZ else maxZ
            if (clearLine(src, ex, ey, ez, x, y, z)) return true
        }
        return false
    }

    /**
     * Walks the voxels between two points (Amanatides and Woo). The voxel holding the eye is
     * skipped, and so is the target voxel when given, since the target is what we want to see.
     */
    fun clearLine(
        src: OcclusionSource,
        x0: Double, y0: Double, z0: Double,
        x1: Double, y1: Double, z1: Double,
        targetX: Int = Int.MIN_VALUE, targetY: Int = Int.MIN_VALUE, targetZ: Int = Int.MIN_VALUE,
    ): Boolean {
        var x = floor(x0).toInt()
        var y = floor(y0).toInt()
        var z = floor(z0).toInt()
        val endX = floor(x1).toInt()
        val endY = floor(y1).toInt()
        val endZ = floor(z1).toInt()
        val dx = x1 - x0
        val dy = y1 - y0
        val dz = z1 - z0
        val stepX = if (dx > 0) 1 else -1
        val stepY = if (dy > 0) 1 else -1
        val stepZ = if (dz > 0) 1 else -1
        val deltaX = if (dx != 0.0) abs(1 / dx) else Double.MAX_VALUE
        val deltaY = if (dy != 0.0) abs(1 / dy) else Double.MAX_VALUE
        val deltaZ = if (dz != 0.0) abs(1 / dz) else Double.MAX_VALUE
        var maxX = if (dx > 0) (x + 1 - x0) * deltaX else if (dx < 0) (x0 - x) * deltaX else Double.MAX_VALUE
        var maxY = if (dy > 0) (y + 1 - y0) * deltaY else if (dy < 0) (y0 - y) * deltaY else Double.MAX_VALUE
        var maxZ = if (dz > 0) (z + 1 - z0) * deltaZ else if (dz < 0) (z0 - z) * deltaZ else Double.MAX_VALUE

        while (x != endX || y != endY || z != endZ) {
            if (maxX < maxY && maxX < maxZ) {
                if (maxX > 1) return true
                x += stepX
                maxX += deltaX
            } else if (maxY < maxZ) {
                if (maxY > 1) return true
                y += stepY
                maxY += deltaY
            } else {
                if (maxZ > 1) return true
                z += stepZ
                maxZ += deltaZ
            }
            if (x == targetX && y == targetY && z == targetZ) return true
            if (src.isOccluding(x, y, z)) return false
        }
        return true
    }
}
