package net.omori_sunny.create_waterparked.game.water

import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.game.checkRayBounds
import net.omori_sunny.create_waterparked.game.physics.PoolSurfaceClip

/** One fixed segment of a spray. The bounds include vanilla's slight
 * extension past each endpoint, including just across a chunk edge.
 * Only cache coordinates. The loaded set can change on every tick. */
internal open class WaterRay(start: Vec3, end: Vec3) :
    PoolSurfaceClip(start, end) {
    private var x0 = 0
    private var y0 = 0
    private var z0 = 0
    private var x1 = 0
    private var y1 = 0
    private var z1 = 0
    private val valid = checkRayBounds(start, end) { x0, y0, z0, x1, y1, z1 ->
        this.x0 = x0; this.y0 = y0; this.z0 = z0
        this.x1 = x1; this.y1 = y1; this.z1 = z1
        true
    }

    @Suppress("DEPRECATION")
    fun loaded(level: Level) = valid && level.hasChunksAt(x0, y0, z0, x1, y1, z1)
}
