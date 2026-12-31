package org.endera.occlude.trace

import kotlin.math.abs
import kotlin.math.floor

fun interface OcclusionSource {
    fun isOccluding(x: Int, y: Int, z: Int): Boolean
}

/** Line of sight over a voxel grid where only occluding blocks stop a ray. */
object Raytracer {
    // Sample just inside the edges, but on the exact face plane. Aiming even slightly
    // inside the block can clip the adjoining wall when looking almost parallel to it.
    private const val LOW = 0.001
    private const val HIGH = 1.0 - LOW
    private const val CROSSING_EPSILON = 1e-12
    private val FACE_POINTS = doubleArrayOf(
        0.5, 0.5,
        LOW, LOW, LOW, HIGH, HIGH, LOW, HIGH, HIGH,
        // Offset blockers can leave an opening between two covered corners.
        0.5, LOW, 0.5, HIGH, LOW, 0.5, HIGH, 0.5,
    )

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
            face(src, ex, ey, ez, bx, by, bz, axis = 0, plane = bx.toDouble())) return true
        if (ex > bx + 1 && !src.isOccluding(bx + 1, by, bz) &&
            face(src, ex, ey, ez, bx, by, bz, axis = 0, plane = bx + 1.0)) return true
        if (ey < by && !src.isOccluding(bx, by - 1, bz) &&
            face(src, ex, ey, ez, bx, by, bz, axis = 1, plane = by.toDouble())) return true
        if (ey > by + 1 && !src.isOccluding(bx, by + 1, bz) &&
            face(src, ex, ey, ez, bx, by, bz, axis = 1, plane = by + 1.0)) return true
        if (ez < bz && !src.isOccluding(bx, by, bz - 1) &&
            face(src, ex, ey, ez, bx, by, bz, axis = 2, plane = bz.toDouble())) return true
        if (ez > bz + 1 && !src.isOccluding(bx, by, bz + 1) &&
            face(src, ex, ey, ez, bx, by, bz, axis = 2, plane = bz + 1.0)) return true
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
            val hit = when (axis) {
                0 -> trace(src, ex, ey, ez, plane, by + u, bz + v, bx, by, bz)
                1 -> trace(src, ex, ey, ez, bx + u, plane, bz + v, bx, by, bz)
                else -> trace(src, ex, ey, ez, bx + u, by + v, plane, bx, by, bz)
            }
            if (hit == 1.0) return true
            if (i == 0 && hit > 0.0 && covered(src, ex, ey, ez, bx, by, bz, axis, plane, hit)) return false
            i += 2
        }
        return false
    }

    /**
     * At fraction t along the center ray, every ray to this face crosses a square of
     * side t. If all cells touching that square are solid, no edge or corner can show.
     * Otherwise fall back to the full set of samples.
     */
    private fun covered(
        src: OcclusionSource, ex: Double, ey: Double, ez: Double,
        bx: Int, by: Int, bz: Int, axis: Int, plane: Double, t: Double,
    ): Boolean {
        val x = ex + ((if (axis == 0) plane else bx.toDouble()) - ex) * t
        val y = ey + ((if (axis == 1) plane else by.toDouble()) - ey) * t
        val z = ez + ((if (axis == 2) plane else bz.toDouble()) - ez) * t
        val maxX = floor(if (axis == 0) x else x + t).toInt()
        val maxY = floor(if (axis == 1) y else y + t).toInt()
        val maxZ = floor(if (axis == 2) z else z + t).toInt()
        for (ix in floor(x).toInt()..maxX) for (iy in floor(y).toInt()..maxY) for (iz in floor(z).toInt()..maxZ) {
            if (ix == floor(ex).toInt() && iy == floor(ey).toInt() && iz == floor(ez).toInt()) return false
            if (!src.isOccluding(ix, iy, iz)) return false
        }
        return true
    }

    /** Check the center, the centers of the faces pointing at the eye, and the corners. */
    fun canSeeBox(
        src: OcclusionSource, ex: Double, ey: Double, ez: Double,
        minX: Double, minY: Double, minZ: Double, maxX: Double, maxY: Double, maxZ: Double,
    ): Boolean {
        val cx = (minX + maxX) / 2
        val cy = (minY + maxY) / 2
        val cz = (minZ + maxZ) / 2
        if (clearLine(src, ex, ey, ez, cx, cy, cz)) return true
        if ((ex < minX || ex > maxX) && clearLine(src, ex, ey, ez, if (ex < minX) minX else maxX, cy, cz)) return true
        if ((ey < minY || ey > maxY) && clearLine(src, ex, ey, ez, cx, if (ey < minY) minY else maxY, cz)) return true
        if ((ez < minZ || ez > maxZ) && clearLine(src, ex, ey, ez, cx, cy, if (ez < minZ) minZ else maxZ)) return true
        for (corner in 0 until 8) {
            val x = if (corner and 1 == 0) minX else maxX
            val y = if (corner and 2 == 0) minY else maxY
            val z = if (corner and 4 == 0) minZ else maxZ
            if (clearLine(src, ex, ey, ez, x, y, z)) return true
        }
        return false
    }

    /**
     * Walks the voxels between two points (Amanatides and Woo). Skip the eye voxel, the
     * optional target voxel, and cells touched only at the endpoint of the segment.
     */
    fun clearLine(
        src: OcclusionSource,
        x0: Double, y0: Double, z0: Double,
        x1: Double, y1: Double, z1: Double,
        targetX: Int = Int.MIN_VALUE, targetY: Int = Int.MIN_VALUE, targetZ: Int = Int.MIN_VALUE,
    ): Boolean = trace(src, x0, y0, z0, x1, y1, z1, targetX, targetY, targetZ) == 1.0

    /** 1 for a clear segment, 0 for a closed seam, otherwise a fraction inside the first blocker. */
    private fun trace(
        src: OcclusionSource,
        x0: Double, y0: Double, z0: Double,
        x1: Double, y1: Double, z1: Double,
        targetX: Int, targetY: Int, targetZ: Int,
    ): Double {
        var x = floor(x0).toInt()
        var y = floor(y0).toInt()
        var z = floor(z0).toInt()
        val dx = x1 - x0
        val dy = y1 - y0
        val dz = z1 - z0
        if (!dx.isFinite() || !dy.isFinite() || !dz.isFinite()) return 0.0
        val stepX = if (dx > 0) 1 else -1
        val stepY = if (dy > 0) 1 else -1
        val stepZ = if (dz > 0) 1 else -1
        // Keep the reciprocal finite even for a subnormal direction starting on a
        // grid plane. Multiplying a zero offset by infinity would stall the walk.
        val deltaX = (1 / abs(dx)).coerceAtMost(Double.MAX_VALUE)
        val deltaY = (1 / abs(dy)).coerceAtMost(Double.MAX_VALUE)
        val deltaZ = (1 / abs(dz)).coerceAtMost(Double.MAX_VALUE)
        var maxX = if (dx > 0) (x + 1 - x0) * deltaX else if (dx < 0) (x0 - x) * deltaX else Double.MAX_VALUE
        var maxY = if (dy > 0) (y + 1 - y0) * deltaY else if (dy < 0) (y0 - y) * deltaY else Double.MAX_VALUE
        var maxZ = if (dz > 0) (z + 1 - z0) * deltaZ else if (dz < 0) (z0 - z) * deltaZ else Double.MAX_VALUE

        while (true) {
            val enter: Double
            if (maxX + CROSSING_EPSILON < maxY && maxX + CROSSING_EPSILON < maxZ) {
                if (maxX >= 1.0 - CROSSING_EPSILON) return 1.0
                enter = maxX
                x += stepX
                maxX += deltaX
            } else if (maxY + CROSSING_EPSILON < maxZ && maxY + CROSSING_EPSILON < maxX) {
                if (maxY >= 1.0 - CROSSING_EPSILON) return 1.0
                enter = maxY
                y += stepY
                maxY += deltaY
            } else if (maxZ + CROSSING_EPSILON < maxX && maxZ + CROSSING_EPSILON < maxY) {
                if (maxZ >= 1.0 - CROSSING_EPSILON) return 1.0
                enter = maxZ
                z += stepZ
                maxZ += deltaZ
            } else {
                // At a shared edge or corner the ray only touches the side cells. Allow
                // either route around a lone obstacle, but never see through a closed seam.
                val crossing = minOf(maxX, maxY, maxZ)
                if (crossing >= 1.0 - CROSSING_EPSILON) return 1.0
                enter = crossing
                val nx = if (maxX <= crossing + CROSSING_EPSILON) x + stepX else x
                val ny = if (maxY <= crossing + CROSSING_EPSILON) y + stepY else y
                val nz = if (maxZ <= crossing + CROSSING_EPSILON) z + stepZ else z
                if (crossing > 0.0 && !openCrossing(src, x, y, z, nx, ny, nz)) return 0.0
                if (x != nx) maxX += deltaX
                if (y != ny) maxY += deltaY
                if (z != nz) maxZ += deltaZ
                x = nx
                y = ny
                z = nz
            }
            if (x == targetX && y == targetY && z == targetZ) return 1.0
            if (src.isOccluding(x, y, z)) {
                val exit = minOf(maxX, maxY, maxZ).coerceAtMost(1.0)
                return (enter + exit) * 0.5
            }
        }
    }

    private fun openCrossing(src: OcclusionSource, x: Int, y: Int, z: Int, nx: Int, ny: Int, nz: Int): Boolean {
        if (x == nx) return !src.isOccluding(x, ny, z) || !src.isOccluding(x, y, nz)
        if (y == ny) return !src.isOccluding(nx, y, z) || !src.isOccluding(x, y, nz)
        if (z == nz) return !src.isOccluding(nx, y, z) || !src.isOccluding(x, ny, z)

        // A three-axis crossing needs an open step to a face neighbour and then to an edge neighbour.
        val openX = !src.isOccluding(nx, y, z)
        val openY = !src.isOccluding(x, ny, z)
        if ((openX || openY) && !src.isOccluding(nx, ny, z)) return true
        val openZ = !src.isOccluding(x, y, nz)
        return (openX || openZ) && !src.isOccluding(nx, y, nz) ||
            (openY || openZ) && !src.isOccluding(x, ny, nz)
    }
}
