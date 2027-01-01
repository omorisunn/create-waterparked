package net.omori_sunny.create_waterparked.content.parkwork

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.entity.EntityTypeTest
import net.minecraft.world.phys.AABB
import net.omori_sunny.create_waterparked.content.current.CurrentFlow
import net.omori_sunny.create_waterparked.content.current.CurrentMotion
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import java.util.function.Predicate
import kotlin.math.floor

/** One floor-mounted diffuser. It inspects the water as placed and never
 * writes to the column. Only the server can reserve the next paid pulse. */
internal class BubbleLift(private val origin: BlockPos, private val span: Int, slot: Int = -1) {
    private val columns = BubbleColumns()
    private val cursor = BlockPos.MutableBlockPos()
    private val x = origin.x + if (span == 0) (slot%3+.5)/3 else .5
    private val z = origin.z + if (span == 0) (slot/3%3+.5)/3 else .5
    private val y = origin.y+1.0
    private val radius = BubbleRise.radius(span)
    private var area = AABB(x-radius,y-.01,z-radius,x+radius,y,z+radius)
    var rpm = 0f
        private set
    private val source = origin.asLong() xor ((slot+1).toLong() shl 59)
    private val contacts = ArrayList<Entity>()
    private var bubblesAt = Long.MIN_VALUE

    private fun sourceAt(level: Level, dx: Int, dy: Int, dz: Int): Boolean {
        cursor.set(origin.x+dx,origin.y+dy,origin.z+dz)
        if (level.isOutsideBuildHeight(cursor) || !level.isLoaded(cursor) ||
            !level.worldBorder.isWithinBounds(cursor)) return false
        val state = level.getBlockState(cursor)
        return state.`is`(Blocks.WATER) && state.fluidState.isSource
    }

    /** All cells on one shaft share a chunk. Check its availability once,
     * then stop at the first non-source instead of traversing the whole pool. */
    private fun depth(level: Level, dx: Int, dz: Int) =
        columns.depth(dx,dz,level.maxBuildHeight-origin.y-1) { dy ->
            if (dy == 1) sourceAt(level,dx,1,dz)
            else {
                cursor.setY(origin.y+dy)
                val state = level.getBlockState(cursor)
                state.`is`(Blocks.WATER) && state.fluidState.isSource
            }
        }

    fun wet(level: Level) = sourceAt(level,0,1,0)

    private fun exits(level: Level, guest: Entity, face: Direction, height: Int): Boolean {
        val dx = guest.blockX-origin.x+face.stepX
        val dz = guest.blockZ-origin.z+face.stepZ
        if (!sourceAt(level,dx,height,dz)) return false
        val sweep = guest.boundingBox.expandTowards(face.stepX.toDouble(),.0,face.stepZ.toDouble())
        return level.hasChunksAt(BlockPos.containing(sweep.minX-1,sweep.minY,sweep.minZ-1),
            BlockPos.containing(sweep.maxX+1,sweep.maxY,sweep.maxZ+1)) &&
            level.worldBorder.isWithinBounds(sweep) && level.noCollision(guest,sweep)
    }

    private fun mode(level: Level, guest: Entity, face: Direction): Int {
        if (span == 0 && guest !is BeachBallEntity || !eligible(guest)) return 0
        val dx = guest.x-x
        val dz = guest.z-z
        if (dx*dx+dz*dz > radius*radius) return 0
        val h = depth(level,0,0)
        if (h == 0) return 0
        val box = guest.boundingBox
        if (box.minY < y-(16-BubbleRise.LIP)/16-1e-6 || box.minY >= y+h || !level.worldBorder.isWithinBounds(box)) return 0
        // Check every shaft covered by the body. Test both intervening cells
        // for the diagonal corners of a Jumbo diffuser.
        val bx = guest.blockX-origin.x
        val bz = guest.blockZ-origin.z
        if (bx != 0 && bz != 0 && (depth(level,bx,0) != h || depth(level,0,bz) != h)) return 0
        val x0 = floor(box.minX+1e-6).toInt()-origin.x
        val x1 = floor(box.maxX-1e-6).toInt()-origin.x
        val z0 = floor(box.minZ+1e-6).toInt()-origin.z
        val z1 = floor(box.maxZ-1e-6).toInt()-origin.z
        for (i in x0..x1) for (j in z0..z1) if (depth(level,i,j) != h) return 0
        val top = y+h-1.0/9
        // A standing swimmer's eyes are already above a shallow pool. Check
        // contact at the feet and test only the volume the body will enter.
        val gap = top-if (guest is Player) box.minY else box.center.y
        if (guest is Player && gap <= .0 || guest !is Player && gap < -.08) return 0
        val rise = guest is Player || BubbleRise.liftBall(gap,guest.deltaMovement.y)
        var mode = if (rise && level.noCollision(guest,box.expandTowards(.0,BubbleRise.speed(span,rpm),.0))) RISE else 0
        val exitGap = if (guest is Player) top-guest.eyeY else gap
        if (exitGap < 1.0 && CurrentFlow.eligible(guest) && exits(level,guest,face,h)) mode = mode or EXIT
        return mode
    }

    fun discharge(level: ServerLevel, facing: Direction, cycle: WorkCycle): IntArray? {
        rpm = BubbleDrive.read(level,origin,span)
        if (rpm == 0f || !wet(level)) return null
        val power = FixtureFlow.power(level,origin,span)
        if (power < 0 || cycle.tick() <= 0) return null
        val reverse = BubbleRise.reverse(rpm,power)
        paid(level,if (reverse) facing.opposite else facing,rpm)
        return if (reverse) BACK else FRONT
    }

    /** The input and water ledger have already started the current, even in
     * an empty pool. Only its local, submerged volume can impart momentum. */
    fun paid(level: ServerLevel, face: Direction, drive: Float) {
        rpm = drive
        columns.reset()
        val height = depth(level,0,0)
        if (height == 0) return
        if (area.maxY != y+height) area = AABB(x-radius,y-.01,z-radius,x+radius,y+height,z+radius)
        level.getEntities(Query.any,area,if (span == 0) Query.ball else Query.contact,contacts)
        try {
            for (guest in contacts) {
                val action = mode(level,guest,face)
                if (action != 0) push(level,guest,face,action)
            }
        } finally {
            contacts.clear()
        }
    }

    private fun push(level: Level, guest: Entity, face: Direction, action: Int) {
        if (action and RISE != 0) {
            val v = guest.deltaMovement
            // A fixed minimum makes overlapping sprays idempotent and leaves
            // a faster jump or the ball's own buoyancy intact.
            val target = BubbleRise.speed(span,rpm)
            if (v.y < target) {
                guest.setDeltaMovement(v.x,target,v.z)
                if (guest !is Player || level.isClientSide) guest.hasImpulse = true
            }
        }
        if (action and EXIT != 0 && level.gameTime%CurrentMotion.PERIOD == 0L && CurrentFlow.eligible(guest)) {
            val lateral = (guest.z-z)*face.stepX-(guest.x-x)*face.stepZ
            val along = (guest.x-x)*face.stepX+(guest.z-z)*face.stepZ
            CurrentFlow.of(level).offer(guest,source,face.stepX,face.stepZ,along,lateral,BubbleRise.EXIT_SPEED)
        }
    }

    /** Only the local swimmer predicts a paid column. Other swimmers and
     * balls already have an owner. No per-guest velocity packets are needed. */
    fun client(level: Level, face: Direction, ends: IntArray, drive: Float) {
        if (ends.size != 2 || drive == 0f) return
        rpm = drive
        val player = CurrentFlow.of(level).localMover(level) as? Player ?: return
        if (player.boundingBox.maxY < y) return
        val heading = if (ends[1] != 0) face.opposite else face
        columns.reset()
        val action = mode(level,player,heading)
        if (action != 0) push(level,player,heading,action)
    }

    /** The charged outlet is less than one pixel below the pool. Scatter
     * bubbles through the live shaft and break them at its actual surface. */
    fun particles(level: Level, budget: Int): Int {
        val now = level.gameTime
        if (budget <= 0 || now == bubblesAt || (now+source) and 1L != 0L) return 0
        bubblesAt = now
        columns.reset()
        val h = depth(level,0,0)
        if (h == 0) return 0
        var count = 0
        val random = level.random
        val top = y+h-1.0/9
        repeat(minOf(budget,1+span)) { i ->
            val dx = (random.nextDouble()-.5)*radius*1.6
            val dz = (random.nextDouble()-.5)*radius*1.6
            if (depth(level,floor(x+dx).toInt()-origin.x,floor(z+dz).toInt()-origin.z) != h) return@repeat
            val t = if (span == 0) random.nextDouble() else if (i == 0) .0 else (i-1+random.nextDouble())/span
            count++
            level.addParticle(ParticleTypes.BUBBLE,x+dx,y+.05+t*(top-y-.12),z+dz,.0,.16,.0)
        }
        if (count == budget) return count
        val width = if (span == 0) .3 else .7
        level.addParticle(ParticleTypes.BUBBLE_POP,x+(random.nextDouble()-.5)*width,top,
            z+(random.nextDouble()-.5)*width,.0,.035,.0)
        return count+1
    }

    private object Query {
        val any = EntityTypeTest.forClass(Entity::class.java)
        val contact = Predicate<Entity> { it is Player || it is BeachBallEntity }
        val ball = Predicate<Entity> { it is BeachBallEntity }
    }

    companion object {
        private val cutoff = -(BubbleRise.CONTACT*ParkworkFlow.STEPS).toInt()
        private val FRONT = intArrayOf(cutoff,0)
        private val BACK = intArrayOf(0,cutoff)
        private const val RISE = 1
        private const val EXIT = 2
        private fun eligible(guest: Entity) = guest.isAlive && guest.isInWater && !guest.noPhysics &&
            !guest.isSpectator && !guest.isPassenger && !guest.isVehicle && !guest.isNoGravity &&
            guest.deltaMovement.lengthSqr() in .0..1.0 && when (guest) {
                is Player -> CurrentFlow.swimmer(guest) && !guest.isSleeping
                is BeachBallEntity -> true
                else -> false
            }
    }
}
