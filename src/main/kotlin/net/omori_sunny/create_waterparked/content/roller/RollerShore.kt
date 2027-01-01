package net.omori_sunny.create_waterparked.content.roller

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.tags.FluidTags
import net.minecraft.util.Mth
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.raft.RaftClearance
import net.omori_sunny.create_waterparked.content.raft.RaftPose
import kotlin.math.abs

/** A powered inlet at water level can lift the bow over its own 3/16 plate. */
internal object RollerShore {
    // The bow must cross the cell boundary on its own. Reject side impacts and the outer
    // 1/8 of each lane so neighbouring inlets can never compete for the same hull.
    fun inlet(box: AABB, movement: Vec3, water: Double): BlockPos? {
        val alongX = abs(movement.x) >= abs(movement.z)
        val forward = if (alongX) movement.x else movement.z
        val lateral = if (alongX) movement.z else movement.x
        val speed = abs(forward)
        if (speed !in .001..1.0 || abs(lateral) * 4 > speed || abs(movement.y) > .0625) return null
        val positive = forward > .0
        val bow = if (alongX) {
            if (positive) box.maxX else -box.minX
        } else if (positive) box.maxZ else -box.minZ
        val edge = Mth.ceil(bow - 1e-6)
        if (edge + 1e-6 >= bow + speed) return null
        val y = Mth.ceil(water - 1e-6)
        val rise = y + RollerDeckFace.UPPER.surface - box.minY
        // waterLevel also sees a newly placed hull up to .025 above water. Only lift a wet hull.
        if (water < box.minY - 1e-6 || water < y - .125 || rise < 1.0 / 16 || rise > 7.0 / 16) return null
        val middle = if (alongX) (box.minZ + box.maxZ) * .5 else (box.minX + box.maxX) * .5
        val lane = Mth.floor(middle)
        val offset = middle - lane - .5
        if (abs(offset) > .375 || abs(offset + lateral) > .375) return null
        val column = if (positive) edge else -edge - 1
        return if (alongX) BlockPos(column, y, lane) else BlockPos(lane, y, column)
    }

    fun powered(segment: RollerConveyorBlockEntity, deck: RollerConveyorBlockEntity, direction: Direction): Boolean {
        if (!deck.driveControlsDirection() || deck.hingeAssembled() || segment.plotPose() != null) return false
        val speed = deck.runDeckSpeed()
        if (!speed.isFinite() || speed == 0f) return false
        return if (speed > 0) segment.index == 0 && direction == deck.deckFacing
        else segment.index == deck.deckLength - 1 && direction == deck.deckFacing.opposite
    }

    // A slightly angled bow can touch first. Turning a 2x2 hull square too soon would
    // shorten its reach, lose contact and strand the driver against the lip.
    fun waitingForBow(centre: Vec3, cell: BlockPos, direction: Direction): Boolean =
        (cell.x + .5 - centre.x) * direction.stepX + (cell.z + .5 - centre.z) * direction.stepZ >= 1.5 - 1e-6

    fun lift(boat: InflatableBoat1x2Entity, pos: BlockPos, direction: Direction, movement: Vec3): Vec3? {
        val level = boat.level()
        val wet = pos.relative(direction.opposite).below()
        if (!level.isLoaded(wet)) return null
        val fluid = level.getFluidState(wet)
        if (!fluid.`is`(FluidTags.WATER) || fluid.getHeight(level, wet) < .875f) return null
        val pose = RaftPose.flat(boat.yRot)
        val axis = Vec3.atLowerCornerOf(direction.normal)
        if (pose.forward.dot(axis) < .97) return null

        val centre = boat.boundingBox.center
        val rise = pos.y + RollerDeckFace.UPPER.surface - boat.boundingBox.minY
        val step = Vec3(movement.x, rise, movement.z)
        val landing = centre.add(step)
        // The next move also centres the hull. Sweep through that correction so a post
        // just beside the incoming rider cannot catch their head above the roller.
        val station = Vec3(pos.x + .5, landing.y, pos.z + .5)
        val sweep = RaftClearance(boat).Sweep { swept, _, _ -> blocked(boat, swept) }
        // Entity.move clips vertical travel before horizontal motion. Keep these sweeps
        // separate so the bank below the roller stays solid. Check occupied seats too.
        val straight = RaftPose.flat(direction.toYRot())
        if (sweep.blocked(centre, pose) || sweep.blocked(centre.add(.0, rise, .0), pose) ||
            sweep.blocked(landing, pose)) return null
        if (waitingForBow(landing, pos, direction) && sweep.blocked(station, pose)) return null
        if (sweep.blocked(landing, straight) || sweep.blocked(station, straight)) return null
        return step
    }

    // Vanilla checks the hull only. A rider's head can meet a beam after clearing the
    // inlet, or move sideways into a post when the next row turns the hull.
    fun passengersClear(boat: InflatableBoat1x2Entity, step: Vec3, yaw: Float = boat.yRot): Boolean {
        if (!boat.isVehicle) return true
        val center = boat.position().add(.0, InflatableBoat1x2Entity.CENTRE_OFFSET_Y, .0)
        val start = RaftPose.flat(boat.yRot)
        val turn = if (yaw == boat.yRot) null else RaftPose.flat(yaw)
        for (rider in boat.passengers) {
            val at = boat.seatPosition(rider, center, start)
            val travel = if (turn == null) step else boat.seatPosition(rider, center, turn).subtract(at).add(step)
            if (blocked(boat, boat.seatedBox(rider, at).expandTowards(travel))) return false
        }
        return true
    }

    private fun blocked(boat: InflatableBoat1x2Entity, swept: AABB): Boolean {
        val level = boat.level()
        val box = swept.deflate(1e-6)
        return box.minY < level.minBuildHeight || box.maxY > level.maxBuildHeight ||
            !level.worldBorder.isWithinBounds(box) ||
            !loaded(boat, box) || !level.noBlockCollision(boat, box)
    }

    private fun loaded(boat: InflatableBoat1x2Entity, box: AABB): Boolean {
        val level = boat.level()
        for (x in (Mth.floor(box.minX) shr 4)..(Mth.floor(box.maxX) shr 4))
            for (z in (Mth.floor(box.minZ) shr 4)..(Mth.floor(box.maxZ) shr 4))
                if (!level.hasChunk(x, z)) return false
        return true
    }
}
