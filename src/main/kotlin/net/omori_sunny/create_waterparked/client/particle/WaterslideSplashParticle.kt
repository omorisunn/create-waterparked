package net.omori_sunny.create_waterparked.client.particle

import com.mojang.blaze3d.systems.RenderSystem
import net.omori_sunny.create_waterparked.game.flow.solver.FlowMath
import com.mojang.blaze3d.vertex.Tesselator
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.particle.ParticleProvider
import net.minecraft.client.particle.ParticleRenderType
import net.minecraft.client.particle.SpriteSet
import net.minecraft.client.particle.TextureSheetParticle
import net.minecraft.client.renderer.texture.TextureManager
import net.minecraft.core.particles.SimpleParticleType
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent
import net.omori_sunny.create_waterparked.client.particle.slide.SlideFxController
import net.omori_sunny.create_waterparked.client.particle.slide.SplashFrames
import net.omori_sunny.create_waterparked.config.ModClientConfig
import net.omori_sunny.create_waterparked.content.registry.ModParticles

/** Keep the vanilla particle shader, light map, atlas and alpha blend. The engine flushes each
 * type separately and restores depth writes at the end of the pass. Changing this in render()
 * would affect every particle sharing the buffer, or be undone before the actual upload. */
internal object SplashTranslucent : ParticleRenderType {
    override fun isTranslucent() = true
    override fun begin(tesselator: Tesselator, textures: TextureManager) =
        ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT.begin(tesselator, textures).also { RenderSystem.depthMask(false) }
}

/** Only used as a vanilla fallback if there is no installed FX controller. Never spawned by the batch. */
class WaterslideSplashParticle private constructor(
    level: ClientLevel, x: Double, y: Double, z: Double, vx: Double, vy: Double, vz: Double,
    private val sprites: SpriteSet, private val variant: Int
) : TextureSheetParticle(level, x, y, z) {
    init {
        setSprite(sprites.get(0, SplashFrames.frameCount(variant)-1)); lifetime = if (variant == MIST) 9 else 13
        gravity = if (variant == MIST) 0f else .65f
        friction = when (variant) {
            MIST -> FlowMath.sprayRetention(.78).toFloat()
            DROP, FOAM -> FlowMath.sprayRetention(.95).toFloat()
            else -> .95f
        }
        hasPhysics = true; xd = vx; yd = vy; zd = vz
        quadSize = if (variant == MIST) .09f else .04f
        setColor(1f, 1f, 1f)
    }
    override fun getU0() = if (variant == SPARK) (sprite.u0+sprite.u1)*.5f else sprite.u0
    override fun getU1() = if (variant == SPARK) sprite.u1 else (sprite.u0+sprite.u1)*.5f
    override fun getV1() = (sprite.v0+sprite.v1)*.5f
    override fun getRenderType(): ParticleRenderType = SplashTranslucent
    override fun tick() {
        super.tick()
        setSprite(sprites.get(SplashFrames.frame(age.toDouble()/lifetime), SplashFrames.frameCount(variant)-1))
        val t = (1f - age.toFloat() / lifetime).coerceIn(0f, 1f)
        alpha = t * t * (3 - 2 * t) * if (variant == MIST) .23f else .94f
        if (onGround || SlideFxController.installed) remove()
    }

    class Provider(private val sprites: SpriteSet, private val variant: Int = DROP) : ParticleProvider<SimpleParticleType> {
        init { sets[variant] = sprites }
        override fun createParticle(type: SimpleParticleType, level: ClientLevel, x: Double, y: Double, z: Double,
                                    vx: Double, vy: Double, vz: Double): WaterslideSplashParticle? {
            if (!ModClientConfig.splashEnabled() || ModClientConfig.splashDensity() <= 0 || ModClientConfig.splashMaxRate() <= 0 ||
                ModClientConfig.splashMaxPerTick() <= 0 || ModClientConfig.splashMaxPerFrame() <= 0 || ModClientConfig.splashPoolSize() <= 0 ||
                ModClientConfig.splashMaxVisible() <= 0 || ModClientConfig.splashMaxQuads() <= 0 || ModClientConfig.splashMaxPerSource() <= 0) return null
            if (SlideFxController.installed) {
                SlideFxController.compatibility(level, x,y,z,vx,vy,vz,variant)
                return null
            }
            return WaterslideSplashParticle(level,x,y,z,vx,vy,vz,sprites,variant)
        }
    }
    companion object {
        const val DROP = SplashFrames.DROP; const val MIST = SplashFrames.MIST; const val FOAM = SplashFrames.FOAM
        const val BUBBLE = SplashFrames.BUBBLE; const val SPARK = SplashFrames.SPARK
        internal val sets = arrayOfNulls<SpriteSet>(5)
        fun registerProviders(event: RegisterParticleProvidersEvent) {
            event.registerSpriteSet(ModParticles.WATER_SLIDE_SPLASH) { Provider(it) }
            event.registerSpriteSet(ModParticles.WATER_SLIDE_MIST) { Provider(it, MIST) }
            event.registerSpriteSet(ModParticles.WATER_SLIDE_FOAM) { Provider(it, FOAM) }
            event.registerSpriteSet(ModParticles.WATER_SLIDE_BUBBLE) { Provider(it, BUBBLE) }
            event.registerSpriteSet(ModParticles.WATER_SLIDE_SPARK) { Provider(it, SPARK) }
        }
    }
}
