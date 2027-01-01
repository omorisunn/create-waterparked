package net.omori_sunny.create_waterparked.content.registry

import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat2x2Entity
import net.omori_sunny.create_waterparked.content.sit.SlideSitEntity
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.park.RescueRingEntity
import net.omori_sunny.create_waterparked.content.park.WaterBalloonEntity
import net.minecraft.core.registries.Registries
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.MobCategory
import net.neoforged.neoforge.registries.DeferredRegister
import thedarkcolour.kotlinforforge.neoforge.forge.getValue

object ModEntityTypes {
    val REGISTRY: DeferredRegister<EntityType<*>> =
        DeferredRegister.create(Registries.ENTITY_TYPE, CreateWaterparked.ID)

    val SLIDE_SIT: EntityType<SlideSitEntity> by REGISTRY.register("slide_sit") { ->
        EntityType.Builder.of(
            { type, level -> SlideSitEntity(type, level) },
            MobCategory.MISC
        )
            .sized(0.01f, 0.01f)
            .noSummon()
            .noSave()
            .updateInterval(1)
            .build("slide_sit")
    }

    val BEACH_BALL: EntityType<BeachBallEntity> by REGISTRY.register("beach_ball") { ->
        EntityType.Builder.of(::BeachBallEntity, MobCategory.MISC).sized(.75f, .75f)
            .setShouldReceiveVelocityUpdates(true).updateInterval(1).build("beach_ball")
    }

    val RESCUE_RING: EntityType<RescueRingEntity> by REGISTRY.register("rescue_ring") { ->
        EntityType.Builder.of(::RescueRingEntity, MobCategory.MISC).sized(.5f, .2f)
            .noSummon().noSave().setShouldReceiveVelocityUpdates(true).updateInterval(1).build("rescue_ring")
    }

    val WATER_BALLOON: EntityType<WaterBalloonEntity> by REGISTRY.register("water_balloon") { ->
        EntityType.Builder.of(::WaterBalloonEntity, MobCategory.MISC).sized(.25f, .25f)
            .setShouldReceiveVelocityUpdates(true).updateInterval(1).build("water_balloon")
    }

    val INFLATABLE_BOAT_1X2: EntityType<InflatableBoat1x2Entity> by REGISTRY.register("inflatable_boat_1x2") { ->
        EntityType.Builder.of(
            { type, level -> InflatableBoat1x2Entity(type, level) },
            MobCategory.MISC
        )
            // collision box matches the model: 1 block wide, deck height 3/16
            .sized(1.0f, 0.1875f)
            .setShouldReceiveVelocityUpdates(true)
            .setUpdateInterval(1)
            .build("inflatable_boat_1x2")
    }

    val INFLATABLE_BOAT_2X2: EntityType<InflatableBoat2x2Entity> by REGISTRY.register("inflatable_boat_2x2") { ->
        EntityType.Builder.of(
            { type, level -> InflatableBoat2x2Entity(type, level) },
            MobCategory.MISC
        )
            .sized(2.0f, 0.1875f)
            .setShouldReceiveVelocityUpdates(true)
            .setUpdateInterval(1)
            .build("inflatable_boat_2x2")
    }
}
