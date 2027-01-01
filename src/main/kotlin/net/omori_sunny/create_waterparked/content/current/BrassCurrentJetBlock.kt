package net.omori_sunny.create_waterparked.content.current

import net.minecraft.world.level.block.entity.BlockEntityType
import net.omori_sunny.create_waterparked.content.kinetics.BrakedCrossShaftBlock
import net.omori_sunny.create_waterparked.content.registry.ModBlockEntities

internal class BrassCurrentJetBlock(properties: Properties) :
    BrakedCrossShaftBlock<BrassCurrentJetBlockEntity>(properties) {
    override fun getBlockEntityClass() = BrassCurrentJetBlockEntity::class.java
    override fun getBlockEntityType(): BlockEntityType<out BrassCurrentJetBlockEntity> =
        ModBlockEntities.BRASS_CURRENT_JET_BE
}
