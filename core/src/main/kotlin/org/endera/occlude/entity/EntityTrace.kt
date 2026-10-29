package org.endera.occlude.entity

import org.endera.occlude.trace.Raytracer
import org.endera.occlude.view.Eye
import org.endera.occlude.view.PlayerView

/** An entity hitbox to check, already grown by the configured expansion. */
class Target(
    val id: Int,
    val minX: Double, val minY: Double, val minZ: Double,
    val maxX: Double, val maxY: Double, val maxZ: Double,
)

/** The platform-free half of anti-ESP: which tracked entities should flip visibility. */
object EntityTrace {
    /** Whether the eye moved since the previous tick. Records [eye] for the next call. */
    fun moved(view: PlayerView<*>, eye: Eye): Boolean {
        val last = view.lastEye
        view.lastEye = eye
        if (last == null) return true
        val dx = eye.x - last.x
        val dy = eye.y - last.y
        val dz = eye.z - last.z
        return dx * dx + dy * dy + dz * dz > 1e-4
    }

    /** Ids to show and ids to hide, compared against [PlayerView.hiddenEntities]. Runs on a trace worker. */
    fun trace(view: PlayerView<*>, eye: Eye, targets: List<Target>, maxDistance: Double) = view.withOcclusion { occlusion ->
        val maxSq = maxDistance * maxDistance
        val show = ArrayList<Int>()
        val hide = ArrayList<Int>()
        for (t in targets) {
            val dx = (t.minX + t.maxX) / 2 - eye.x
            val dy = (t.minY + t.maxY) / 2 - eye.y
            val dz = (t.minZ + t.maxZ) / 2 - eye.z
            val visible = dx * dx + dy * dy + dz * dz <= maxSq &&
                Raytracer.canSeeBox(occlusion, eye.x, eye.y, eye.z, t.minX, t.minY, t.minZ, t.maxX, t.maxY, t.maxZ)
            val hidden = t.id in view.hiddenEntities
            if (visible && hidden) show += t.id
            if (!visible && !hidden) hide += t.id
        }
        show to hide
    }
}
