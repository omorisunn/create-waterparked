package net.omori_sunny.create_waterparked.client.particle

import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.Camera
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.particle.Particle
import net.minecraft.client.particle.ParticleProvider
import net.minecraft.client.particle.ParticleRenderType
import net.minecraft.client.particle.SpriteSet
import net.minecraft.core.particles.ParticleGroup
import net.minecraft.core.particles.SimpleParticleType
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent
import net.omori_sunny.create_waterparked.client.particle.slide.SplashSpecialGeometry
import net.omori_sunny.create_waterparked.content.registry.ModParticles
import java.util.Optional
import kotlin.math.abs

/** One packet and one atlas particle per contiguous section of the wave. */
internal class WaveCrestParticle private constructor(
    level: ClientLevel, x: Double, y: Double, z: Double, private val sprites: SpriteSet,
    private val crest: WaveCrest, private val budget: Int
) : Particle(level,x,y,z) {
    private val quad = SplashSpecialGeometry()
    private val bounds = AABB.ofSize(Vec3(x,y+.25,z),
        1+abs(crest.dz)*(crest.width-1),.5,1+abs(crest.dx)*(crest.width-1))
    override fun getRenderBoundingBox(partialTick: Float) = bounds
    override fun getParticleGroup(): Optional<ParticleGroup> = GROUP
    override fun getRenderType(): ParticleRenderType = SplashTranslucent

    override fun tick() {
        if (++age >= 4) remove()
    }

    override fun render(buffer: VertexConsumer, camera: Camera, partialTick: Float) {
        if (!isAlive || !partialTick.isFinite()) return
        val eye = camera.position
        val ox = x-eye.x
        val oy = y-eye.y
        val oz = z-eye.z
        val faces = if (ox*ox+oy*oy+oz*oz > 256) minOf(6,budget) else budget
        val packed = getLightColor(partialTick)
        val dx = crest.dx
        val dz = crest.dz
        crest.sample(age+partialTick.toDouble(),faces) { ahead, side, height, half, run, rise, sprite, alpha ->
            quad.billboard(-dz,.0,dx,dx*run,rise,dz*run,half,.5)
            quad.draw(buffer,ox+dx*ahead-dz*side,oy+height,oz+dz*ahead+dx*side,
                sprites.get(sprite,2),alpha,packed,0xffffff)
        }
    }

    private class Provider(private val sprites: SpriteSet) : ParticleProvider<SimpleParticleType> {
        override fun createParticle(type: SimpleParticleType, level: ClientLevel, x: Double, y: Double, z: Double,
                                    vx: Double, vy: Double, vz: Double): Particle? {
            if (!WaveCrest.valid(vx,vy,vz) || !x.isFinite() || !y.isFinite() || !z.isFinite()) return null
            val budget = parkParticleBudget(WaveCrest.MAX_QUADS)
            if (budget <= 0) return null
            return WaveCrestParticle(level,x,y,z,sprites,WaveCrest(vx,vy,vz),budget)
        }
    }

    companion object {
        private val GROUP = Optional.of(ParticleGroup(48))

        fun registerProviders(event: RegisterParticleProvidersEvent) {
            event.registerSpriteSet(ModParticles.WAVE_CREST) { Provider(it) }
        }
    }
}
