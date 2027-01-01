package net.omori_sunny.create_waterparked.content.parkwork

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.AABB
import net.omori_sunny.create_waterparked.content.current.CurrentFlow
import net.omori_sunny.create_waterparked.content.current.CurrentMotion
import net.omori_sunny.create_waterparked.content.micro.MicroPoint
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.registry.ModItems
import kotlin.math.abs
import kotlin.math.floor

/**
 * The inlet replaces the centre water block. Guests orbit on the undisturbed
 * pool surface around it. A jacketed micro fitting can only turn a loose ball.
 * Only the paid outlet is authoritative, including on the steering client.
 */
internal class WhirlpoolJet(private val origin: BlockPos, private val span: Int, slot: Int = -1) {
    val lane = CurrentMotion.Orbit.entries[span]
    val localX = if (slot < 0) .5 else (slot%3+.5)/3
    val localZ = if (slot < 0) .5 else (slot/3%3+.5)/3
    private val x = origin.x + localX
    private val z = origin.z + localZ
    private val surface = origin.y-1.0/9
    // The top five bits distinguish micro parts within one housing. Hosts
    // separated by millions of blocks cannot reach the same rider.
    private val key = origin.asLong() xor ((slot+1).toLong() shl 59)
    private val area = AABB(x-lane.edge,surface-.1,z-lane.edge,x+lane.edge,surface+.1,z+lane.edge)
    private val cursor = BlockPos.MutableBlockPos()

    fun pulse(world: Level, face: Direction, jets: List<Jet>, ends: IntArray) {
        if (ends.size != 2 || world.gameTime % CurrentMotion.PERIOD != 0L) return
        val flow = CurrentFlow.of(world)
        val swimmer = if (world.isClientSide) {
            val guest = flow.localMover(world) as? Player ?: return
            if (!area.intersects(guest.boundingBox)) return
            guest
        } else null
        val port = impactSide(world,face,jets,ends)
        if (port < 0) return
        if (swimmer != null) offer(world,flow,swimmer,port != 0) else {
            flow.forEachContact(world,area) { offer(world,flow,it,port != 0) }
        }
    }

    /** Both the surface effect and the rider need a paid hit in open water. */
    fun impactSide(world: Level, face: Direction, jets: List<Jet>, ends: IntArray): Int {
        if (ends.size != 2 || jets.size != 2) return -1
        val port = if (ends[0] == 0) 1 else 0
        if (ends[port] >= 0) return -1
        val t = -ends[port]/ParkworkFlow.STEPS
        val jet = jets[port]
        // The regular tracer clips a one-tick chord of a parabola.
        if (abs(jet.height(t)+16.0/9) > .26) return -1
        val side = (jet.x+jet.dx*t)/16
        val forward = -jet.z/16
        if (!open(world,floor(x-side*face.stepZ+forward*face.stepX).toInt(),
                floor(z+side*face.stepX+forward*face.stepZ).toInt())) return -1
        return port
    }

    fun microImpact(world: Level, end: MicroPoint, relative: Boolean): Boolean {
        val x = end.x/3 + if (relative) origin.x.toDouble() else .0
        val y = end.y/3 + if (relative) origin.y.toDouble() else .0
        val z = end.z/3 + if (relative) origin.z.toDouble() else .0
        return abs(y-surface) <= .001 && open(world,floor(x).toInt(),floor(z).toInt())
    }

    fun micro(world: Level, end: MicroPoint, reverse: Boolean) {
        if (!microImpact(world,end,false)) return
        val flow = CurrentFlow.of(world)
        flow.forEachContact(world,area) { offer(world,flow,it,reverse) }
    }

    private fun offer(world: Level, flow: CurrentFlow, entity: Entity, reverse: Boolean) {
        val dx = entity.x-x
        val dz = entity.z-z
        if (!lane.contains(dx*dx+dz*dz) || !carries(entity)) return
        val hull = entity.boundingBox
        if (hull.minY > surface+.025 || hull.maxY < surface-.025 || !connected(world,dx,dz)) return
        flow.orbit(entity,key,lane,dx,dz,reverse)
    }

    internal fun carries(entity: Entity) = when (entity) {
        is BeachBallEntity -> true
        is Player -> span > 0 && CurrentFlow.swimmer(entity) && entity.getItemBySlot(EquipmentSlot.CHEST).`is`(ModItems.STRIPED_SWIM_RING)
        // The driver can point the boat out of the circuit and paddle
        // away. A passenger steering from a rear seat cannot override it.
        is InflatableBoat1x2Entity -> span >= 2 && entity.bbWidth <= span-1 &&
            abs((entity.firstPassenger as? Player)?.zza ?: 0f) < .01f
        else -> false
    }

    private fun open(world: Level, bx: Int, bz: Int): Boolean {
        cursor.set(bx,origin.y-1,bz)
        if (!world.isLoaded(cursor)) return false
        val water = world.getBlockState(cursor)
        if (!water.`is`(Blocks.WATER) || !water.fluidState.isSource) return false
        cursor.move(Direction.UP)
        val above = world.getBlockState(cursor)
        if (above.isAir) return true
        val frame = above.block as? FixtureFrame ?: return false
        return frame.anchor(cursor,above) == origin
    }

    /** Supercover the short spoke between the inlet and this contact. Both
     * neighbours must be wet at an exact corner. A thin wall, a dry channel
     * or an unloaded chunk separates the pool on its far side. */
    internal fun connected(world: Level, dx: Double, dz: Double): Boolean {
        if (!lane.contains(dx*dx+dz*dz)) return false
        var bx = origin.x
        var bz = origin.z
        val toX = floor(x+dx).toInt()
        val toZ = floor(z+dz).toInt()
        if (bx == toX && bz == toZ) return false
        val sx = if (dx < 0) -1 else 1
        val sz = if (dz < 0) -1 else 1
        val ax = abs(dx)
        val az = abs(dz)
        var crossX = az*(if (sx > 0) bx+1-x else x-bx)
        var crossZ = ax*(if (sz > 0) bz+1-z else z-bz)
        while (bx != toX || bz != toZ) {
            val stepX = bx != toX && (bz == toZ || crossX <= crossZ)
            val stepZ = bz != toZ && (bx == toX || crossZ <= crossX)
            if (stepX && stepZ && (!open(world,bx+sx,bz) || !open(world,bx,bz+sz))) return false
            if (stepX) { bx += sx; crossX += az }
            if (stepZ) { bz += sz; crossZ += ax }
            if (!open(world,bx,bz)) return false
        }
        return true
    }
}
