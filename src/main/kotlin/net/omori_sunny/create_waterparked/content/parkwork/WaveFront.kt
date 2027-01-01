package net.omori_sunny.create_waterparked.content.parkwork

import it.unimi.dsi.fastutil.ints.IntOpenHashSet
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.entity.EntityTypeTest
import net.minecraft.world.phys.AABB
import net.omori_sunny.create_waterparked.content.current.CurrentFlow
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.registry.ModParticles
import java.util.function.Predicate
import kotlin.math.abs
import kotlin.math.floor

/** A short lived, server-owned crest. Each active lane advances one cell every
 * two ticks. A missing source closes that lane for good. Cost is proportional
 * to the new strip, independent of the number of swimmers in the pool. */
internal class WaveFront(private val origin: BlockPos, val face: Direction, private val span: Int,
                         private val radius: Int, private val reach: Int, private val band: Int,
                         private val launched: Long) {
    private val dx = face.stepX
    private val dz = face.stepZ
    private val first = 1+span/2
    private val surface = origin.y+8.0/9
    private val cursor = BlockPos.MutableBlockPos()
    private var lanes = (1 shl (2*radius+1))-1
    private var row = -1
    private val contacts = ArrayList<Entity>(4)
    private val hit = IntOpenHashSet(4)

    private fun wet(level: ServerLevel, distance: Int, offset: Int) = open(level,cursor.set(
        origin.x+dx*distance-dz*offset,origin.y,origin.z+dz*distance+dx*offset))

    fun advance(level: ServerLevel): Boolean {
        val age = level.gameTime-launched
        if (age < 0L || age >= 2L*reach || lanes == 0) return false
        val step = (age/2).toInt()
        if (step == row) return true
        if (step != row+1) return false // no catch-up impulses after an unload
        row = step
        val distance = first+row
        for (side in -radius..radius) {
            val bit = 1 shl (side+radius)
            if (lanes and bit != 0 && !wet(level,distance,side)) lanes = lanes and bit.inv()
        }
        if (row == 0) {
            lanes = connected(lanes,radius)
            if (lanes != 0) level.playSound(null,origin,SoundEvents.GENERIC_SPLASH,
                SoundSource.BLOCKS,.4f+.12f*span,1.35f-.13f*band)
        }
        if (lanes == 0) return false
        val x = origin.x+.5+dx*distance
        val z = origin.z+.5+dz*distance
        var mask = lanes
        while (mask != 0) {
            val side = mask.countTrailingZeroBits()
            val count = (mask ushr side).inv().countTrailingZeroBits()
            val across = side-radius+.5*(count-1)
            level.sendParticles(ModParticles.WAVE_CREST,x-dz*across,surface,z+dx*across,
                0,dx*count.toDouble(),band.toDouble(),dz*count.toDouble(),1.0)
            mask = mask and (((1 shl count)-1) shl side).inv()
        }
        val halfX = .5+abs(dz)*radius
        val halfZ = .5+abs(dx)*radius
        val area = AABB(x-halfX,surface-.10,z-halfZ,x+halfX,surface+.08,z+halfZ)
        level.getEntities(ANY,area,CONTACT,contacts)
        // Passengers in one lane share a single live check of the
        // run-out cell. Nothing about that cell survives this row.
        var checked = 0
        var runOut = 0
        try {
            for (guest in contacts) {
                if (guest.id in hit || !carries(guest)) continue
                val along = (guest.x-x)*dx+(guest.z-z)*dz
                val side = floor((guest.z-z)*dx-(guest.x-x)*dz+.5).toInt()
                if (along < -.5 || along >= .5 || side !in -radius..radius) continue
                val lane = 1 shl (side+radius)
                if (lanes and lane == 0) continue
                if (checked and lane == 0) {
                    checked = checked or lane
                    if (wet(level,distance+1,side)) runOut = runOut or lane
                }
                if (runOut and lane != 0 && push(level,guest)) hit.add(guest.id)
            }
        } finally {
            contacts.clear()
        }
        return true
    }

    internal fun carries(guest: Entity) = when (guest) {
        is BeachBallEntity -> CurrentFlow.eligible(guest)
        is InflatableBoat1x2Entity -> span > 0 && guest.bbWidth <= 2*radius+1 && CurrentFlow.eligible(guest) &&
            abs((guest.firstPassenger as? Player)?.zza ?: 0f) < .01f
        is Player -> span > 0 && !guest.isVehicle && !guest.isPassenger && !guest.isNoGravity && CurrentFlow.swimmer(guest) &&
            guest.getItemBySlot(EquipmentSlot.CHEST).`is`(ModItems.STRIPED_SWIM_RING)
        else -> false
    }

    internal fun push(level: ServerLevel, guest: Entity): Boolean {
        val before = guest.deltaMovement
        if (before.lengthSqr() !in .0..1.0) return false
        val speed = speed(band)
        val delta = maxOf(0.0,speed-before.x*dx-before.z*dz)
        val vx = before.x+dx*delta
        val vz = before.z+dz*delta
        val rise = when (guest) {
            is BeachBallEntity -> ballRise(band)
            is Player -> .09+.025*band
            else -> .05+.012*band
        }
        val vy = maxOf(before.y,rise)
        // Include the passengers. Under low beams keep the horizontal nudge
        // only. A sloped ceiling can overlap the swept box between end poses.
        var hull = guest.boundingBox
        if (guest.isVehicle) for (rider in guest.indirectPassengers) hull = hull.minmax(rider.boundingBox)
        val sweep = hull.expandTowards(vx*2,0.0,vz*2)
        if (sweep.maxX-sweep.minX > 8 || sweep.maxZ-sweep.minZ > 8 ||
            !level.hasChunksAt(BlockPos.containing(sweep.minX-1,sweep.minY,sweep.minZ-1),
                BlockPos.containing(sweep.maxX+1,sweep.maxY+1,sweep.maxZ+1)) ||
            !level.worldBorder.isWithinBounds(sweep) || !level.noCollision(guest,sweep)) return false
        val clearance = if (guest is BeachBallEntity) 1.0 else .75
        val top = if (level.noCollision(guest,sweep.expandTowards(0.0,clearance,0.0))) vy else before.y
        if (delta == 0.0 && top == before.y) return false
        guest.setDeltaMovement(vx,top,vz)
        guest.hasImpulse = true
        if (guest is Player) guest.hurtMarked = true
        return true
    }

    companion object {
        fun speed(band: Int) = .16+band*.035
        fun ballRise(band: Int) = .15+.035*band

        private val ANY = EntityTypeTest.forClass(Entity::class.java)
        private val CONTACT = Predicate<Entity> { (it is Player || it is BeachBallEntity ||
            it is InflatableBoat1x2Entity) && it.isAlive && !it.isSpectator && !it.noPhysics }

        fun ready(level: ServerLevel, pos: BlockPos, face: Direction, span: Int) =
            open(level,pos.relative(face,1+span/2))

        private fun open(level: ServerLevel, pos: BlockPos): Boolean {
            if (!level.isLoaded(pos) || !level.worldBorder.isWithinBounds(pos)) return false
            val state = level.getBlockState(pos)
            return state.`is`(Blocks.WATER) && state.fluidState.isSource && level.isEmptyBlock(pos.above())
        }

        internal fun connected(bits: Int, radius: Int): Int {
            var centre = bits and (1 shl radius)
            repeat(radius) { centre = (centre or (centre shl 1) or (centre ushr 1)) and bits }
            return centre
        }
    }
}
