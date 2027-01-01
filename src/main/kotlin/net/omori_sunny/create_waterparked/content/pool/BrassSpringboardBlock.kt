package net.omori_sunny.create_waterparked.content.pool

import com.simibubi.create.content.equipment.wrench.IWrenchable
import net.createmod.catnip.math.VoxelShaper
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.RandomSource
import net.minecraft.util.StringRepresentable
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.omori_sunny.create_waterparked.content.parkwork.DivingPlatform
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BedPart
import net.minecraft.world.level.block.state.properties.BlockStateProperties.BED_PART
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext

/**
 * The foot anchors on the deck, the head extends over the pool. Bed-style placement lets
 * Create's schematicannon print both halves for one item. Only the foot has a loot table entry.
 */
internal class BrassSpringboardBlock(properties: Properties) : HorizontalDirectionalBlock(properties), IWrenchable, EntityBlock {
    override fun codec() = CODEC

    enum class Flex(val ticks: Int) : StringRepresentable {
        REST(0), LOADED(8), REBOUND(3), SETTLING(14);

        override fun getSerializedName() = name.lowercase()
    }

    init {
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH)
            .setValue(BED_PART, BedPart.FOOT).setValue(FLEX, Flex.REST))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING, BED_PART, FLEX)
    }

    override fun rotate(state: BlockState, rotation: Rotation) =
        state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

    override fun mirror(state: BlockState, mirror: Mirror) =
        state.setValue(FACING, mirror.mirror(state.getValue(FACING)))

    private fun BlockState.isTip() = getValue(BED_PART) == BedPart.HEAD

    // Rest remains a baked model, including in chunks saved before the
    // moving tip existed. A state change creates a missing tip on demand.
    override fun newBlockEntity(pos: BlockPos, state: BlockState) =
        if (state.isTip()) SpringboardTip(pos,state) else null

    override fun getRenderShape(state: BlockState) =
        if (state.isTip() && state.getValue(FLEX) != Flex.REST) RenderShape.ENTITYBLOCK_ANIMATED else RenderShape.MODEL

    private fun BlockState.partnerSide(): Direction = if (isTip()) getValue(FACING).opposite else getValue(FACING)

    private fun BlockState.matches(other: BlockState) =
        other.`is`(this@BrassSpringboardBlock) && isTip() != other.isTip() && getValue(FACING) == other.getValue(FACING)

    private fun BlockState.asTip() = setValue(BED_PART, BedPart.HEAD).setValue(FLEX, Flex.REST)

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        val level = context.level
        val pos = context.clickedPos
        val foot = defaultBlockState().setValue(FACING, context.horizontalDirection)
        val tip = pos.relative(context.horizontalDirection)
        if (!level.getFluidState(pos).isEmpty || !foot.canSurvive(level, pos) || !canExtend(level, tip, foot)) return null
        val player = context.player
        if (player != null && (!level.mayInteract(player, tip) ||
                !player.mayUseItemAt(tip, Direction.UP, context.itemInHand))) return null
        return foot
    }

    private fun canExtend(level: Level, tip: BlockPos, foot: BlockState) =
        level.isLoaded(tip) && level.worldBorder.isWithinBounds(tip) && level.isEmptyBlock(tip) &&
            level.isUnobstructed(foot.asTip(), tip, CollisionContext.empty())

    override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
        if (level.isClientSide || state.isTip() || level.getBlockState(pos) !== state) return
        val tip = pos.relative(state.getValue(FACING))
        // Create can repeat setPlacedBy on an already printed anchor.
        val attached = level.isLoaded(tip) && state.matches(level.getBlockState(tip))
        if (!state.canSurvive(level, pos) ||
            !attached && (!canExtend(level, tip, state) || !level.setBlock(tip, state.asTip(), UPDATE_ALL))) {
            // A schematic can arrive after its destination has changed. Never overwrite the occupant.
            level.destroyBlock(pos, true)
            return
        }
        level.blockUpdated(pos, Blocks.AIR)
        state.updateNeighbourShapes(level, pos, UPDATE_ALL)
    }

    override fun canSurvive(state: BlockState, level: LevelReader, pos: BlockPos): Boolean {
        if (state.isTip()) return state.matches(level.getBlockState(pos.relative(state.partnerSide())))
        val deck = pos.below()
        return level.getBlockState(deck).isFaceSturdy(level, deck, Direction.UP)
    }

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState {
        if (side == state.partnerSide() && !state.matches(neighbor) ||
            side == Direction.DOWN && !state.isTip() && !state.canSurvive(level, pos))
            return Blocks.AIR.defaultBlockState()
        return state
    }

    override fun playerWillDestroy(level: Level, pos: BlockPos, state: BlockState, player: Player): BlockState {
        if (!level.isClientSide && player.isCreative && state.isTip()) {
            val base = pos.relative(state.partnerSide())
            val foot = level.getBlockState(base)
            if (state.matches(foot)) {
                level.setBlock(base, Blocks.AIR.defaultBlockState(), UPDATE_ALL or UPDATE_SUPPRESS_DROPS)
                level.levelEvent(player, 2001, base, getId(foot))
            }
        }
        return super.playerWillDestroy(level, pos, state, player)
    }

    private fun baseFor(level: Level, pos: BlockPos, state: BlockState, player: Player): BlockPos? {
        val other = pos.relative(state.partnerSide())
        if (!player.isAlive || player.isSpectator || player.level() !== level ||
            !level.isLoaded(other) || !level.mayInteract(player, pos) || !level.mayInteract(player, other) ||
            level.getBlockState(pos) !== state || !state.matches(level.getBlockState(other))) return null
        return if (state.isTip()) other else pos
    }

    // The two halves must stay aligned. Sneak-wrench recovers them together.
    override fun onWrenched(state: BlockState, context: UseOnContext) = InteractionResult.PASS

    override fun onSneakWrenched(state: BlockState, context: UseOnContext): InteractionResult {
        val player = context.player ?: return InteractionResult.PASS
        val level = context.level
        if (!player.mayBuild()) return InteractionResult.FAIL
        val base = baseFor(level, context.clickedPos, state, player) ?: return InteractionResult.FAIL
        val hit = BlockHitResult(base.center, context.clickedFace, base, false)
        return super<IWrenchable>.onSneakWrenched(level.getBlockState(base), UseOnContext(player, context.hand, hit))
    }

    /** Both halves load the same spring. Its settling animation does not lock
     * out another swimmer. Scheduled ticks never supply an impulse. */
    internal fun rebound(level: ServerLevel, tip: BlockPos, facing: Direction): Boolean =
        actuate(level, tip, facing, Flex.REBOUND)

    // A rider can enter from the fixed half and stand still all the way
    // through a charge. In that case vanilla need not call stepOn on the tip.
    internal fun press(level: ServerLevel, tip: BlockPos, facing: Direction) {
        actuate(level, tip, facing, Flex.LOADED)
    }

    private fun actuate(level: ServerLevel, tip: BlockPos, facing: Direction, phase: Flex): Boolean {
        if (!level.isLoaded(tip)) return false
        val head = level.getBlockState(tip)
        val base = tip.relative(facing.opposite)
        if (!head.`is`(this) || !head.isTip() || head.getValue(FACING) != facing ||
            !level.isLoaded(base) || !head.matches(level.getBlockState(base))) return false
        return head.getValue(FLEX) == phase || flex(level,tip,head,phase)
    }

    override fun stepOn(level: Level, pos: BlockPos, state: BlockState, entity: Entity) {
        if (level is ServerLevel && state.isTip() && state.getValue(FLEX) == Flex.REST &&
            entity is Player && !entity.isSpectator && SpringboardFlight.standing(entity, pos))
            flex(level, pos, state, Flex.LOADED)
    }

    private fun flex(level: ServerLevel, pos: BlockPos, state: BlockState, next: Flex): Boolean =
        level.getBlockState(pos) === state && level.setBlock(pos, state.setValue(FLEX, next), UPDATE_CLIENTS)

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, old: BlockState, moving: Boolean) {
        // Also settle moving tips copied from a schematic. A resting spring never schedules a tick.
        val phase = state.getValue(FLEX)
        if (level is ServerLevel && phase != Flex.REST) level.scheduleTick(pos, this, phase.ticks)
    }

    override fun tick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        when (state.getValue(FLEX)) {
            Flex.REST -> return
            Flex.LOADED -> {
                if (state.isTip() && (DivingPlatform.chargingTip(level,pos) || PoolLane.onTip(level,pos)))
                    level.scheduleTick(pos, this, Flex.LOADED.ticks)
                else flex(level, pos, state, Flex.REST)
            }
            Flex.REBOUND -> flex(level, pos, state, Flex.SETTLING)
            Flex.SETTLING -> flex(level, pos, state, Flex.REST)
        }
    }

    // The stripe moves around a fixed stepping surface. No collision change pushes a player.
    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext) =
        (if (state.isTip()) TIP else BASE)[state.getValue(FACING)]

    companion object {
        private val CODEC = simpleCodec(::BrassSpringboardBlock)
        val FLEX = EnumProperty.create("flex", Flex::class.java)
        private val BASE = VoxelShaper.forHorizontal(box(1.0, .0, .0, 15.0, 8.0, 16.0), Direction.NORTH)
        private val TIP = VoxelShaper.forHorizontal(box(1.0, 5.0, .0, 15.0, 8.0, 16.0), Direction.NORTH)
    }
}
