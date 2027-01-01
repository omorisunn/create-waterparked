package net.omori_sunny.create_waterparked.content.parkwork

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.vehicle.Boat
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import kotlin.math.abs

internal object FixtureFlow {
    /** Reading a conductive neighbour can also read the next block out.
     * Missing chunks suspend the switch rather than selecting its left port. */
    fun inputsLoaded(level: ServerLevel, pos: BlockPos, distance: Int): Boolean {
        val r = distance+1
        return level.hasChunksAt(pos.offset(-r,0,-r),pos.offset(r,0,r))
    }

    fun power(level: ServerLevel, pos: BlockPos, span: Int): Int {
        val side = if (span == 1) 1 else 2
        if (!inputsLoaded(level,pos,side)) return -1
        var power = 0
        for (d in Direction.entries) {
            val contact = pos.relative(d,if (d.axis.isHorizontal) side else 1)
            power = maxOf(power,level.getSignal(contact,d))
            if (power == 15) break
        }
        return power
    }

    /** The detection volume is beneath the arch, between the two banks.
     * A row may be driven by passing boats or held open with redstone. */
    fun lane(x: Double, y: Double, z: Double, dx: Int, dz: Int, span: Int): AABB {
        val edge = if (span == 0) 1.0/6 else span*.5
        val reach = raftReach(span)/(if (span == 0) 3.0 else 1.0)-edge
        val radius = if (span == 0) .42 else edge+.6
        val low = if (span == 0) .2 else .5
        return AABB(x+dx*edge,y-low,z+dz*edge,x+dx*reach,y+low*3,z+dz*reach)
            .inflate(abs(dz)*radius,0.0,abs(dx)*radius)
    }

    fun boats(level: ServerLevel, area: AABB): List<Entity> = level.getEntities(null,area) {
        (it is Boat || it is InflatableBoat1x2Entity) && it.isAlive && !it.isSpectator
    }

    internal fun flights(level: ServerLevel, pos: BlockPos, face: Direction, cycle: WorkCycle): ParkworkFlow.Flights {
        val old = cycle.flights
        if (old != null && old.origin == pos && old.face == face && old.floor == level.minBuildHeight) return old
        return ParkworkFlow.Flights(pos,face,level.minBuildHeight,cycle.spec.jets).also { cycle.flights = it }
    }

    /** Allocate the measured flow over parallel jets. Stage all paid paths
     * before committing any transfer, including the last partial mB. */
    private fun parallel(level: ServerLevel, pos: BlockPos, face: Direction, cycle: WorkCycle,
                         start: Int = 0, open: Int = cycle.spec.jets.size): IntArray? {
        val jets = cycle.spec.jets
        val ring = cycle.spec.kind == WorkKind.SPRAY_RING
        val amount = if (ring) SprayRing.amount(open,cycle.spec.size.span,cycle.water) else cycle.fixtureAmount()
        val count = minOf(amount,open)
        if (count <= 0) return null
        val flights = flights(level,pos,face,cycle)
        val paths = Array(count) { i ->
            flights.trace(level,(start+i)%jets.size).also { if (it.unloaded) return null }
        }
        if (ring) cycle.take(amount,true) else cycle.tick()
        val ends = IntArray(jets.size)
        for (i in paths.indices) {
            ParkworkFlow.deliver(level,paths[i],portion(amount,i,count))
            ends[(start+i)%jets.size] = paths[i].stop
        }
        ParkworkFlow.extinguish(level,pos,face,jets,ends,fixture=true)
        return ends
    }

    /** Never debit a stream before all its chunks are known. */
    fun discharge(level: ServerLevel, pos: BlockPos, face: Direction, cycle: WorkCycle,
                  bubble: BubbleLift? = null, mooring: MooringJet? = null): IntArray? {
        if (cycle.water <= 0 || cycle.waitingForCharge) return null
        val spec = cycle.spec
        val fixture = requireNotNull(spec.kind.fixture)
        if (fixture == WaterFixture.MOORING_JET) return mooring?.discharge(level,face,cycle)
        if (fixture == WaterFixture.BUBBLE_LIFT) return bubble?.discharge(level,face,cycle)
        if (fixture.overhead || fixture == WaterFixture.DIVING_PLATFORM) return parallel(level,pos,face,cycle)
        if (fixture == WaterFixture.SURF_PAD) {
            val start = cycle.elapsed == 0
            val ends = parallel(level,pos,face,cycle) ?: return null
            if (start) {
                val reach = abs(spec.jets.first().dz)*ends.minOf { abs(it) }/(ParkworkFlow.STEPS*16)
                SurfPad.launch(level,cycle.surfPress,Vec3.atBottomCenterOf(pos.above()),face,spec.size.span,reach)
                cycle.surfPress = null
            }
            return ends
        }
        val cannon = fixture == WaterFixture.WATER_CANNON
        val power = if (fixture.redstone && cycle.wave == null && !cannon) power(level,pos,spec.size.span) else 0
        if (power < 0) return null
        val sweep = cycle.sweep
        if (sweep != null) {
            val reverse = power > 0
            val slot = SweeperJet.advance(cycle.driveCode,reverse,1)
            val jet = SweeperJet.jets(spec.size.span,slot)[0]
            // Trace once for the outlet, the catch tray and every guest.
            val path = ParkworkFlow.trace(level,pos,face,jet)
            if (path.unloaded) return null
            val amount = cycle.tick()
            if (amount <= 0) return null
            cycle.rotateTo(slot)
            ParkworkFlow.deliver(level,path,amount)
            sweep.spray(level,pos,face,spec.size.span,jet,path.stop,reverse)
            return intArrayOf(path.stop)
        }
        if (fixture == WaterFixture.SPRAY_RING)
            return parallel(level,pos,face,cycle,SprayRing.first(level.gameTime),SprayRing.open(power))
        if (fixture == WaterFixture.RAFT_ARCH) {
            val gate = requireNotNull(cycle.raftGate)
            if (power == 0 && !gate.open(level.gameTime,face.ordinal) {
                val lane = lane(pos.x+.5,pos.y.toDouble(),pos.z+.5,face.stepX,face.stepZ,spec.size.span)
                boats(level,lane).isNotEmpty()
            }) return null
            return parallel(level,pos,face,cycle)
        }
        val slot = if (cannon) cycle.driveCode else fixture.outlet(power,level.gameTime,cycle.tipRight)
        val jet = spec.jets[slot]
        val path = flights(level,pos,face,cycle).trace(level,slot)
        if (path.unloaded) return null
        // A clipped or redirected sheet cannot power the pool beyond it.
        if (cycle.wave != null && path.hit?.blockPos != pos.relative(face,1+spec.size.span/2)) return null
        val starting = fixture == WaterFixture.PULSE_GEYSER && cycle.phase == Phase.FILL
        val amount = cycle.tick()
        if (amount <= 0) return null
        val ends = IntArray(spec.jets.size)
        ends[slot] = path.stop
        // The operator already paid for one impact. No secondary fluid transfer or entity effects.
        if (cannon) return ends
        ParkworkFlow.deliver(level,path,amount)
        if (starting) {
            val rise = (jet.height(abs(path.stop)/ParkworkFlow.STEPS)-jet.y)/16
            pulse(level,Vec3.atBottomCenterOf(pos.above()),rise,spec.size.span)
        }
        ParkworkFlow.extinguish(level,pos,face,spec.jets,ends,fixture=true)
        return ends
    }

    /** Only the first paid splash can launch someone standing over the grate.
     * Adjacent jets cannot stack velocities. Keep horizontal movement and let
     * players walk across an active pad by crouching. */
    fun pulse(level: ServerLevel, nozzle: Vec3, rise: Double, span: Int) {
        if (rise < .4) return
        val radius = if (span == 0) .08 else (3.0+2*span)/32
        val plate = AABB(nozzle.x-radius,nozzle.y-.08,nozzle.z-radius,
            nozzle.x+radius,nozzle.y+.2,nozzle.z+radius)
        val velocity = if (span == 0) .39 else .48+.06*span
        level.playSound(null,nozzle.x,nozzle.y,nozzle.z,SoundEvents.GENERIC_SPLASH,
            SoundSource.BLOCKS,.35f+.15f*span,1.4f-.15f*span)
        for (entity in level.getEntitiesOfClass(LivingEntity::class.java,plate)) {
            if (entity.isSpectator || !entity.isAlive || entity.isPassenger || entity.isVehicle ||
                entity.isShiftKeyDown || entity.isFallFlying || entity is Player && entity.abilities.flying) continue
            if (abs(entity.y-nozzle.y) > .2 || entity.deltaMovement.y >= velocity) continue
            if (!level.noCollision(entity,entity.boundingBox.move(0.0,velocity,0.0))) continue
            val motion = entity.deltaMovement
            entity.setDeltaMovement(motion.x,velocity,motion.z)
            entity.hasImpulse = true
            if (entity is Player) entity.hurtMarked = true
            entity.fallDistance = 0f
        }
    }
}
