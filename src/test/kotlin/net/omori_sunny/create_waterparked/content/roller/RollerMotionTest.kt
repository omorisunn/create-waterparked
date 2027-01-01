package net.omori_sunny.create_waterparked.content.roller

import dev.ryanhcode.sable.companion.math.Pose3d
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.Shapes
import net.omori_sunny.create_waterparked.content.raft.RaftClearance
import net.omori_sunny.create_waterparked.game.physics.RaftLaunch
import net.omori_sunny.create_waterparked.game.physics.SlideSpace
import java.util.UUID
import kotlin.math.abs

/** No game bootstrap. Exercise the contact and pre-collision movement used by the roller hook. */
object RollerMotionTest {
    private const val TOP = 3.0 / 16
    private val gravity = Vec3(0.0, -.0784, 0.0)

    @JvmStatic fun main(args: Array<String>) {
        // LocalPlayer sends its absolute position; the server checks it rather than pushing it again.
        check(RollerMotion.controls(client = true, player = true, local = true))
        check(!RollerMotion.controls(client = true, player = true, local = false))
        check(!RollerMotion.controls(client = false, player = true, local = false))
        check(RollerMotion.controls(client = false, player = false, local = false))
        check(!RollerMotion.controls(client = true, player = false, local = false))
        hullContacts()
        launchSupport()
        retryAfterObstruction()
        tickOwnership()
        passengerBounds()
        hingeAssembly()
        legacyAdoption()
        shaftMotion()
        landingMotion()
        beltMotion()
        motion()
        boatCorner()
        poolInlet()
        wall()
        tilt()
        println("RollerMotionTest: ownership, hull intake/exit, tick deduplication, landing speed, reversal, walking, jump, wall, plot tilt and legacy adoption OK")
    }

    private fun beltMotion() {
        for (sign in listOf(-1f, 1f)) {
            val drive = sign * .125f
            val incoming = -sign * .25f
            check(RollerMotion.beltSpeed(drive, false, 0f, false) == drive)
            check(RollerMotion.beltSpeed(drive, false, incoming, false) == incoming)
            check(RollerMotion.beltSpeed(drive, true, incoming, false) == -incoming)
            check(RollerMotion.beltSpeed(drive, true, incoming, true) == drive)
            check(RollerMotion.beltSpeed(drive, false, incoming, true) == -drive)
            check(RollerMotion.beltSpeed(0f, true, incoming, false) == 0f)
            check(RollerMotion.beltSpeed(0f, false, incoming, false) == incoming)
            check(RollerMotion.beltSpeed(drive, false, -drive / 2f, false) == -drive)
        }
    }

    private fun retryAfterObstruction() {
        val wait = RaftRetry(17, true, 105L)
        check((100L..104L).all { wait.holds(17, true, it) })
        check(!wait.holds(17, true, 105L) && !wait.holds(17, false, 101L))
        check(!wait.holds(18, true, 101L)) { "Picking up a held raft must not lock the next load" }
    }

    private fun launchSupport() {
        for (direction in Direction.Plane.HORIZONTAL) for (rpm in listOf(32.0, 192.0)) {
            val last = BlockPos(0, 3, 0)
            val run = RaftLaunch(SlideSpace.Main, last, direction, 2)
            var p = run.exit
            var v = run.axis.scale(rpm / 480.0 * 20)
            val floor = last.y + TOP
            val topShape = AABB(.0, 3.0, .0, 1.0, floor, 1.0)
            val pin = AABB(.0, 3.375, .375, .125, 3.625, .625)
            check(run.isTop(last, topShape) && !run.isTop(last, pin))
            check(!run.isTop(last.relative(direction.clockWise), topShape))
            check(!run.isTop(last.relative(direction), topShape))
            repeat(5) {
                v = v.add(.0, -.32, .0)
                p = p.add(v.scale(.01))
                val contact = checkNotNull(run.support(p, v))
                p = contact.first
                v = contact.second
            }
            close(p.y - RaftClearance.HALF_HEIGHT, floor)
            close(v.y, .0)
            close(p.subtract(run.exit).dot(run.axis), rpm / 480.0)
            check(run.support(run.exit.add(run.axis.scale(.999)), v) != null)
            check(run.support(run.exit.add(run.axis), v) == null) { "Do not extend the roller beyond the stern" }
            check(run.support(p.relative(direction.clockWise, 1.0), v) == null)
            check(run.support(p, v.reverse()) == null)
        }
    }

    private fun hullContacts() {
        fun hull(z: Double, y: Double = TOP) = AABB(-.5, y, z - 1, 1.5, y + .1875, z + 1)
        fun cells(z: Double) = (0..3).filter { RollerMotion.surface(hull(z), BlockPos(0, 0, it), null) != null }
        // The final cell must not pull an ejected hull back by its stern, in either direction.
        check(cells(4.15).isEmpty() && cells(-.15).isEmpty())
        check(RollerMotion.surface(hull(-.15), BlockPos.ZERO, null, first = Direction.NORTH)?.centered == false)
        check(RollerMotion.surface(hull(4.15), BlockPos(0, 0, 3), null, last = Direction.SOUTH)?.centered == false)
        check(RollerMotion.surface(hull(5.0), BlockPos(0, 0, 3), null, last = Direction.SOUTH) == null)
        check(cells(2.8) == listOf(2) && cells(3.0) == listOf(3))
        val cell = BlockPos(0, 0, 2)
        check(RollerMotion.surface(hull(2.8), cell.west(), null) == null)
        val hit = checkNotNull(RollerMotion.surface(hull(2.8), cell, null))
        // Neither the package centering target nor the default +/-1/16 intake offset is the hull's position.
        close(hit.offset(cell, 2, Direction.SOUTH).toDouble(), 2.8)
        close(hit.offset(cell, 1, Direction.NORTH).toDouble(), 1.2)
        check(RollerMotion.surface(hull(2.8, TOP + .18), cell, null) == null)
        check(RollerMotion.surface(hull(2.8, 0.0), cell, null) == null)
    }

    private fun tickOwnership() {
        val motion = RollerMotion()
        val mutable = BlockPos.MutableBlockPos(0, 0, 2)
        check(motion.record(mutable, 41))
        check(!motion.record(mutable, 41)) // fall callback + entityInside
        mutable.move(Direction.SOUTH)
        check(motion.claim(42) == BlockPos(0, 0, 2))
        check(motion.record(mutable, 42))
        check(motion.claim(42) == null) // another controller or a second SELF move
        check(motion.claim(43) == BlockPos(0, 0, 3))
        check(motion.claim(44) == null) // no more contacts
        check(motion.record(mutable, 44))
        check(motion.claim(46) == null) // missed a tick entirely
    }

    private fun passengerBounds() {
        check(RollerMotion.passengerActive(41L, 41L, 0))
        check(RollerMotion.passengerActive(41L, 43L, 1))
        check(!RollerMotion.passengerActive(41L, 42L, 2))
        check(!RollerMotion.passengerActive(41L, 44L, 0))
        check(!RollerMotion.passengerActive(41L, 40L, 0))
        val head = BlockPos(-12, 64, 52)
        val body = AABB(-.5, .0, -.5, .5, 1.5, .5)
        for (facing in Direction.Plane.HORIZONTAL) {
            val forward = Vec3.atLowerCornerOf(facing.normal)
            for (pitch in listOf(.0, .45, 1.1)) {
                val axis = if (facing.axis == Direction.Axis.X) forward.zRot(pitch.toFloat()) else forward.xRot(pitch.toFloat())
                fun overlaps(offset: Double) = RollerMotion.overlapsRun(
                    body, Vec3.atCenterOf(head).add(forward.scale(offset - .5)), axis, head, facing, 3
                )
                check(overlaps(.0) && overlaps(3.0) && overlaps(1.25))
                check(!overlaps(-.51) && !overlaps(3.51))
                check(overlaps(-.3) == (pitch < 1.0))
                check(overlaps(3.3) == (pitch < 1.0))
            }
        }
    }

    private fun wall() {
        // Feed the composed step to the same shape clip used by Entity.move, with 1/32 block clearance.
        for (sense in listOf(1.0, -1.0)) for (boat in listOf(false, true)) {
            val wall = Shapes.block().move(0.0, 0.0, if (sense > 0) 1.0 else -1.0)
            val box = AABB(.1, TOP, .03125, .9, .5, .96875)
            val move = RollerMotion.step(gravity, boat, Direction.SOUTH, sense * .5, null, .5)
            close(Shapes.collide(Direction.Axis.Z, box, listOf(wall), move.z), sense * .03125)
        }
    }

    private fun hingeAssembly() {
        val head = BlockPos(17, 64, -29)
        val center = BlockPos(5_000_008, 128, -7_000_008)
        for (facing in Direction.Plane.HORIZONTAL) {
            val run = (0..20).map { head.relative(facing, it) }
            for (index in listOf(0, 2, 4, 20)) {
                val chain = RollerHingeTilt.plotChain(run, center, run[index])
                check(chain[index] == center) { "Sable anchors the clicked segment, not the head" }
                check(chain.first() == center.relative(facing, -index))
                check(chain.indices.all { chain[it] == chain.first().relative(facing, it) })
            }
        }
    }

    private fun legacyAdoption() {
        val queue = RollerAdoptionQueue()
        val other = RollerAdoptionQueue()
        val arrivals = List(133) { UUID(0, it.toLong()) }
        arrivals.forEach { queue.add(it) }
        val shared = arrivals.first()
        val cancelled = arrivals[4]
        val reloaded = arrivals[5]
        queue.add(shared)
        queue.cancel(cancelled)
        queue.cancel(cancelled)
        other.add(shared)

        // A fresh assembly has its own shaft. It must neither enqueue nor tick migration work.
        RollerSubLevelScope.around {
            queue.add(UUID(0, 999))
            repeat(21) { queue.tick { error("migration during assembly") } }
        }
        repeat(20) { queue.tick { error("before tag delay") } }
        val seen = mutableListOf<UUID>()
        for (batch in listOf(64, 64, 4)) {
            val before = seen.size
            queue.tick { id ->
                seen.add(id)
                when (id) {
                    shared -> Adoption.RETRY // its world chunk is still absent
                    arrivals[3] -> { queue.cancel(id); Adoption.RETRY }
                    reloaded -> { queue.cancel(id); queue.add(id); Adoption.SKIP }
                    else -> Adoption.ADOPTED
                }
            }
            check(seen.size - before == batch)
        }
        check(seen == arrivals - cancelled)
        check(!queue.isEmpty)
        // A second dimension advances its own clock, even for the same ID.
        repeat(20) { other.tick { error("clock shared between dimensions") } }
        other.tick { check(it == shared); Adoption.ADOPTED }
        check(other.isEmpty)
        repeat(18) { queue.tick { error("retry overtook the rest of the batch") } }
        val retried = mutableListOf<UUID>()
        queue.tick { retried.add(it); Adoption.ADOPTED }
        check(retried == listOf(shared, reloaded) && queue.isEmpty)
    }

    private fun shaftMotion() {
        val pose = Pose3d().apply { orientation().rotateY(Math.PI / 2).rotateX(-Math.PI / 6) }
        for (facing in Direction.Plane.HORIZONTAL) {
            // A positive shaft turns the top towards +Z (X axle) or -X (Z axle), regardless of build order.
            val top = if (facing.axis == Direction.Axis.Z) Direction.SOUTH else Direction.WEST
            for (rpm in listOf(-192f, -32f, 32f, 192f)) {
                val drive = RollerMotion.shaftSpeed(facing, rpm, assembled = true, virtual = false).toDouble()
                val expected = Vec3.atLowerCornerOf(top.normal).scale(rpm / 480.0)
                near(RollerMotion.step(gravity, false, facing, drive, null, .5), gravity.add(expected))
                near(RollerMotion.step(gravity, true, facing, drive, pose, .5), gravity.add(pose.transformNormal(expected)))
                close(RollerMotion.shaftSpeed(facing, rpm, assembled = false, virtual = true).toDouble(), rpm / 480.0)
            }
            check(RollerMotion.shaftSpeed(facing, 0f, assembled = true, virtual = false) == 0f)
            close(RollerMotion.shaftSpeed(facing, 0f, assembled = false, virtual = false).toDouble(), 32.0 / 480)
        }
    }

    private fun landingMotion() {
        val pose = Pose3d()
        for (facing in Direction.Plane.HORIZONTAL) {
            val axis = Vec3.atLowerCornerOf(facing.normal)
            val across = Vec3.atLowerCornerOf(facing.clockWise.normal)
            for (speed in listOf(-.35, .0, .35)) {
                val local = axis.scale(speed).add(across.scale(.44)).add(.0, -.2, .0)
                close(RollerMotion.landingSpeed(facing, local, null).toDouble(), speed)
                for (i in 0..12) {
                    pose.orientation().identity().rotateXYZ(i * .31, i * .17, i * -.26)
                    val world = pose.transformNormal(local)
                    close(RollerMotion.landingSpeed(facing, world, pose).toDouble(), speed)
                }
            }
        }
    }

    private fun motion() {
        for (facing in Direction.Plane.HORIZONTAL) for (sense in listOf(-1.0, 1.0)) {
            val axis = Vec3.atLowerCornerOf(facing.normal)
            val drive = sense * 32 / 480
            val cargo = axis.scale(drive)
            val forward = RollerMotion.step(gravity, false, facing, drive, null, .5)
            near(forward, gravity.add(cargo))
            val walking = gravity.add(.09, 0.0, -.07)
            near(RollerMotion.step(walking, false, facing, drive, null, .5), walking.add(cargo))
            // Residual motion from water or the old drive must not reverse or double the raft's step.
            for (speed in listOf(-.25, .25)) {
                val inertia = gravity.add(axis.scale(speed))
                near(RollerMotion.step(inertia, true, facing, drive, null, .5), gravity.add(cargo))
            }
            val jump = Vec3(.07, .42, -.08)
            near(RollerMotion.step(jump, false, facing, drive, null, .5), jump)
            near(RollerMotion.step(walking, false, facing, 0.0, null, .5), walking)
            near(RollerMotion.step(gravity, true, facing, sense * 256 / 480, null, .5), gravity.add(axis.scale(sense * .5)))
            near(RollerMotion.step(gravity, false, facing, sense * 256 / 480, null, .5), gravity.add(axis.scale(sense * .5)))
        }
    }

    private fun boatCorner() {
        val cell = BlockPos(-12_345_678, 59, 8_765_432)
        val centre = Vec3.atBottomCenterOf(cell).add(.0, TOP, .0)
        for (facing in Direction.Plane.HORIZONTAL) {
            val along = Vec3.atLowerCornerOf(facing.normal)
            val side = Vec3.atLowerCornerOf(facing.clockWise.normal)
            for (speed in listOf(-.5, -.067, .125, .5)) for (offset in listOf(-.499, -.125, .0, .125, .499)) {
                val old = gravity.add(side.scale(kotlin.math.sign(offset) * .45))
                val driven = RollerMotion.step(old, true, facing, speed, null, .5)
                near(driven, gravity.add(along.scale(speed)))
                val foot = centre.add(side.scale(offset))
                val move = RollerMotion.align(driven, facing, foot, cell)
                close(abs(move.x) + abs(move.z), abs(speed))
                close(move.y, gravity.y)
                close(move.dot(side), -offset.coerceIn(-abs(speed), abs(speed)))
                check(move.dot(along) * speed >= 0.0)
            }
        }
    }

    private fun poolInlet() {
        for (cell in listOf(BlockPos(0, -16, -1), BlockPos(12_345_678, 41, -9_900_001))) {
            for (facing in Direction.Plane.HORIZONTAL) {
                val forward = Vec3.atLowerCornerOf(facing.normal)
                val side = Vec3.atLowerCornerOf(facing.clockWise.normal)
                val surface = cell.y - 1.0 / 9
                val shore = Vec3.atBottomCenterOf(cell).subtract(forward.scale(.5))
                val hull = AABB.ofSize(shore.subtract(forward.scale(1.125)).add(.0, 1.0 / 32 - 1.0 / 9, .0),
                    2.0, 3.0 / 16, 2.0)
                val glide = forward.scale(.25)
                check(RollerShore.waitingForBow(shore.subtract(forward.scale(1.01)), cell, facing))
                check(!RollerShore.waitingForBow(shore.subtract(forward.scale(.99)), cell, facing))
                check(RollerShore.inlet(hull, glide, surface) == cell)
                check(RollerShore.inlet(hull, forward.scale(.125), surface) == null)
                check(RollerShore.inlet(hull, Vec3.ZERO, surface) == null)
                check(RollerShore.inlet(hull, glide.add(side.scale(.1)), surface) == null)
                check(RollerShore.inlet(hull.move(side.scale(.45)), glide, surface) == null)
                check(RollerShore.inlet(hull.move(side.scale(.35)), glide.add(side.scale(.05)), surface) == null)
                check(RollerShore.inlet(hull.move(side.scale(.25)), glide, surface) == cell)
                check(RollerShore.inlet(hull.move(.0, -.1, .0), glide, surface) == null)
                check(RollerShore.inlet(hull.move(.0, .078125, .0), glide, surface) == null)
                check(RollerShore.inlet(hull, glide, surface - .2) == null)
                check(RollerShore.inlet(hull, glide.add(.0, .12, .0), surface) == null)
            }
        }
    }

    private fun tilt() {
        val pose = Pose3d()
        pose.rotationPoint().set(5_000_000.5, 16.0, -6_000_000.5)
        pose.position().set(8.0, 64.0, -3.0)
        pose.orientation().rotateY(Math.PI / 2).rotateX(-Math.PI / 6)
        val up = pose.transformNormal(Vec3(0.0, 1.0, 0.0))
        val extent = .3 * (abs(up.x) + abs(up.z)) + .9 * abs(up.y)
        val cell = BlockPos(5_000_000, 16, -6_000_001)
        val center = pose.transformPosition(Vec3.atBottomCenterOf(cell).add(0.0, TOP + extent, 0.0))
        val player = AABB.ofSize(center, .6, 1.8, .6)
        check(RollerMotion.surface(player, cell, pose)?.face == RollerDeckFace.UPPER)
        check(RollerMotion.surface(player.move(up.scale(.3)), cell, pose) == null)
        val travel = RollerMotion.step(gravity, false, Direction.SOUTH, .2, pose, .5).subtract(gravity)
        near(travel, Vec3(Math.sqrt(3.0) * .1, .1, 0.0))
        near(RollerMotion.step(gravity, true, Direction.SOUTH, -.2, pose, .5).subtract(gravity), travel.reverse())
    }

    private fun near(actual: Vec3, expected: Vec3) = close(actual.distanceTo(expected), 0.0)
    private fun close(actual: Double, expected: Double) = check(abs(actual - expected) < 1e-6) { "$actual != $expected" }
}
