package net.omori_sunny.create_waterparked.content.pump

import com.simibubi.create.content.decoration.bracket.BracketedBlockEntityBehaviour
import com.simibubi.create.content.equipment.wrench.IWrenchable
import com.simibubi.create.content.fluids.FluidPropagator
import com.simibubi.create.content.fluids.pipes.FluidPipeBlock
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.*
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.*
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.BlockHitResult
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction
import net.omori_sunny.create_waterparked.content.parkwork.WorkPart

internal object CreativePumpOrientation {
    fun placementFacing(clickedFace: Direction, nearestLookingDirection: Direction, targetAcceptsFluid: Boolean): Direction =
        if (targetAcceptsFluid) clickedFace.opposite else nearestLookingDirection.opposite

    fun wrenchRotate(facing: Direction, targetedFace: Direction): Direction =
        if (facing.axis == targetedFace.axis) facing else facing.getClockWise(targetedFace.axis)

    enum class Probe { WATER, LAVA, STORED }

    // Fill is handler-wide. A full tank can still accept its fluid once space becomes available.
    inline fun acceptsFluid(tanks: Int, capacity: (Int) -> Int, canFillProbe: () -> Int,
                            validProbe: (Int,Probe) -> Boolean): Boolean {
        var simulated = false
        for (tank in 0 until tanks) {
            if (capacity(tank) <= 0) continue
            if (!simulated && canFillProbe() > 0) return true
            simulated = true
            if (Probe.entries.any { validProbe(tank,it) }) return true
        }
        return false
    }

    fun handlerAcceptsFluid(handler: IFluidHandler): Boolean = acceptsFluid(
        handler.tanks, handler::getTankCapacity, { handler.fill(FluidStack(Fluids.WATER,1),FluidAction.SIMULATE) }
    ) { tank,probe ->
        when (probe) {
            Probe.WATER -> handler.isFluidValid(tank,FluidStack(Fluids.WATER,1))
            Probe.LAVA -> handler.isFluidValid(tank,FluidStack(Fluids.LAVA,1))
            Probe.STORED -> {
                val stored = handler.getFluidInTank(tank)
                !stored.isEmpty && handler.isFluidValid(tank,stored.copyWithAmount(1))
            }
        }
    }
}

class CreativePumpBlock(properties: Properties): BaseEntityBlock(properties), IWrenchable {
    init { registerDefaultState(stateDefinition.any().setValue(FACING,Direction.NORTH)) }
    override fun codec() = CODEC
    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block,BlockState>) { builder.add(FACING) }
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState {
        val clickedFace = context.clickedFace
        val targetAcceptsFluid = if (context.replacingClickedOnBlock()) false else {
            val level = context.level
            val targetPos = context.clickedPos.relative(clickedFace.opposite)
            canAcceptFluid(level,targetPos,level.getBlockState(targetPos),clickedFace)
        }
        return defaultBlockState().setValue(FACING,
            CreativePumpOrientation.placementFacing(clickedFace,context.nearestLookingDirection,targetAcceptsFluid))
    }

    private fun canAcceptFluid(level: Level, targetPos: BlockPos, state: BlockState, clickedFace: Direction): Boolean {
        // A normal pipe can grow a new branch on placement, unless a bracket locks its axis.
        if (FluidPipeBlock.isPipe(state)) {
            val bracket = BlockEntityBehaviour.get(level,targetPos,BracketedBlockEntityBehaviour.TYPE)
            return bracket?.isBracketPresent != true || FluidPropagator.getStraightPipeAxis(state) == clickedFace.axis
        }
        if (FluidPropagator.getPipe(level,targetPos)?.canHaveFlowToward(state,clickedFace) == true) return true

        // A client may know the spillway's shape before it has the root tank.
        val block = state.block
        if (block is WorkPart && block.isSpillway && state.hasProperty(BlockStateProperties.HORIZONTAL_FACING))
            return clickedFace != state.getValue(BlockStateProperties.HORIZONTAL_FACING)

        val handler = level.getCapability(Capabilities.FluidHandler.BLOCK,targetPos,clickedFace) ?: return false
        return CreativePumpOrientation.handlerAcceptsFluid(handler)
    }

    override fun newBlockEntity(pos: BlockPos,state: BlockState) = CreativePumpBlockEntity(pos,state)
    override fun getRenderShape(state: BlockState) = RenderShape.MODEL
    override fun rotate(state: BlockState, rotation: Rotation) = state.setValue(FACING,rotation.rotate(state.getValue(FACING)))
    override fun mirror(state: BlockState, mirror: Mirror) = state.setValue(FACING,mirror.mirror(state.getValue(FACING)))
    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction) =
        state.setValue(FACING,CreativePumpOrientation.wrenchRotate(state.getValue(FACING),targetedFace))

    override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player,
                           hand: InteractionHand, hit: BlockHitResult): ItemInteractionResult {
        val be = level.getBlockEntity(pos) as? CreativePumpBlockEntity
        if (be != null && !stack.isEmpty) CreativePumpInteraction.use(level,player,hand,be.target())?.let { return it }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
    }
    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
        val be = level.getBlockEntity(pos) as? CreativePumpBlockEntity ?: return InteractionResult.PASS
        if (!player.mainHandItem.isEmpty) return InteractionResult.PASS
        return CreativePumpInteraction.use(level,player,InteractionHand.MAIN_HAND,be.target())?.result() ?: InteractionResult.PASS
    }
    companion object {
        val FACING = BlockStateProperties.FACING
        private val CODEC = simpleCodec(::CreativePumpBlock)
    }
}
