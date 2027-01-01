package net.omori_sunny.create_waterparked.client.render

import com.simibubi.create.AllBlocks
import com.simibubi.create.foundation.model.BakedModelWrapperWithData
import net.minecraft.client.resources.model.BakedModel
import net.minecraft.core.BlockPos
import net.minecraft.world.level.BlockAndTintGetter
import net.minecraft.world.level.block.state.BlockState
import net.neoforged.neoforge.client.model.data.ModelData

/**
 * Create's connected textures query the current block and its neighbours as
 * well as the state passed to getModelData. A ghost occupies an air/fake track
 * cell. Expose the wall only during the model query, never to the light engine,
 * world collision, or a cache which could retain this level.
 */
private class GhostModelView(
    private val world: BlockAndTintGetter,
    private val focus: BlockPos,
    private val state: BlockState,
    private val wall: Map<BlockPos, BlockState>
) : BlockAndTintGetter by world {
    override fun getBlockState(pos: BlockPos): BlockState {
        if (pos == focus) return state
        val actual = world.getBlockState(pos)
        val material = wall[pos] ?: return actual
        return if (actual.canBeReplaced() || AllBlocks.FAKE_TRACK.has(actual)) material else actual
    }
}

internal fun BakedModel.ghostData(
    world: BlockAndTintGetter, pos: BlockPos, state: BlockState, wall: Map<BlockPos, BlockState>
): ModelData {
    val view = if (this is BakedModelWrapperWithData) GhostModelView(world, pos, state, wall) else world
    return getModelData(view, pos, state, ModelData.EMPTY)
}
