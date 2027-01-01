package net.omori_sunny.create_waterparked.content.parkwork

import net.minecraft.core.Direction
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.omori_sunny.create_waterparked.content.micro.MicroFace
import net.omori_sunny.create_waterparked.content.micro.direction
import net.omori_sunny.create_waterparked.content.micro.micro
import net.omori_sunny.create_waterparked.content.micro.nextNozzleFace

/** The base and the ring of outlets stay horizontal. Only the wrench changes the pitch. */
class FountainBlock(spec: WorkSpec, properties: Properties) : ParkworkBlock(spec,properties) {
    init { registerDefaultState(defaultBlockState().setValue(VERTICAL,false)) }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block,BlockState>) {
        super.createBlockStateDefinition(builder)
        builder.add(VERTICAL)
    }

    companion object {
        val VERTICAL = BooleanProperty.create("vertical")
        internal fun turn(state: BlockState): BlockState {
            val current = if (state.getValue(VERTICAL)) MicroFace.U else state.getValue(HORIZONTAL_FACING).micro
            val next = current.nextNozzleFace()
            return state.setValue(VERTICAL,next == MicroFace.U)
                .setValue(HORIZONTAL_FACING,if (next == MicroFace.U) Direction.NORTH else next.direction)
        }
    }
}

internal fun WorkSpec.jetsFor(state: BlockState, bearing: Int = 0) = when {
    kind == WorkKind.SWEEPER_JET -> SweeperJet.jets(size.span,bearing)
    kind == WorkKind.FOUNTAIN_NOZZLE && state.getValue(FountainBlock.VERTICAL) -> verticalJets
    else -> jets
}
