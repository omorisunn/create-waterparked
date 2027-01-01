package net.omori_sunny.create_waterparked.content.pool

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.RandomSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.DyeItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.AttachFace
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.level.gameevent.GameEvent
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import net.neoforged.neoforge.common.util.FakePlayer

internal class BrassDirectoryBoardBlock(properties: Properties) : MountedPoolSignBlock(properties), EntityBlock {
    override fun codec() = CODEC

    init {
        registerDefaultState(defaultBlockState().setValue(FACE, AttachFace.FLOOR).setValue(FACING, Direction.NORTH)
            .setValue(DESTINATION, ParkDestination.POOL).setValue(ARROW, DirectoryArrow.UP).setValue(WATERLOGGED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACE, FACING, DESTINATION, ARROW, WATERLOGGED)
    }

    override fun newBlockEntity(pos: BlockPos, state: BlockState) = BrassDirectoryBoardEntity(pos, state)

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, oldState: BlockState, moving: Boolean) {
        if (level !is ServerLevel || oldState.`is`(this)) return
        // Create clears WATERLOGGED before placement. Keep an existing destination source.
        if (!state.getValue(WATERLOGGED) && oldState.`is`(Blocks.WATER) && oldState.fluidState.isSource)
            level.setBlock(pos, state.setValue(WATERLOGGED, true), UPDATE_CLIENTS)
        if (!state.canSurvive(level, pos)) level.scheduleTick(pos, this, 1)
    }

    override fun tick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        if (!state.canSurvive(level, pos)) level.destroyBlock(pos, true)
    }

    override fun getCloneItemStack(state: BlockState, target: HitResult, level: LevelReader,
                                   pos: BlockPos, player: Player) = ItemStack(this).also { stack ->
        val board = level.getBlockEntity(pos) as? BrassDirectoryBoardEntity
        if (board != null && board.enamel != DirectoryEnamel.DEFAULT)
            stack.set(DataComponents.BASE_COLOR, board.enamel)
    }

    override fun mirror(state: BlockState, mirror: Mirror): BlockState =
        if (mirror == Mirror.NONE) state
        else super.mirror(state, mirror).setValue(ARROW, state.getValue(ARROW).reflected())

    override fun onWrenched(state: BlockState, context: UseOnContext): InteractionResult {
        if (state.getValue(FACE) == AttachFace.WALL) return InteractionResult.PASS
        val turned = getRotatedBlockState(state, context.clickedFace)
        if (!context.level.isUnobstructed(turned, context.clickedPos, CollisionContext.empty()))
            return InteractionResult.FAIL
        return super.onWrenched(state, context)
    }

    private fun permitted(level: Level, pos: BlockPos, player: Player) = player !is FakePlayer &&
        player.isAlive && !player.isSpectator && player.mayBuild() && level.mayInteract(player, pos)

    override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player,
                           hand: InteractionHand, hit: BlockHitResult): ItemInteractionResult {
        val dye = (stack.item as? DyeItem)?.dyeColor ?: return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
        if (stack.isEmpty || player.getItemInHand(hand) !== stack || !permitted(level, pos, player))
            return ItemInteractionResult.FAIL
        if (level is ServerLevel) {
            val board = level.getBlockEntity(pos) as? BrassDirectoryBoardEntity ?: return ItemInteractionResult.FAIL
            if (board.paint(dye)) {
                stack.consume(1, player)
                level.playSound(null, pos, SoundEvents.DYE_USE, SoundSource.BLOCKS, .8f, 1f)
                level.gameEvent(player, GameEvent.BLOCK_CHANGE, pos)
            }
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player,
                                hit: BlockHitResult): InteractionResult {
        if (!player.isAlive || player.isSpectator || !player.mainHandItem.isEmpty || !player.offhandItem.isEmpty)
            return InteractionResult.PASS
        if (player.isShiftKeyDown && !permitted(level, pos, player)) return InteractionResult.PASS
        if (level is ServerLevel && level.getBlockState(pos) === state) {
            val back = seesBack(state, pos, player)
            var destination = state.getValue(DESTINATION)
            var arrow = state.getValue(ARROW).visible(back)
            if (player.isShiftKeyDown) {
                val offset = hit.location.subtract(pos.center)
                if (DirectoryArrow.hitArrow(state.getValue(FACING), back, offset.x, offset.z))
                    arrow = arrow.next()
                else destination = destination.next()
                val next = state.setValue(DESTINATION, destination).setValue(ARROW, arrow.visible(back))
                if (!level.setBlockAndUpdate(pos, next)) return InteractionResult.FAIL
                level.playSound(null, pos, SoundEvents.ITEM_FRAME_ROTATE_ITEM, SoundSource.BLOCKS, .5f, 1.2f)
                level.gameEvent(player, GameEvent.BLOCK_CHANGE, pos)
            } else player.displayClientMessage(destination.describe(arrow), true)
        }
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape {
        val facing = state.getValue(FACING)
        val eastWest = facing.axis == Direction.Axis.X
        return when (state.getValue(FACE)) {
            AttachFace.FLOOR -> if (eastWest) FLOOR_X else FLOOR_Z
            AttachFace.CEILING -> if (eastWest) HANGING_X else HANGING_Z
            AttachFace.WALL -> WALL.getValue(facing)
        }
    }

    companion object {
        private val CODEC = simpleCodec(::BrassDirectoryBoardBlock)
        val DESTINATION: EnumProperty<ParkDestination> = EnumProperty.create("destination", ParkDestination::class.java)
        val ARROW: EnumProperty<DirectoryArrow> = EnumProperty.create("arrow", DirectoryArrow::class.java)
        private val BOARD_X = box(6.5, 2.0, .0, 9.5, 14.0, 16.0)
        private val BOARD_Z = box(.0, 2.0, 6.5, 16.0, 14.0, 9.5)
        private val FOOT = box(5.0, .0, 5.0, 11.0, 2.0, 11.0)
        private val FLOOR_X = Shapes.or(BOARD_X, FOOT)
        private val FLOOR_Z = Shapes.or(BOARD_Z, FOOT)
        private val HANGING_X = Shapes.or(BOARD_X, box(6.0, 14.0, 5.0, 10.0, 16.0, 11.0))
        private val HANGING_Z = Shapes.or(BOARD_Z, box(5.0, 14.0, 6.0, 11.0, 16.0, 10.0))
        private val WALL = mapOf(
            Direction.NORTH to box(.0, 2.0, 12.5, 16.0, 14.0, 16.0),
            Direction.EAST to box(.0, 2.0, .0, 3.5, 14.0, 16.0),
            Direction.SOUTH to box(.0, 2.0, .0, 16.0, 14.0, 3.5),
            Direction.WEST to box(12.5, 2.0, .0, 16.0, 14.0, 16.0)
        )
    }
}
