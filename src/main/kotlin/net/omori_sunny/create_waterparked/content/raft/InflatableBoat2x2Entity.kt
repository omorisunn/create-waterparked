package net.omori_sunny.create_waterparked.content.raft

import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.registry.ModItems

class InflatableBoat2x2Entity(type: EntityType<out LivingEntity>, level: Level) :
    InflatableBoat1x2Entity(type, level) {
    override val hullItem get() = ModItems.INFLATABLE_BOAT_2X2
    override val seats get() = 4

    override fun localSeat(index: Int) = Vec3(
        if (index % 2 == 0) .375 else -.375,
        .5 / 16,
        if (index < 2) .375 else -.375
    )
}
