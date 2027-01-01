package net.omori_sunny.create_waterparked.content.parkwork

import net.minecraft.core.BlockPos
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB

/** A closed hydraulic bellows. One full charge raises the deck; only paid
 * discharge lowers it. Grid mounts use two pixels per two-tick water step. */
internal object LiftPlatform {
    const val SILL = 4
    const val REST = 6
    const val TRAVEL = 16-REST
    const val RELEASE = TRAVEL+20
    const val INSET = 2
    private const val EPSILON = 1e-6

    inline fun advance(age: Int, ticks: Int, raise: (Int,Int) -> Boolean): Int {
        val next = minOf(RELEASE,age+ticks)
        if (age < TRAVEL && !raise(age,minOf(TRAVEL,next))) return age
        return next
    }

    /** The outlet is fixed to the low front sill. Cross the rim on the way
     * down, in the first whole block beyond the reserved footprint. */
    fun jet(span: Int): Jet {
        // At y=5 and vy=12 the jet crosses deck height at t=1 and t=11.
        val lip = 8.0*span-1
        val reach = 16.0*(span/2+1)
        return Jet(0.0,5.0,-lip,0.0,12.0,-(reach-lip)/11,2.0)
    }

    private fun loaded(level: Level, area: AABB) = level.hasChunksAt(
        BlockPos.containing(area.minX-1,area.minY,area.minZ-1),
        BlockPos.containing(area.maxX+1,area.maxY,area.maxZ+1))

    /** Preflight every rider before displacing anyone. Check full headroom,
     * including an overhanging corner. Never push a swimmer caught on the
     * side, split a passenger stack, or borrow a neighbouring chunk. */
    fun raise(level: Level, pos: BlockPos, span: Int, slot: Int, from: Int, to: Int): Boolean {
        if (to <= from) return true
        val small = span == 0
        val scale = if (small) 1.0/3 else 1.0
        val x = pos.x + if (small) (slot%3+.5)*scale else .5
        val z = pos.z + if (small) (slot/3%3+.5)*scale else .5
        val base = pos.y + if (small) (slot/9)*scale else 0.0
        val half = ((if (small) 1 else span)*.5-INSET/16.0)*scale-EPSILON
        val start = base+(REST+from)*scale/16
        val end = base+(REST+to)*scale/16
        val area = AABB(x-half,start-EPSILON,z-half,x+half,end,z+half)
        if (!loaded(level,area)) return false
        val riders = level.getEntities(null,area) {
            it.isAlive && !it.isSpectator && !it.noPhysics &&
                (!level.isClientSide || it is Player && it.isLocalPlayer && it.level() === level)
        }
        for (rider in riders) {
            val bounds = rider.boundingBox
            if (rider.isPassenger || rider.isVehicle || bounds.minY < start-EPSILON) return false
            val sweep = bounds.move(0.0,end-bounds.minY,0.0).deflate(EPSILON).expandTowards(0.0,base+scale-end,0.0)
            if (!loaded(level,sweep) || !level.noCollision(rider,sweep)) return false
        }
        // Mirror each accepted step for the local player on receipt of the
        // authoritative height. Keep jumps and lateral movement untouched.
        for (rider in riders) rider.setPos(rider.x,end,rider.z)
        return true
    }
}
