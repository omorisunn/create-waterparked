package net.omori_sunny.create_waterparked.content.pool

import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState

internal class SpringboardItem(block: Block) : BlockItem(block, Properties()) {
    override fun placeBlock(context: BlockPlaceContext, state: BlockState): Boolean {
        // Don't let a stack replace the validated direction or spawn a free-standing tip.
        val override = context.itemInHand[DataComponents.BLOCK_STATE]
        if (override != null && override.apply(state) !== state) return false
        // As in BedItem, defer neighbor checks until setPlacedBy has added the second half.
        return context.level.setBlock(context.clickedPos, state,
            Block.UPDATE_CLIENTS or Block.UPDATE_IMMEDIATE or Block.UPDATE_KNOWN_SHAPE)
    }
}
