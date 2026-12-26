package net.omori_sunny.create_waterparked.game.water

import com.simibubi.create.content.contraptions.AbstractContraptionEntity
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.omori_sunny.create_waterparked.game.physics.ContraptionSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.ContraptionSlideSpaces
import net.omori_sunny.create_waterparked.game.physics.SlideSpace

/** No separate gravity model or lifetime cache: the next logical server step publishes the UUID space. */
object ContraptionWaterSimulation {
    fun edgeKey(a: BlockPos,b: BlockPos) = minOf(a.asLong(),b.asLong()) to maxOf(a.asLong(),b.asLong())
    fun invalidateAll() = ContraptionSlideSpaces.invalidate()
    fun invalidate(entityId: Int) = invalidateAll()
    fun refresh(level: ServerLevel) {
        invalidateAll()
        for (id in ContraptionSlideSpaces.carriersIn(level)) ServerWaterSimulation.markSpaceDirty(level,SlideSpace.Contraption(id))
    }
    fun syncToPlayers(level: ServerLevel,entity: AbstractContraptionEntity,player: ServerPlayer? = null) {
        ServerWaterSimulation.markSpaceDirty(level,SlideSpace.Contraption(entity.id))
        if (player != null) ServerWaterSimulation.resendTo(level,player)
    }
    fun fieldsFor(level: ServerLevel,entity: AbstractContraptionEntity): Map<Pair<Long,Long>,ServerWaterSimulation.CurveField> {
        val access = ContraptionSlideSpaceAccess(level,entity)
        val key = ServerWaterSimulation.spaceKey(access)
        return ServerWaterSimulation.fields(level).filter { it.edge.space == key }.mapNotNull {
            val a = BlockPos.of(it.edge.primaryStart); val b = BlockPos.of(it.edge.primaryEnd)
            val value = ServerWaterSimulation.field(access,a,b) ?: return@mapNotNull null
            edgeKey(a,b) to value
        }.toMap()
    }
}
