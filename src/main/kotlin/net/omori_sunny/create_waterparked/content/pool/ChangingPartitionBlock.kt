package net.omori_sunny.create_waterparked.content.pool

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING

/** Thin opaque panels meet the curtain at each jamb. A towel rail uses the same central fixing. */
internal class ChangingPartitionBlock(properties: Properties) : ConnectingPanelBlock(properties) {
    override fun codec() = CODEC

    override fun links(level: BlockGetter, side: Direction, pos: BlockPos, state: BlockState): Boolean =
        when (state.block) {
            is ChangingCurtainBlock -> state.getValue(FACING).axis != side.axis
            is BrassTowelRailBlock, is BrassRinseShowerBlock -> state.getValue(FACING) == side
            else -> super.links(level, side, pos, state)
        }

    companion object {
        private val CODEC = simpleCodec(::ChangingPartitionBlock)
    }
}
