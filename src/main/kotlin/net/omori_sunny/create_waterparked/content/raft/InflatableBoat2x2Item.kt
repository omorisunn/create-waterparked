package net.omori_sunny.create_waterparked.content.raft

import net.minecraft.world.level.Level
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes

// 2x2 seat hull: all item behaviour (dyed name, drop -> entity, placement) is
// inherited from the 1x2 boat, only the spawned entity differs.
class InflatableBoat2x2Item(properties: Properties) : InflatableBoat1x2Item(properties) {

    override fun createBoat(level: Level): InflatableBoat1x2Entity =
        InflatableBoat2x2Entity(ModEntityTypes.INFLATABLE_BOAT_2X2, level)
}
