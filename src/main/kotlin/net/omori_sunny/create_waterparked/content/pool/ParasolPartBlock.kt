package net.omori_sunny.create_waterparked.content.pool

import com.simibubi.create.api.schematic.requirement.SpecialBlockItemRequirement
import com.simibubi.create.content.equipment.wrench.IWrenchable
import com.simibubi.create.content.schematics.requirement.ItemRequirement
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.RandomSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.omori_sunny.create_waterparked.content.pool.ParasolLayout.MODE
import net.omori_sunny.create_waterparked.content.pool.ParasolLayout.PIECE
import net.omori_sunny.create_waterparked.content.pool.ParasolLayout.TRIM
import net.omori_sunny.create_waterparked.content.registry.ModBlocks

/** Internal mast and fabric cells. Only the stand can own or return gear. */
internal class ParasolPartBlock(properties: Properties) :
    Block(properties), IWrenchable, SpecialBlockItemRequirement {
    override fun codec() = CODEC

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(PIECE, TRIM)
    }

    override fun getRequiredItems(state: BlockState, blockEntity: BlockEntity?): ItemRequirement = ItemRequirement.INVALID

    override fun getCloneItemStack(state: BlockState, target: HitResult, level: LevelReader, pos: BlockPos, player: Player) =
        ItemStack(ModBlocks.BRASS_PARASOL_STAND.get())

    private fun owner(level: Level, pos: BlockPos, state: BlockState): BlockPos? {
        val part = state.getValue(PIECE)
        val root = part.root(pos)
        if (!level.isLoaded(root)) return null
        val parent = level.getBlockState(root)
        if (parent.block !is BrassParasolStandBlock || part.inMode(parent.getValue(MODE)) != part) return null
        return root
    }

    override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player,
                           hand: InteractionHand, hit: BlockHitResult): ItemInteractionResult {
        val root = owner(level, pos, state) ?: return ItemInteractionResult.FAIL
        if (!level.mayInteract(player, pos)) return ItemInteractionResult.FAIL
        return ModBlocks.BRASS_PARASOL_STAND.get().applyHeld(stack, level.getBlockState(root), level, root, player, hand)
    }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player,
                                hit: BlockHitResult): InteractionResult {
        val root = owner(level, pos, state) ?: return InteractionResult.FAIL
        if (!level.mayInteract(player, pos)) return InteractionResult.FAIL
        return ModBlocks.BRASS_PARASOL_STAND.get().control(level.getBlockState(root), level, root, player)
    }

    override fun onWrenched(state: BlockState, context: UseOnContext) = InteractionResult.PASS
    override fun onSneakWrenched(state: BlockState, context: UseOnContext) = InteractionResult.FAIL

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, old: BlockState, moving: Boolean) {
        if (level is ServerLevel && ParasolLayout.piece(old) != state.getValue(PIECE))
            level.scheduleTick(pos, this, 2)
    }

    override fun tick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        val root = state.getValue(PIECE).root(pos)
        if (level.isLoaded(root) && owner(level, pos, state) == null) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), ParasolLayout.FLAGS)
            return
        }
        // A removed stand cannot update fabric in an absent chunk. Only those edge pieces
        // need a persistent delayed check. The normal ten-cell assembly goes idle after placement.
        if (root.x shr 4 != pos.x shr 4 || root.z shr 4 != pos.z shr 4)
            level.scheduleTick(pos, this, 100 + random.nextInt(20))
    }

    override fun onRemove(state: BlockState, level: Level, pos: BlockPos, replacement: BlockState, moving: Boolean) {
        if (level is ServerLevel && !replacement.`is`(this)) {
            val root = owner(level, pos, state)
            if (root != null) level.scheduleTick(root, ModBlocks.BRASS_PARASOL_STAND.get(), 1)
        }
        super.onRemove(state, level, pos, replacement, moving)
    }

    private fun transform(state: BlockState, change: (Int, Int) -> BlockPos): BlockState {
        val piece = state.getValue(PIECE)
        if (!piece.outer) return state
        val offset = change(piece.dx, piece.dz)
        return state.setValue(PIECE, ParasolPiece.entries.first { it.dx == offset.x && it.dz == offset.z })
    }

    override fun rotate(state: BlockState, rotation: Rotation) =
        transform(state) { x, z -> BlockPos(x, 0, z).rotate(rotation) }

    override fun mirror(state: BlockState, mirror: Mirror) = transform(state) { x, z ->
        BlockPos(if (mirror == Mirror.FRONT_BACK) -x else x, 0, if (mirror == Mirror.LEFT_RIGHT) -z else z)
    }

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext) =
        when (state.getValue(PIECE)) {
            ParasolPiece.POST -> MAST
            ParasolPiece.BUNDLE -> CLOSED
            ParasolPiece.CROWN -> HUB
            else -> PANEL
        }

    override fun getCollisionShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext) =
        if (state.getValue(PIECE) == ParasolPiece.POST) MAST else Shapes.empty()

    override fun propagatesSkylightDown(state: BlockState, level: BlockGetter, pos: BlockPos) =
        state.getValue(PIECE) == ParasolPiece.POST || state.getValue(PIECE) == ParasolPiece.BUNDLE

    override fun getLightBlock(state: BlockState, level: BlockGetter, pos: BlockPos) =
        if (propagatesSkylightDown(state, level, pos)) 0 else 5

    companion object {
        private val CODEC = simpleCodec(::ParasolPartBlock)
        private val MAST = box(6.5, .0, 6.5, 9.5, 16.0, 9.5)
        private val CLOSED = box(4.0, .0, 4.0, 12.0, 16.0, 12.0)
        private val HUB = Shapes.or(box(.0, 8.0, .0, 16.0, 14.0, 16.0), MAST)
        private val PANEL = box(.0, 1.0, .0, 16.0, 11.0, 16.0)
    }
}
