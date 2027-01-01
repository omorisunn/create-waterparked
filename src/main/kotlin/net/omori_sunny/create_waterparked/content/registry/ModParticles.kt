package net.omori_sunny.create_waterparked.content.registry

import net.omori_sunny.create_waterparked.CreateWaterparked
import net.minecraft.core.particles.ParticleType
import net.minecraft.core.particles.SimpleParticleType
import net.minecraft.core.registries.Registries
import net.neoforged.neoforge.registries.DeferredRegister
import thedarkcolour.kotlinforforge.neoforge.forge.getValue

// particle types
object ModParticles {
    val REGISTRY: DeferredRegister<ParticleType<*>> =
        DeferredRegister.create(Registries.PARTICLE_TYPE, CreateWaterparked.ID)

    val WATER_SLIDE_SPLASH: SimpleParticleType by REGISTRY.register("waterslide_splash") { ->
        SimpleParticleType(false)
    }
    val WATER_SLIDE_MIST: SimpleParticleType by REGISTRY.register("waterslide_mist") { -> SimpleParticleType(false) }
    val WATER_SLIDE_FOAM: SimpleParticleType by REGISTRY.register("waterslide_foam") { -> SimpleParticleType(false) }
    val WATER_SLIDE_BUBBLE: SimpleParticleType by REGISTRY.register("waterslide_bubble") { -> SimpleParticleType(false) }
    val WATER_SLIDE_SPARK: SimpleParticleType by REGISTRY.register("waterslide_spark") { -> SimpleParticleType(false) }
    val BLASTER_JET: SimpleParticleType by REGISTRY.register("blaster_jet") { -> SimpleParticleType(false) }
    val BLASTER_HIT: SimpleParticleType by REGISTRY.register("blaster_hit") { -> SimpleParticleType(false) }
    val WAVE_CREST: SimpleParticleType by REGISTRY.register("wave_crest") { -> SimpleParticleType(false) }
    val RESCUE_LINE: SimpleParticleType by REGISTRY.register("rescue_line") { -> SimpleParticleType(false) }
}
