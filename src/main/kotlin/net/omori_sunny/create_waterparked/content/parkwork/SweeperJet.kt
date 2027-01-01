package net.omori_sunny.create_waterparked.content.parkwork

import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.entity.EntityTypeTest
import net.minecraft.world.phys.AABB
import net.omori_sunny.create_waterparked.content.current.CurrentFlow
import net.omori_sunny.create_waterparked.content.micro.MicroPoint
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import java.util.function.Predicate
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** The arm has ONE outlet. Its local bearing is the saved control word.
 * Only successful water payments advance that bearing. */
internal object SweeperJet {
    const val TURN = 96
    const val PLAYER_SPEED = .42
    const val BALL_SPEED = .20
    const val DEGREES = 360.0/TURN
    fun advance(slot: Int, reverse: Boolean, ticks: Int) = (slot + if (reverse) -ticks else ticks).mod(TURN)
    fun world(slot: Int, face: Int) = (slot + face*(TURN/4)).mod(TURN)
    private val banks = Array(4) { span ->
        val lip = if (span == 0) 7.0 else span*8.0-1
        val y = if (span == 0) 7.5 else 6.5+.5*span
        val pool = if (span == 0) 5.0 else 1.5*(span+1)
        val surface = if (span == 0) 16.0/3 else 16.0/9
        val speed = (pool*16-lip)/(.5+sqrt(.25+y+surface))
        Array(TURN) { slot ->
            val a = 2*Math.PI*slot/TURN
            val dx = if (slot%(TURN/2) == 0) .0 else sin(a)
            val dz = if (slot%(TURN/2) == TURN/4) .0 else -cos(a)
            listOf(Jet(lip*dx,y,lip*dz,speed*dx,1.0,speed*dz,2.0+.5*span,drop=1))
        }
    }
    fun jets(span: Int, slot: Int) = banks[span][slot]
}

/** Signed travel prevents repeated hits by toggling redstone over a guest.
 * No entity or world references are retained between water payments. */
internal class SweepContacts {
    private var travel = 0L
    private var payments = 0
    // A client, a dry jet or an empty pool never needs a contact table.
    private var last: Int2LongOpenHashMap? = null
    private val contacts = ArrayList<Entity>()

    fun reset() {
        last = null
        travel = 0L
        payments = 0
    }

    internal fun advance(ticks: Int) { travel += ticks }
    internal fun ready(id: Int): Boolean {
        val history = last ?: return true
        val at = history.get(id)
        return at == Long.MIN_VALUE || abs(travel-at) >= SweeperJet.TURN
    }

    internal fun mark(id: Int) {
        val history = last ?: Int2LongOpenHashMap(4).also { it.defaultReturnValue(Long.MIN_VALUE); last = it }
        history.put(id,travel)
    }

    fun spray(world: ServerLevel, origin: BlockPos, face: Direction, span: Int, jet: Jet, stop: Int, reverse: Boolean) {
        val dx = -jet.dx*face.stepZ-jet.dz*face.stepX
        val dz = jet.dx*face.stepX-jet.dz*face.stepZ
        val start = ParkworkFlow.point(jet,.0,face)
        offer(world,span,jet,reverse,origin.x+start.x,origin.y+start.y,origin.z+start.z,
            dx,dz,abs(stop)/ParkworkFlow.STEPS)
    }

    fun micro(world: ServerLevel, angle: Int, path: List<MicroPoint>, reverse: Boolean) {
        val jet = SweeperJet.jets(0,angle)[0]
        val a = path.first()
        val b = path.last()
        val time = 16*((b.x-a.x)*jet.dx+(b.z-a.z)*jet.dz)/(jet.dx*jet.dx+jet.dz*jet.dz)
        offer(world,0,jet,reverse,a.x/3,a.y/3,a.z/3,jet.dx,jet.dz,time)
    }

    private fun offer(world: ServerLevel, span: Int, jet: Jet, reverse: Boolean,
                      x: Double, y: Double, z: Double, dx: Double, dz: Double, time: Double) {
        val step = if (span == 0) 2 else 1
        advance(if (reverse) -step else step)
        val history = last
        if (history != null && ++payments == SweeperJet.TURN) {
            payments = 0
            val ids = history.keys.iterator()
            while (ids.hasNext()) {
                val id = ids.nextInt()
                if (ready(id) || world.getEntity(id) == null) ids.remove()
            }
            if (history.isEmpty()) last = null
        }
        if (time <= 0.0) return
        val scale = if (span == 0) 48.0 else 16.0
        val radius = jet.width/(2*scale)
        val area = AABB(x,y+.25/scale,z,x+time*dx/scale,y+time*(1-time)/scale,z+time*dz/scale).inflate(radius)
        val speed = sqrt(dx*dx+dz*dz)
        val ux = dx/speed
        val uz = dz/speed
        world.getEntities(Query.any,area,Query.contact,contacts)
        try {
            for (guest in contacts) {
                // The projection onto the live, clipped ray must be reached
                // by the paid spray. Never test the arc behind a glass pane.
                val ax = guest.x-x
                val az = guest.z-z
                val t = (ax*ux+az*uz)*scale/speed
                if (t < 0 || t > time || abs(ax*uz-az*ux) > radius+guest.bbWidth*.5) continue
                val high = y+t*(1-t)/scale
                val box = guest.boundingBox
                if (box.minY > high+radius || box.maxY < high-radius) continue
                if (guest.isOnFire) guest.clearFire()
                if (ready(guest.id) && nudge(world,guest,span,ux,uz)) mark(guest.id)
            }
        } finally {
            contacts.clear()
        }
    }

    internal fun nudge(world: ServerLevel, guest: Entity, span: Int, ux: Double, uz: Double): Boolean {
        val target = when (guest) {
            is Player -> {
                if (span == 0 || guest.isPassenger || guest.isVehicle || guest.isFallFlying ||
                    guest.abilities.flying || guest.isSleeping || guest.isNoGravity) return false
                SweeperJet.PLAYER_SPEED
            }
            is BeachBallEntity -> if (CurrentFlow.eligible(guest)) SweeperJet.BALL_SPEED+.035*span else return false
            else -> return false
        }
        val v = guest.deltaMovement
        if (v.lengthSqr() !in .0..1.0) return false
        val delta = (target-v.x*ux-v.z*uz).coerceAtMost(target)
        if (delta <= .0) return false
        val vx = v.x+delta*ux
        val vz = v.z+delta*uz
        val sweep = guest.boundingBox.expandTowards(2*vx,.0,2*vz)
        if (!world.hasChunksAt(BlockPos.containing(sweep.minX-1,sweep.minY,sweep.minZ-1),
                BlockPos.containing(sweep.maxX+1,sweep.maxY,sweep.maxZ+1)) ||
            !world.worldBorder.isWithinBounds(sweep) || !world.noCollision(guest,sweep)) return false
        guest.setDeltaMovement(vx,v.y,vz)
        guest.hasImpulse = true
        if (guest is Player) guest.hurtMarked = true
        return true
    }

    // The micro solver runs independently of Minecraft. Load the entity
    // filter only when the server tests an actual stroke of the jet.
    private object Query {
        val any = EntityTypeTest.forClass(Entity::class.java)
        val contact = Predicate<Entity> { (it is Player || it is BeachBallEntity || it.isOnFire) &&
            it.isAlive && !it.isSpectator && !it.noPhysics }
    }
}
