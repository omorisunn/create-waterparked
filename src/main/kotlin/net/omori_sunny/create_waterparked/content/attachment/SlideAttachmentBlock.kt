package net.omori_sunny.create_waterparked.content.attachment

import net.omori_sunny.create_waterparked.feedback.ParkFeedback
import com.simibubi.create.content.kinetics.base.RotatedPillarKineticBlock
import com.simibubi.create.foundation.block.IBE
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import net.omori_sunny.create_waterparked.content.attachment.station.Instrument
import net.omori_sunny.create_waterparked.content.attachment.refill.RefillSize
import net.omori_sunny.create_waterparked.content.attachment.portal.SlidePortal
import net.omori_sunny.create_waterparked.content.attachment.station.RideStation

// what rotation means is up to the attachment type
open class SlideAttachmentBlock(
    properties: Properties,
    private val typeRef: () -> SlideAttachmentType
) : RotatedPillarKineticBlock(properties), IBE<SlideAttachmentBlockEntity> {

    init {
        // The first value of a BooleanProperty can be true. Placing an unbound hub
        // must never emit a one-tick pulse into the machinery beside it.
        registerDefaultState(defaultBlockState().setValue(POWERED, false))
    }

    fun type(): SlideAttachmentType = typeRef()

    internal val instrument: Instrument? by lazy {
        val id = type().id
        if (id.namespace == net.omori_sunny.create_waterparked.CreateWaterparked.ID) Instrument.byId(id.path) else null
    }

    override fun getBlockEntityClass(): Class<SlideAttachmentBlockEntity> =
        SlideAttachmentBlockEntity::class.java

    override fun getBlockEntityType(): BlockEntityType<SlideAttachmentBlockEntity> =
        @Suppress("UNCHECKED_CAST")
        type().blockEntityType.get() as BlockEntityType<SlideAttachmentBlockEntity>

    override fun hasShaftTowards(
        world: net.minecraft.world.level.LevelReader,
        pos: BlockPos,
        state: BlockState,
        face: Direction
    ): Boolean = face.axis == state.getValue(AXIS)

    override fun getRotationAxis(state: BlockState): Direction.Axis = state.getValue(AXIS)

    override fun useItemOn(
        stack: ItemStack,
        state: BlockState,
        level: Level,
        pos: BlockPos,
        player: Player,
        hand: net.minecraft.world.InteractionHand,
        hitResult: BlockHitResult
    ): ItemInteractionResult {
        val be = level.getBlockEntity(pos) as? SlideAttachmentBlockEntity
            ?: return super.useItemOn(stack, state, level, pos, player, hand, hitResult)
        if (player.isSpectator || !player.mayBuild() || !level.mayInteract(player, pos)) return ItemInteractionResult.FAIL
        val port = be.getBehaviour(net.omori_sunny.create_waterparked.content.attachment.logistics.PortInventory.TYPE)
        if (port != null && !player.isShiftKeyDown) {
            val panel = net.omori_sunny.create_waterparked.content.attachment.logistics.SlideLogistics.panel(state)
            if (hitResult.direction == panel) return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION
            if (com.simibubi.create.AllItems.WRENCH.isIn(stack) && !port.input && hitResult.direction == panel.opposite) {
                if (!level.isClientSide) port.cycle()
                return ItemInteractionResult.SUCCESS
            }
            if (stack.isEmpty || (port.input && (hitResult.direction == Direction.UP || hitResult.direction == panel.opposite) &&
                    !com.simibubi.create.AllItems.WRENCH.isIn(stack))) {
                if (!level.isClientSide) {
                    if (stack.isEmpty) port.take(player) else {
                        val rest = port.receive(stack, false) ?: run {
                            ParkFeedback.error(player)
                            return ItemInteractionResult.FAIL
                        }
                        if (rest.count == stack.count) ParkFeedback.error(player)
                        if (!player.isCreative) stack.shrink(stack.count - rest.count)
                    }
                }
                return ItemInteractionResult.SUCCESS
            }
        }
        if (!player.isShiftKeyDown && !isPlaceableInsteadOfSkin(stack)) {
            if (level.isClientSide) return ItemInteractionResult.SUCCESS
            val blockItem = stack.item as BlockItem
            val material = blockItem.block.defaultBlockState()
            if (material == be.attachmentMaterial) return ItemInteractionResult.SUCCESS
            val old = be.setAttachmentMaterial(material, if (player.isCreative) ItemStack.EMPTY else stack.copyWithCount(1))
            if (!player.isCreative) stack.shrink(1)
            if (!old.isEmpty) player.inventory.placeItemBackInInventory(old)
            level.playSound(
                null, pos,
                material.soundType.placeSound, net.minecraft.sounds.SoundSource.BLOCKS,
                1.0f, 1.0f
            )
            return ItemInteractionResult.SUCCESS
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hitResult)
    }

    private fun isPlaceableInsteadOfSkin(stack: ItemStack): Boolean {
        val blockItem = stack.item as? BlockItem ?: return true
        if (blockItem is SlideAttachmentBlockItem || blockItem.block.defaultBlockState().hasBlockEntity()) return true
        if (isKineticItem(stack)) return true
        if (com.simibubi.create.AllBlocks.DISPLAY_LINK.isIn(stack)) return true
        val shape = blockItem.block.defaultBlockState()
            .getShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO)
        return !net.minecraft.world.level.block.Block.isShapeFullBlock(shape)
    }

    private fun isKineticItem(stack: ItemStack): Boolean =
        com.simibubi.create.AllBlocks.SHAFT.isIn(stack) ||
            com.simibubi.create.AllBlocks.COGWHEEL.isIn(stack) ||
            com.simibubi.create.AllBlocks.LARGE_COGWHEEL.isIn(stack) ||
            com.simibubi.create.AllBlocks.POWERED_SHAFT.isIn(stack)

    override fun useWithoutItem(
        state: BlockState,
        level: Level,
        pos: BlockPos,
        player: Player,
        hitResult: BlockHitResult
    ): InteractionResult {
        val be = level.getBlockEntity(pos) as? SlideAttachmentBlockEntity ?: return InteractionResult.PASS
        if (player.mainHandItem.isEmpty && player.offhandItem.isEmpty) {
            val attachment = be.attachment()
            if (attachment !is RideStation && attachment !is SlidePortal) return InteractionResult.PASS
            if (player.isSpectator || !player.isAlive || !player.mayBuild() || !level.mayInteract(player, pos))
                return InteractionResult.FAIL
            if (level is net.minecraft.server.level.ServerLevel) when (attachment) {
                is SlidePortal -> attachment.adjust(level,be,player)
                is RideStation -> attachment.adjust(level,be,player)
            }
            return InteractionResult.sidedSuccess(level.isClientSide)
        }
        if (player.isShiftKeyDown || !be.hasCustomMaterial() || !com.simibubi.create.AllItems.WRENCH.isIn(player.mainHandItem)) return InteractionResult.PASS
        if (level.isClientSide) return InteractionResult.SUCCESS
        val returned = be.resetAttachmentMaterial()
        if (!returned.isEmpty) {
            player.inventory.placeItemBackInInventory(returned)
        }
        return InteractionResult.SUCCESS
    }

    override fun getRenderShape(state: BlockState): RenderShape = RenderShape.MODEL

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        super.createBlockStateDefinition(builder)
        builder.add(POWERED)
    }

    override fun isSignalSource(state: BlockState): Boolean = true

    override fun hasAnalogOutputSignal(state: BlockState) =
        instrument != null && instrument != Instrument.BELL || RefillSize.byId(type().id.path) != null

    override fun getAnalogOutputSignal(state: BlockState, level: Level, pos: BlockPos): Int {
        val host = level.getBlockEntity(pos) as? SlideAttachmentBlockEntity ?: return 0
        return (host.attachment() as? RideStation)?.comparator ?: 0
    }

    override fun getSignal(state: BlockState, level: BlockGetter, pos: BlockPos, direction: Direction): Int =
        if (state.getValue(POWERED)) 15 else 0

    // pick and outline use the hub shape while collisions stay a full block
    override fun getShape(
        state: BlockState,
        level: BlockGetter,
        pos: BlockPos,
        context: CollisionContext
    ): VoxelShape = HUB_SHAPE

    override fun getCollisionShape(
        state: BlockState,
        level: BlockGetter,
        pos: BlockPos,
        context: CollisionContext
    ): VoxelShape = Shapes.block()

    companion object {
        const val HUB_MIN_VOXEL = 3.0
        const val HUB_MAX_VOXEL = 13.0

        val POWERED = BlockStateProperties.POWERED

        private val HUB_SHAPE: VoxelShape = Block.box(
            HUB_MIN_VOXEL, HUB_MIN_VOXEL, HUB_MIN_VOXEL,
            HUB_MAX_VOXEL, HUB_MAX_VOXEL, HUB_MAX_VOXEL
        )
    }
}
