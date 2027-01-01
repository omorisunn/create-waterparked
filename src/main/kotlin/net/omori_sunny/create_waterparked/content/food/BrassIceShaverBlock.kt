package net.omori_sunny.create_waterparked.content.food

import net.minecraft.core.BlockPos
import net.minecraft.util.StringRepresentable
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.neoforged.neoforge.common.util.FakePlayer
import net.omori_sunny.create_waterparked.content.kinetics.BrakedCrossShaftBlock
import net.omori_sunny.create_waterparked.content.registry.ModBlockEntities

internal enum class ShaverTray : StringRepresentable {
    EMPTY, LOADED, BERRY, GLOW, MELON;
    override fun getSerializedName() = name.lowercase()
}

internal class BrassIceShaverBlock(properties: Properties) :
    BrakedCrossShaftBlock<BrassIceShaverBlockEntity>(properties) {
    init {
        registerDefaultState(defaultBlockState().setValue(TRAY, ShaverTray.EMPTY))
    }

    override fun getBlockEntityClass() = BrassIceShaverBlockEntity::class.java
    override fun getBlockEntityType(): BlockEntityType<out BrassIceShaverBlockEntity> =
        ModBlockEntities.BRASS_ICE_SHAVER_BE

    // A schematic can copy the casing and its facing, never the tray or the power source.
    override fun filterStates(existing: BlockEntity?, requested: BlockState): BlockState =
        if (existing is BrassIceShaverBlockEntity && !existing.empty) existing.blockState
        else requested.setValue(TRAY, ShaverTray.EMPTY).setValue(POWERED, false)

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        super.createBlockStateDefinition(builder)
        builder.add(TRAY)
    }
    override fun getShape(state: BlockState, world: BlockGetter, pos: BlockPos, context: CollisionContext) = SHAPE

    private fun machine(level: Level, pos: BlockPos) = level.getBlockEntity(pos) as? BrassIceShaverBlockEntity
    override fun hasAnalogOutputSignal(state: BlockState) = true
    override fun getAnalogOutputSignal(state: BlockState, level: Level, pos: BlockPos) = machine(level, pos)?.signal ?: 0

    private fun canUse(player: Player?, level: Level, pos: BlockPos) = player != null && player.isAlive &&
        !player.isSpectator && player !is FakePlayer && player.level() === level && level.isLoaded(pos) &&
        player.canInteractWithBlock(pos, .0) && level.mayInteract(player, pos)

    override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos,
                           player: Player, hand: InteractionHand, hit: BlockHitResult): ItemInteractionResult {
        if (ingredient(stack) == null) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
        if (!canUse(player, level, pos) || !player.mayBuild()) return ItemInteractionResult.FAIL
        if (!level.isClientSide) machine(level, pos)?.supply(player, hand, stack)
        return ItemInteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos,
                                player: Player, hit: BlockHitResult): InteractionResult {
        if (!player.mainHandItem.isEmpty) return InteractionResult.PASS
        if (!canUse(player, level, pos)) return InteractionResult.FAIL
        if (!level.isClientSide) machine(level, pos)?.collect(player)
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun onWrenched(state: BlockState, context: UseOnContext): InteractionResult {
        val player = context.player ?: return InteractionResult.PASS
        if (!canUse(player, context.level, context.clickedPos) || !player.mayBuild()) return InteractionResult.FAIL
        return super.onWrenched(state, context)
    }

    override fun onSneakWrenched(state: BlockState, context: UseOnContext): InteractionResult {
        val player = context.player ?: return InteractionResult.PASS
        if (!canUse(player, context.level, context.clickedPos) || !player.mayBuild()) return InteractionResult.FAIL
        if (machine(context.level, context.clickedPos)?.empty != true) {
            return InteractionResult.sidedSuccess(context.level.isClientSide)
        }
        return super.onSneakWrenched(state, context)
    }

    companion object {
        val TRAY: EnumProperty<ShaverTray> = EnumProperty.create("tray", ShaverTray::class.java)
        private val SHAPE = Shapes.or(
            box(.0, .0, .0, 16.0, 2.0, 16.0),
            box(1.0, 2.0, 1.0, 15.0, 13.0, 15.0),
            box(3.0, 13.0, 3.0, 13.0, 16.0, 13.0)
        )
    }
}
