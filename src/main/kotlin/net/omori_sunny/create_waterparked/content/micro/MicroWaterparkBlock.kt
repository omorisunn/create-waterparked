package net.omori_sunny.create_waterparked.content.micro

import com.mojang.serialization.MapCodec
import com.simibubi.create.api.schematic.requirement.SpecialBlockItemRequirement
import com.simibubi.create.content.equipment.wrench.IWrenchable
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.*
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.*
import net.minecraft.world.level.block.*
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.material.FluidState
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.omori_sunny.create_waterparked.game.water.micro.MicroWaterWorld
import net.omori_sunny.create_waterparked.game.water.micro.StackKey
import net.omori_sunny.create_waterparked.game.water.micro.stack
import net.omori_sunny.create_waterparked.content.pump.CreativePumpInteraction
import net.omori_sunny.create_waterparked.content.park.WaterImpact
import net.omori_sunny.create_waterparked.content.park.BeachBallItem
import net.omori_sunny.create_waterparked.content.parkwork.BallFeeder
import net.omori_sunny.create_waterparked.content.parkwork.PoloGoal
import net.omori_sunny.create_waterparked.content.parkwork.DivingPlatform
import net.omori_sunny.create_waterparked.content.parkwork.FixtureImpact
import net.omori_sunny.create_waterparked.content.parkwork.SurfPad
import net.omori_sunny.create_waterparked.content.parkwork.WaveMaker
import net.omori_sunny.create_waterparked.content.parkwork.WaterCannon
import net.omori_sunny.create_waterparked.content.parkwork.MooringJet
import net.neoforged.neoforge.fluids.FluidStack

class MicroWaterparkBlock(properties: Properties) : BaseEntityBlock(properties), IWrenchable,
    SpecialBlockItemRequirement, WaterImpact by FixtureImpact {
    init { registerDefaultState(stateDefinition.any().setValue(REVISION,false)) }
    override fun codec(): MapCodec<MicroWaterparkBlock> = CODEC
    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block,BlockState>) { builder.add(REVISION) }
    override fun newBlockEntity(pos: BlockPos, state: BlockState) = MicroWaterparkBlockEntity(pos,state)
    override fun getRenderShape(state: BlockState) = RenderShape.MODEL
    override fun getRequiredItems(state: BlockState, blockEntity: BlockEntity?) = MicroSchematic.cost(blockEntity)

    // Create calls this after loading the dry grid. The host has no BlockItem
    // of its own. Manual cell placement uses MicroEdit and publishes there.
    @Suppress("WRONG_NULLABILITY_FOR_JAVA_OVERRIDE") // Create's creative printer passes a null stack.
    override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack?) {
        if (level !is ServerLevel) return
        val be = host(level, pos)?.takeUnless { it.readOnly } ?: return
        if (be.grid.occupied == 0) level.removeBlock(pos, false) else be.publishStructureChange()
    }
    private fun host(level: BlockGetter,pos: BlockPos) = level.getBlockEntity(pos) as? MicroWaterparkBlockEntity
    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext) = host(level,pos)?.shape() ?: Shapes.empty()
    override fun getCollisionShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext) =
        host(level,pos)?.collisionShape() ?: Shapes.empty()
    override fun getOcclusionShape(state: BlockState, level: BlockGetter, pos: BlockPos) = Shapes.empty()
    override fun entityInside(state: BlockState, level: Level, pos: BlockPos, entity: Entity) =
        PoloGoal.touch(level,pos,state,entity)

    override fun stepOn(level: Level, pos: BlockPos, state: BlockState, entity: Entity) {
        if (level is ServerLevel) host(level,pos)?.let { SurfPad.step(level,it,entity) }
        super.stepOn(level,pos,state,entity)
    }
    override fun isSignalSource(state: BlockState) = true
    override fun getSignal(state: BlockState, level: BlockGetter, pos: BlockPos, d: Direction) = host(level,pos)?.signal() ?: 0
    override fun hasAnalogOutputSignal(state: BlockState) = true
    override fun getAnalogOutputSignal(state: BlockState, level: Level, pos: BlockPos) = host(level,pos)?.analog() ?: 0
    override fun neighborChanged(state: BlockState, level: Level, pos: BlockPos, from: Block, neighbour: BlockPos, moving: Boolean) {
        if (level is ServerLevel) MicroWaterWorld.wake(level,pos)
    }
    override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player,
                           hand: InteractionHand, hit: BlockHitResult): ItemInteractionResult {
        val be = host(level,pos)
        if (be != null && stack.item !is MicroPartItem) {
            val slot = MicroEdit.selected(hit,be)
            val c = slot?.let { be.grid[it] }
            if (c?.part == MicroPartDef.BALL_SPOUT && stack.item is BeachBallItem)
                return BallFeeder.load(level,pos,player,hand,stack,hit,slot)
            if ((c?.part == MicroPartDef.WATER_CANNON ||
                    c?.part == MicroPartDef.MOORING_JET) &&
                hand == InteractionHand.MAIN_HAND && DivingPlatform.freeHand(player))
                return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
            if (c != null && c.part == MicroPartDef.CREATIVE_PUMP) {
                val version = be.revision
                val target = object : CreativePumpInteraction.Target {
                    override val pos = be.blockPos
                    override fun stillValid(): Boolean {
                        if (be.isRemoved || be.readOnly || be.revision != version || be.grid[slot] !== c ||
                            level.getBlockEntity(pos) !== be || !player.mayUseItemAt(pos,hit.direction,stack)) return false
                        if (level.isClientSide) return true
                        val actual = player.pick(player.blockInteractionRange(),1f,false) as? BlockHitResult ?: return false
                        return actual.type == HitResult.Type.BLOCK && MicroEdit.selected(actual,be) == slot
                    }
                    override fun sampleCopy() = c.selected.stack(1)
                    override fun select(copy: FluidStack) {
                        val key = StackKey.of(copy)
                        if (key == c.selected) return
                        c.selected = key; be.structureChanged()
                    }
                }
                CreativePumpInteraction.use(level,player,hand,target)?.let { return it }
            }
        }
        return if (stack.isEmpty && player.offhandItem.item !is MicroPartItem)
            ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION else ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION
    }
    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
        val be = host(level,pos)
        if (be != null) {
            val slot = MicroEdit.selected(hit,be)
            if (slot != null && be.grid[slot]?.wave != null) return WaveMaker.use(level,pos,player,hit,be,slot)
            if (slot != null && be.grid[slot]?.part == MicroPartDef.MOORING_JET)
                return MooringJet.use(level,pos,player,hit,be,slot)
            if (slot != null && be.grid[slot]?.part == MicroPartDef.WATER_CANNON)
                return WaterCannon.use(level,pos,player,hit,be,slot)
            if (slot != null && be.grid[slot]?.part == MicroPartDef.DIVING_PLATFORM) return InteractionResult.PASS
        }
        return if (player.mainHandItem.isEmpty) MicroEdit.tryEdit(player,hit,ItemStack.EMPTY,false,false) else InteractionResult.PASS
    }
    private fun wrench(ctx: UseOnContext, remove: Boolean): InteractionResult {
        val p = ctx.player ?: return InteractionResult.FAIL
        if (p.getItemInHand(ctx.hand) !== ctx.itemInHand) return InteractionResult.FAIL
        val hit = BlockHitResult(ctx.clickLocation,ctx.clickedFace,ctx.clickedPos,ctx.isInside)
        return MicroEdit.tryEdit(p,hit,ctx.itemInHand,true,remove)
    }
    override fun onWrenched(state: BlockState, context: UseOnContext) = wrench(context,false)
    override fun onSneakWrenched(state: BlockState, context: UseOnContext) = wrench(context,true)
    override fun onDestroyedByPlayer(state: BlockState, level: Level, pos: BlockPos, player: Player, willHarvest: Boolean, fluid: FluidState): Boolean {
        if (level !is ServerLevel) return false
        val be = host(level,pos) ?: return false
        val removed = MicroEdit.breakTarget(level,be,player)
        if (!removed) level.chunkSource.blockChanged(pos)
        return removed
    }
    override fun getCloneItemStack(state: BlockState, hit: HitResult, level: LevelReader, pos: BlockPos, player: Player): ItemStack {
        val be = host(level,pos) ?: return ItemStack.EMPTY
        val index = MicroEdit.selected(hit as? BlockHitResult ?: return ItemStack.EMPTY,be) ?: return ItemStack.EMPTY
        return ItemStack(MicroRegistry.itemsByPart.getValue(be.grid[index]?.part ?: return ItemStack.EMPTY).get())
    }
    override fun onRemove(state: BlockState, level: Level, pos: BlockPos, replacement: BlockState, moving: Boolean) {
        if (replacement.block !== this && level is ServerLevel && !level.restoringBlockSnapshots) {
            val be = host(level,pos)
            if (be != null && !be.readOnly) {
                val contents = be.grid
                be.clearSilently()
                contents.each { _,c ->
                    MicroWaterWorld.spill(level,c.water)
                    if (!moving && level.gameRules.getBoolean(GameRules.RULE_DOBLOCKDROPS))
                        popResource(level,pos,ItemStack(MicroRegistry.itemsByPart.getValue(c.part).get()))
                }
            }
        }
        super.onRemove(state,level,pos,replacement,moving)
    }
    companion object {
        val REVISION: BooleanProperty = BooleanProperty.create("revision_bit")
        private val CODEC = simpleCodec(::MicroWaterparkBlock)
    }
}
