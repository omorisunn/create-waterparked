package net.omori_sunny.create_waterparked.content.gallery

import com.simibubi.create.api.schematic.state.SchematicStateFilter
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.omori_sunny.create_waterparked.content.court.ScoreCabinetBlock

/** The same points drive the painted position, comparator and final signal. */
internal class BrassDuckRaceBlock(properties: Properties) : ScoreCabinetBlock(properties),
    WaterTarget, SchematicStateFilter {
    override fun codec() = CODEC
    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext) =
        WaterTarget.DUCK_CASE[state.getValue(FACING)]

    override fun filterStates(existing: BlockEntity?, requested: BlockState) = requested.setValue(POINTS, 0)
    override fun isSignalSource(state: BlockState) = true
    override fun getSignal(state: BlockState, level: BlockGetter, pos: BlockPos, direction: Direction) =
        if (state.getValue(POINTS) == LIMIT) LIMIT else 0

    // A visitor may start the next race in adventure mode without wiping someone else's active run.
    override fun canReset(state: BlockState, player: Player) = state.getValue(POINTS) == LIMIT || player.mayBuild()

    override fun score(level: ServerLevel, state: BlockState, hit: BlockHitResult, player: Player, x: Int, y: Int): Int {
        val score = state.getValue(POINTS)
        if (score == LIMIT) return 0
        val value = GalleryArt.duck(score, x, y)
        if (value == 0) return 0
        return award(level, hit.blockPos, state, value)
    }

    private companion object {
        val CODEC = simpleCodec(::BrassDuckRaceBlock)
    }
}
