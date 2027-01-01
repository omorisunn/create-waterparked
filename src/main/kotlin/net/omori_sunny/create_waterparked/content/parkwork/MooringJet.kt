package net.omori_sunny.create_waterparked.content.parkwork

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.neoforged.neoforge.common.util.FakePlayer
import net.omori_sunny.create_waterparked.content.current.CurrentFlow
import net.omori_sunny.create_waterparked.content.current.CurrentMotion
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import java.util.UUID
import kotlin.math.abs
import kotlin.math.floor

/** A transverse stream has a short, paid boarding window. No tether,
 * passenger mutation, teleport, or ownership saved to NBT. */
internal class MooringJet(private val origin: BlockPos, private val span: Int, private val slot: Int = -1) {
    private val x = origin.x + if (slot < 0) .5 else (slot%3+.5)/3
    private val z = origin.z + if (slot < 0) .5 else (slot/3%3+.5)/3
    private val surface = origin.y+Mooring.WATERLINE
    private val stride = if (span == 0) 2 else 1
    private val rate = Mooring.rate(span)
    private val charge = Mooring.charge(span)
    private val source = origin.asLong() xor ((slot+1).toLong() shl 59)
    private val cursor = BlockPos.MutableBlockPos()
    private val berths = Array(Mooring.ports(span)) { Berth(Mooring.distance(span,it)) }
    private var direction: Direction? = null
    private var registered = Long.MIN_VALUE

    private fun wet(level: ServerLevel, bx: Int, bz: Int): Boolean {
        cursor.set(bx,origin.y-1,bz)
        if (!level.isLoaded(cursor) || !level.worldBorder.isWithinBounds(cursor)) return false
        val state = level.getBlockState(cursor)
        return state.`is`(Blocks.WATER) && state.fluidState.isSource && level.isEmptyBlock(cursor.move(Direction.UP))
    }

    private fun passive(entity: Entity): Boolean {
        val box = entity.boundingBox
        if (box.minY > surface+.025 || box.maxY < surface-.025) return false
        return when (entity) {
            is BeachBallEntity -> true
            is InflatableBoat1x2Entity -> {
                val driver = entity.firstPassenger as? Player
                span > 0 && entity.bbWidth <= span && abs(entity.deltaMovement.y) < .09 &&
                    (driver == null || !driver.isShiftKeyDown && abs(driver.zza)<.01f && abs(driver.xxa)<.01f)
            }
            else -> false
        }
    }

    private inner class Berth(val distance: Int) {
        var id: UUID? = null
        // Several riders can leave in quick succession. A new visit must
        // not clear a previous rider's exclusion while they are still here.
        private val departed = ArrayList<UUID>(0)
        private var vesselId = 0
        private var driver: UUID? = null
        private var last = Long.MIN_VALUE
        private var sign = 0
        private var alongX = 0
        private var alongZ = 0
        private var bx = .0
        private var bz = .0
        private lateinit var area: AABB
        var remaining = 0
        val reserved get() = remaining*rate

        fun pose(face: Direction) {
            drop()
            bx = x + face.stepX*distance
            bz = z + face.stepZ*distance
            alongX = -face.stepZ
            alongZ = face.stepX
            val r = Mooring.SENSOR
            area = AABB(bx-r,surface-.05,bz-r,bx+r,surface+.05,bz+r)
        }

        fun drop() {
            // A path probe that never took any water must be retryable.
            if (last != Long.MIN_VALUE) id?.let(departed::add)
            last = Long.MIN_VALUE
            remaining = 0
            id = null
            driver = null
        }

        fun reset() {
            drop()
            departed.clear()
        }

        private fun along(e: Entity) = (e.x-bx)*alongX + (e.z-bz)*alongZ
        private fun across(e: Entity) = (e.z-bz)*alongX - (e.x-bx)*alongZ

        private fun resolve(world: ServerLevel): Entity? {
            val e = world.getEntity(id ?: return null) ?: return null
            if (e.id != vesselId) return null
            if (e is InflatableBoat1x2Entity) {
                val aboard = e.firstPassenger?.uuid
                if (driver != null && driver != aboard) return null
                driver = aboard
            }
            return e.takeIf {
                CurrentFlow.mooringCandidate(e) && passive(e) && abs(across(e)) < 1.5 &&
                    abs(along(e)) < 2.5 && wet(world,e.blockX,e.blockZ)
            }
        }

        fun held(now: Long) = remaining > Mooring.RELEASE && id != null && now-last in 0..stride.toLong()

        private fun connected(world: ServerLevel, face: Direction): Boolean {
            for (i in 1+span/2..distance)
                if (!wet(world,origin.x+face.stepX*i,origin.z+face.stepZ*i)) return false
            return true
        }

        fun release() { remaining = minOf(remaining,Mooring.RELEASE) }

        fun refresh(world: ServerLevel, powered: Boolean) {
            if (remaining == 0 || last != world.gameTime-stride || resolve(world) == null || !connected(world,requireNotNull(direction))) drop()
            else if (powered) release()
        }

        fun trackDepartures(world: ServerLevel) {
            if (id != null && (remaining == 0 || last != world.gameTime-stride)) drop()
            for (i in departed.lastIndex downTo 0) {
                val previous = world.getEntity(departed[i])
                if (previous == null || !area.intersects(previous.boundingBox)) departed.removeAt(i)
            }
        }

        /** A charged, unpowered berth accepts the nearest floating craft,
         * including one that came to rest while the chamber was filling. */
        fun arrive(world: ServerLevel, face: Direction) {
            var best = Double.POSITIVE_INFINITY
            var vessel: Entity? = null
            CurrentFlow.of(world).forEachContact(world,area,berth = true) { e ->
                if (e.uuid in departed || !passive(e)) return@forEachContact
                val a = along(e)
                val b = across(e)
                if (!Mooring.arrival(a,b,(e.xo-bx)*alongX + (e.zo-bz)*alongZ,
                        (e.zo-bz)*alongX - (e.xo-bx)*alongZ)) return@forEachContact
                val d = a*a+b*b
                if ((d < best || d == best && e.id < (vessel?.id ?: Int.MAX_VALUE)) && wet(world,e.blockX,e.blockZ)) {
                    best = d
                    vessel = e
                }
            }
            val next = vessel ?: return
            if (!connected(world,face)) return
            id = next.uuid
            vesselId = next.id
            driver = next.firstPassenger?.uuid
            val speed = next.deltaMovement.x*alongX+next.deltaMovement.z*alongZ
            val heading = if (abs(speed) < .001 && next is InflatableBoat1x2Entity)
                next.lookAngle.let { it.x*alongX+it.z*alongZ } else .0
            sign = Mooring.departure(speed,heading,along(next))
            remaining = Mooring.dwell(span)+Mooring.RELEASE
        }

        fun paid(world: ServerLevel) {
            // Brake fast approaches immediately, even on the off-beat of the
            // surrounding current. Subsequent impulses stay on its cadence.
            val first = last == Long.MIN_VALUE
            remaining -= stride
            last = world.gameTime
            if ((first || last % CurrentMotion.PERIOD == 0L) && registered != last) {
                CurrentFlow.of(world).paid(this@MooringJet)
                registered = last
            }
        }

        fun settle(world: ServerLevel, flow: CurrentFlow) {
            if (id == null || last != world.gameTime) return
            val e = resolve(world) ?: return drop()
            val dx = bx-e.x
            val dz = bz-e.z
            val leaving = remaining < Mooring.RELEASE
            val vx = Mooring.target(dx,leaving,sign*alongX)
            val vz = Mooring.target(dz,leaving,sign*alongZ)
            // Guard the next stride and a full block of run-out before
            // departure. Never draw a craft through a wall or onto a bank.
            val reach = if (leaving) 4 else 2
            val box = e.boundingBox.expandTowards(vx*reach,.0,vz*reach)
            if (!world.hasChunksAt(BlockPos.containing(box.minX-1,box.minY,box.minZ-1),
                    BlockPos.containing(box.maxX+1,box.maxY,box.maxZ+1)) ||
                !world.worldBorder.isWithinBounds(box)) return drop()
            for (cx in floor(box.minX+1e-6).toInt()..floor(box.maxX-1e-6).toInt())
                for (cz in floor(box.minZ+1e-6).toInt()..floor(box.maxZ-1e-6).toInt())
                    if (!wet(world,cx,cz)) return drop()
            val clear = if (e.isVehicle) box.expandTowards(.0,1.85,.0) else box
            if (!world.noCollision(e,clear)) return drop()
            flow.berth(e,source,dx*dx+dz*dz,vx,vz)
        }
    }

    // The micro solver already steps every other tick. Spread full-size
    // idle probes across those same two ticks rather than scanning each frame.
    private fun due(now: Long) = stride == 2 || ((now+source+(source ushr 20)+(source ushr 38)) and 1L) == 0L

    /** Even if the chamber just ran dry, forget a leaving vessel as soon
     * as its hull clears the berth. A later refill may welcome it back.
     * Only tracked UUIDs are checked here, never a spatial entity search. */
    fun trackDepartures(world: ServerLevel) {
        if (due(world.gameTime)) for (b in berths) b.trackDepartures(world)
    }

    private fun select(world: ServerLevel, face: Direction, water: Int, power: Int): Int {
        if (direction != face) {
            direction = face
            for (b in berths) b.pose(face)
        }
        if (power < 0 || water < rate*stride) {
            for (b in berths) b.drop()
            return 0
        }
        var available = water
        for (b in berths) {
            if (b.id == null) continue
            b.refresh(world,power > 0)
            available -= b.reserved
        }
        val scan = power == 0 && due(world.gameTime)
        var mask = 0
        for (i in berths.indices) {
            val b = berths[i]
            if (b.id == null && scan && available >= charge) {
                b.arrive(world,face)
                available -= b.reserved
            }
            if (b.id != null) mask = mask or (1 shl i)
        }
        return mask
    }

    fun discharge(world: ServerLevel, face: Direction, cycle: WorkCycle): IntArray? {
        if (berths.none { it.id != null } && (cycle.water < charge || !due(world.gameTime))) return null
        val mask = select(world,face,cycle.water,FixtureFlow.power(world,origin,span))
        if (mask == 0) return null
        val flights = FixtureFlow.flights(world,origin,face,cycle)
        var ends: IntArray? = null
        for (i in berths.indices) {
            if (mask and (1 shl i) == 0) continue
            val path = flights.trace(world,i)
            val hit = path.hit
            if (hit == null || hit.direction != Direction.UP || abs(hit.location.y-surface) > .001 ||
                !wet(world,hit.blockPos.x,hit.blockPos.z) || cycle.water < rate) {
                berths[i].drop()
                continue
            }
            check(cycle.tick() == rate)
            if (ends == null) ends = IntArray(berths.size)
            ends[i] = path.stop
            berths[i].paid(world)
        }
        return ends
    }

    fun microDemand(world: ServerLevel, face: Direction, water: Int, power: Int) =
        if (slot < 18) 0 else select(world,face,water,power)

    fun microPaid(world: ServerLevel, end: MicroPoint) {
        val b = berths.single()
        if (b.id == null || abs(end.y/3-surface) > .001 ||
            !wet(world,floor(end.x/3).toInt(),floor(end.z/3).toInt())) b.drop()
        else b.paid(world)
    }

    /** Pending impulses and departure locks belong to this loaded session. */
    fun reset() {
        registered = Long.MIN_VALUE
        direction = null
        for (berth in berths) berth.reset()
    }

    /** Re-resolve both ends after block and entity ticks. No stale
     * references after a rotation, chunk unload or grid replacement. */
    fun settle(world: ServerLevel, flow: CurrentFlow) {
        if (registered != world.gameTime || !world.isLoaded(origin)) return
        if (slot < 0) {
            val work = world.machine(origin) ?: return
            if (work.mooring !== this || work.facing != direction) return
        } else {
            val host = world.getBlockEntity(origin) as? MicroWaterparkBlockEntity ?: return
            if (host.existingMooring(slot) !== this || host.grid[slot]?.face?.direction != direction) return
        }
        for (b in berths) b.settle(world,flow)
    }

    companion object {
        fun use(level: Level, root: BlockPos, player: Player, hit: BlockHitResult,
                host: MicroWaterparkBlockEntity? = null, slot: Int = -1): InteractionResult {
            if (player.isSpectator || !player.isAlive || player.level() !== level || player is FakePlayer ||
                player.isShiftKeyDown || !DivingPlatform.freeHand(player) || hit.isInside ||
                hit.type != HitResult.Type.BLOCK || !level.isLoaded(root)) return InteractionResult.PASS
            if (level !is ServerLevel) return InteractionResult.SUCCESS
            if (!level.worldBorder.isWithinBounds(root) || !level.mayInteract(player,root) ||
                !level.mayInteract(player,hit.blockPos) || !player.canInteractWithBlock(hit.blockPos,.0) ||
                !WaterCannon.reachable(level,player,hit,host,slot)) return InteractionResult.FAIL
            val work = if (host == null) level.machine(root) else null
            val cell = host?.grid?.get(slot)
            val station = work?.mooring ?: if (host != null && !host.readOnly && !host.isRemoved &&
                cell?.part == MicroPartDef.MOORING_JET) host.mooring(slot) else return InteractionResult.FAIL
            if (station.berths.any { it.held(level.gameTime) }) {
                for (b in station.berths) b.release()
            }
            return InteractionResult.CONSUME
        }
    }
}
