package net.omori_sunny.create_waterparked.content.roller

import com.simibubi.create.content.kinetics.base.KineticBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelReader
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.config.ModConfig

// the run of roller segments a deck is made of, gathered the way its segments face
object RollerDeck {

    // re-gathers the run a segment belongs to, the way that segment itself faces
    @JvmStatic
    fun init(level: Level, pos: BlockPos) {
        val state = level.getBlockState(pos)
        if (state.block !is RollerConveyorBlock) return
        refresh(level, pos, state.getValue(RollerConveyorBlock.HORIZONTAL_FACING), false)
    }

    // a segment that was just placed or turned decides the direction, and the whole run is turned to match
    @JvmStatic
    fun turnRun(level: Level, pos: BlockPos, facing: Direction) {
        refresh(level, pos, facing, true)
    }

    fun segments(level: LevelReader, pos: BlockPos): List<BlockPos> {
        if (!isSegment(level, pos)) return emptyList()
        return segments(level, pos, level.getBlockState(pos).getValue(RollerConveyorBlock.HORIZONTAL_FACING))
    }

    fun segments(level: LevelReader, pos: BlockPos, facing: Direction): List<BlockPos> =
        segments(level, pos, facing, ModConfig.rollerDeckMaxLength())

    private fun segments(level: LevelReader, pos: BlockPos, facing: Direction, limit: Int): List<BlockPos> {
        var incomplete = false
        val range = rollerPartition(limit) { offset ->
            val cell = pos.relative(facing, offset)
            if (!loaded(level, cell)) {
                incomplete = true
                return@rollerPartition null
            }
            // A crossing row can accept loads via its side input, but remains a separate deck.
            if (!alongAxis(level, cell, facing)) return@rollerPartition null
            controllerOf(level, cell) ?: cell
        }
        // A chunk boundary is not a deck end. Keep the old ownership until both sides are visible.
        return if (incomplete) emptyList() else range.map { pos.relative(facing, it) }
    }

    fun controllerOf(level: LevelReader, pos: BlockPos): BlockPos? =
        (level.getBlockEntity(pos) as? RollerConveyorBlockEntity)?.controllerPosition()

    private fun alongAxis(level: LevelReader, pos: BlockPos, facing: Direction): Boolean {
        val state = level.getBlockState(pos)
        return state.block is RollerConveyorBlock &&
            state.getValue(RollerConveyorBlock.HORIZONTAL_FACING).axis == facing.axis
    }

    // A segment has an end whenever either adjacent cell is outside its physical run.
    fun isEnd(level: LevelReader, pos: BlockPos, facing: Direction): Boolean {
        fun open(cell: BlockPos) = !loaded(level, cell) || !alongAxis(level, cell, facing)
        return open(pos.relative(facing)) || open(pos.relative(facing.opposite))
    }

    // a hinged run turns about its shaft, so its travel direction is fixed until the shaft comes back out
    fun isHinged(level: LevelReader, pos: BlockPos): Boolean {
        val state = level.getBlockState(pos)
        if (state.block !is RollerConveyorBlock) return false
        val facing = state.getValue(RollerConveyorBlock.HORIZONTAL_FACING)
        fun hinged(cell: BlockPos): Boolean {
            if (!loaded(level, cell)) return false
            val member = level.getBlockEntity(cell) as? RollerConveyorBlockEntity ?: return false
            if (cell != pos && member.deckFacing.axis != facing.axis) return false
            if (member.isController) return member.hingeSide != RollerHinge.Side.NONE
            val head = member.controllerPosition() ?: return false
            if (!loaded(level, head)) return false
            val controller = level.getBlockEntity(head) as? RollerConveyorBlockEntity ?: return false
            return controller.hingeSide != RollerHinge.Side.NONE
        }
        // A parallel row beside this run can have an independent hinge.
        return hinged(pos) || hinged(pos.relative(facing)) || hinged(pos.relative(facing.opposite))
    }

    // Roller runs only step horizontally, so every probe stays at the original build height.
    private fun loaded(level: LevelReader, pos: BlockPos): Boolean =
        if (level is Level) level.isLoaded(pos) else level.isAreaLoaded(pos, 0)

    fun isSegment(level: LevelReader, pos: BlockPos): Boolean =
        loaded(level, pos) && level.getBlockState(pos).block is RollerConveyorBlock

    // one run travels one way: every member gets its controller, its place, its length, and that direction
    internal fun refresh(
        level: Level, pos: BlockPos, facing: Direction, alignRun: Boolean,
        limit: Int = ModConfig.rollerDeckMaxLength()
    ) {
        if (level.isClientSide) return
        val positions = segments(level, pos, facing, limit)
        if (positions.isEmpty()) return
        val controllerPos = positions.first()
        val controller = level.getBlockEntity(controllerPos) as? RollerConveyorBlockEntity ?: return
        val keptHead = controller.isController
        val oldHeads = mutableMapOf<RollerConveyorBlockEntity, Direction>()
        for ((index, member) in positions.withIndex()) {
            val segment = level.getBlockEntity(member) as? RollerConveyorBlockEntity ?: continue
            if (segment !== controller && segment.isController) oldHeads[segment] = segment.deckFacing
            segment.setDeck(controllerPos, index, positions.size)
        }
        var merged = false
        if (alignRun) for (member in positions) {
            if (!align(level, member, facing)) continue
            // A one-cell row can reverse in place without changing owners. Only the
            // block-state transition may mirror it, even if placement re-enters refresh.
            if (keptHead && member == controllerPos) {
                controller.deckInventory?.mirrorAbout(1)
                merged = true
            }
        }
        for ((old, previousFacing) in oldHeads) {
            if (old.deckInventory == null) continue
            val target = controller.inventory ?: break
            val released = old.releaseInventory() ?: continue
            // Reversing a deck mirrors its loads about its former leading edge.
            if (previousFacing == facing.opposite) released.mirrorAbout(old.index + 1)
            else released.shiftBy(old.index)
            released.mergeInto(target)
            merged = true
        }
        if (merged) controller.notifyUpdate()
        if (CreateWaterparked.LOGGER.isDebugEnabled) CreateWaterparked.LOGGER.debug(
            "[roller chain] from={} facing={} count={} head={} tail={}",
            pos, facing, positions.size, controllerPos, positions.last()
        )
    }

    // one run travels one way, so every member is turned to the direction its controller keeps
    private fun align(level: Level, pos: BlockPos, facing: Direction): Boolean {
        val state = level.getBlockState(pos)
        if (state.getValue(RollerConveyorBlock.HORIZONTAL_FACING) == facing) return false
        KineticBlockEntity.switchToBlockState(level, pos, state.setValue(RollerConveyorBlock.HORIZONTAL_FACING, facing))
        return true
    }

}
