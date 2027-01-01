package net.omori_sunny.create_waterparked.content.pool

import com.simibubi.create.content.equipment.wrench.IWrenchable
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.BlockTags
import net.minecraft.util.RandomSource
import net.minecraft.util.StringRepresentable
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.DyeItem
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.component.BlockItemStateProperties
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.CrossCollisionBlock
import net.minecraft.world.level.block.FenceGateBlock
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.level.gameevent.GameEvent
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.neoforged.neoforge.common.util.FakePlayer
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.feedback.ParkFeedback

internal enum class QueueAlignment(private val key: String, private val axis: Direction.Axis?) : StringRepresentable {
    AUTO("auto", null), EAST_WEST("x", Direction.Axis.X), NORTH_SOUTH("z", Direction.Axis.Z);

    override fun getSerializedName() = key
    fun allows(side: Direction) = axis == null || side.axis == axis
    fun next() = entries[(ordinal + 1) % entries.size]
    fun rotated(turn: Rotation) = when {
        this == AUTO || turn == Rotation.NONE || turn == Rotation.CLOCKWISE_180 -> this
        this == EAST_WEST -> NORTH_SOUTH
        else -> EAST_WEST
    }
    fun label() = Component.translatable("block.create_waterparked.queue_post.$key")
}

/** Rope halves meet at the block boundary. No other block owns a loose end. */
internal class QueuePostBlock(properties: Properties) :
    CrossCollisionBlock(2f, 1.5f, 16f, 13f, 24f, properties), IWrenchable {
    override fun codec() = CODEC

    private val outlines = makeShapes(2.5f, 1.5f, 16f, 8f, 13f)

    init {
        registerDefaultState(defaultBlockState().setValue(NORTH, false).setValue(EAST, false)
            .setValue(SOUTH, false).setValue(WEST, false).setValue(WATERLOGGED, false)
            .setValue(ALIGNMENT, QueueAlignment.AUTO))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(NORTH, EAST, SOUTH, WEST, ALIGNMENT, WATERLOGGED)
    }

    override fun canSurvive(state: BlockState, level: LevelReader, pos: BlockPos) = level.supportsQueue(pos)

    private fun joins(state: BlockState, side: Direction, other: BlockState): Boolean = when (other.block) {
        is QueuePostBlock -> state.getValue(ALIGNMENT).allows(side) && other.getValue(ALIGNMENT).allows(side)
        is FenceGateBlock -> state.getValue(ALIGNMENT).allows(side) && FenceGateBlock.connectsToDirection(other, side)
        // A metal fence already extends a rigid rail towards us, even across a locked row.
        else -> other.`is`(BlockTags.FENCES) && !other.`is`(BlockTags.WOODEN_FENCES)
    }

    private fun linked(state: BlockState, level: Level, pos: BlockPos): BlockState {
        var result = state
        for ((side, property) in PROPERTY_BY_DIRECTION) {
            val neighbor = pos.relative(side)
            if (level.isLoaded(neighbor))
                result = result.setValue(property, joins(state, side, level.getBlockState(neighbor)))
        }
        return result
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        val level = context.level
        val pos = context.clickedPos
        if (!level.supportsQueue(pos)) return null
        val mode = context.itemInHand.get(DataComponents.BLOCK_STATE)?.get(ALIGNMENT) ?: QueueAlignment.AUTO
        val state = defaultBlockState().setValue(ALIGNMENT, mode)
            .setValue(WATERLOGGED, level.getFluidState(pos).type == Fluids.WATER)
        return linked(state, level, pos)
    }

    override fun updateShape(state: BlockState, side: Direction, neighbor: BlockState, level: LevelAccessor,
                             pos: BlockPos, neighborPos: BlockPos): BlockState {
        if (side == Direction.DOWN && !level.supportsQueue(pos)) return Blocks.AIR.defaultBlockState()
        if (state.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level))
        val property = PROPERTY_BY_DIRECTION[side] ?: return state
        return state.setValue(property, joins(state, side, neighbor))
    }

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, old: BlockState, moving: Boolean) {
        if (level !is ServerLevel) return
        if (!state.getValue(WATERLOGGED) && old.`is`(Blocks.WATER) && old.fluidState.isSource)
            level.setBlock(pos, state.setValue(WATERLOGGED, true), UPDATE_CLIENTS)
        // Templates can include clips which met a different fence before copying.
        if (!level.supportsQueue(pos) || linked(state, level, pos) !== state) level.scheduleTick(pos, this, 1)
    }

    override fun tick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        if (!level.supportsQueue(pos)) level.destroyBlock(pos, true)
        else {
            val actual = linked(state, level, pos)
            if (actual !== state) level.setBlockAndUpdate(pos, actual)
        }
    }

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext) =
        outlines[getAABBIndex(state)]

    override fun rotate(state: BlockState, rot: Rotation): BlockState =
        super.rotate(state, rot).setValue(ALIGNMENT, state.getValue(ALIGNMENT).rotated(rot))

    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction): BlockState =
        state.setValue(ALIGNMENT, state.getValue(ALIGNMENT).next())

    override fun updateAfterWrenched(state: BlockState, context: UseOnContext) =
        linked(state, context.level, context.clickedPos)

    override fun onWrenched(state: BlockState, context: UseOnContext): InteractionResult {
        val level = context.level
        val pos = context.clickedPos
        val player = context.player ?: return InteractionResult.PASS
        if (!player.mayBuild() || !level.mayInteract(player, pos)) return InteractionResult.FAIL
        val next = updateAfterWrenched(getRotatedBlockState(state, context.clickedFace), context)
        // Both post halves extend when the dial is turned, so test the span up to the next post.
        for ((side, link) in PROPERTY_BY_DIRECTION) {
            if (!next.getValue(link) || state.getValue(link)) continue
            val center = pos.center
            val line = AABB(center, center.relative(side, 1.0)).inflate(.10, .0, .10).move(.0, -.5, .0)
            if (level.hasQueueObstacle(line.expandTowards(.0, 1.5, .0))) {
                if (level is ServerLevel) ParkFeedback.error(player)
                return InteractionResult.FAIL
            }
        }
        return super<IWrenchable>.onWrenched(state, context)
    }

    override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player,
                           hand: InteractionHand, hit: BlockHitResult): ItemInteractionResult {
        val dye = (stack.item as? DyeItem)?.dyeColor ?: return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
        if (!player.mayBuild() || !level.mayInteract(player, pos) || player.isSpectator || player is FakePlayer ||
            !player.isAlive || player.getItemInHand(hand) !== stack || stack.isEmpty) return ItemInteractionResult.FAIL
        val target = ModBlocks.QUEUE_POSTS[dye]?.get()
        if (target != null && target !== this && level is ServerLevel && level.getBlockState(pos) === state &&
            level.setBlockAndUpdate(pos, target.withPropertiesOf(state))) {
            stack.consume(1, player)
            level.playSound(null, pos, SoundEvents.DYE_USE, SoundSource.BLOCKS, .8f, 1f)
            level.gameEvent(player, GameEvent.BLOCK_CHANGE, pos)
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun getCloneItemStack(state: BlockState, target: HitResult, level: LevelReader,
                                   pos: BlockPos, player: Player) = ItemStack(this).also { stack ->
        if (state.getValue(ALIGNMENT) != QueueAlignment.AUTO)
            stack.set(DataComponents.BLOCK_STATE, BlockItemStateProperties.EMPTY.with(ALIGNMENT, state))
    }

    override fun appendHoverText(stack: ItemStack, context: Item.TooltipContext, lines: MutableList<Component>, flag: TooltipFlag) {
        val mode = stack.get(DataComponents.BLOCK_STATE)?.get(ALIGNMENT) ?: return
        lines.add(mode.label().withStyle(ChatFormatting.GRAY))
    }

    companion object {
        private val CODEC = simpleCodec(::QueuePostBlock)
        val ALIGNMENT: EnumProperty<QueueAlignment> = EnumProperty.create("alignment", QueueAlignment::class.java)
    }
}
