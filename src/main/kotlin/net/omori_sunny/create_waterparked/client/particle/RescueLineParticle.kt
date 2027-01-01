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
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent
import net.omori_sunny.create_waterparked.client.particle.slide.SplashSpecialGeometry
import net.omori_sunny.create_waterparked.content.registry.ModParticles
import java.util.Optional

/** One normal vanilla particle carries both ends. No connection state, entity tracking or shader hooks. */
internal class RescueLineParticle private constructor(
    level: ClientLevel, x: Double, y: Double, z: Double, private val sprites: SpriteSet,
    private val cast: RescueCast, private val budget: Int
) : Particle(level, x, y, z) {
    private val shape = SplashSpecialGeometry()
    private val bounds = AABB(x, y, z, x + cast.dx, y + cast.dy, z + cast.dz).inflate(1.0)

    override fun getRenderBoundingBox(partialTick: Float): AABB = bounds
    override fun getParticleGroup(): Optional<ParticleGroup> = GROUP
    override fun getRenderType(): ParticleRenderType = ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT

    override fun tick() {
        if (++age >= RescueCast.DURATION) remove()
    }

    override fun render(buffer: VertexConsumer, camera: Camera, partialTick: Float) {
        if (!isAlive || !partialTick.isFinite()) return
        val eye = camera.position
        val ox = x - eye.x
        val oy = y - eye.y
        val oz = z - eye.z
        val faces = if (ox * ox + oy * oy + oz * oz > 256) minOf(8, budget) else budget
        val packed = getLightColor(partialTick)
        val fibre = sprites.get(0, 1)
        val droplet = sprites.get(1, 1)
        cast.sample(age + partialTick.toDouble(), faces, { ax, ay, az, bx, by, bz, width, color, alpha ->
            shape.strip(buffer, camera, ox + (ax + bx) * .5, oy + (ay + by) * .5, oz + (az + bz) * .5,
                bx - ax, by - ay, bz - az, width, fibre, fibre, alpha, packed, color)
        }, { px, py, pz, radius, alpha ->
            shape.bead(buffer, camera, ox + px, oy + py, oz + pz, radius, droplet, alpha, packed)
        })
    }

    private class Provider(private val sprites: SpriteSet) : ParticleProvider<SimpleParticleType> {
        override fun createParticle(type: SimpleParticleType, level: ClientLevel, x: Double, y: Double, z: Double,
                                    vx: Double, vy: Double, vz: Double): Particle? {
            if (!RescueCast.valid(vx, vy, vz) || !x.isFinite() || !y.isFinite() || !z.isFinite()) return null
            val budget = parkParticleBudget(RescueCast.MAX_QUADS)
            if (budget == 0) return null
            return RescueLineParticle(level, x, y, z, sprites, RescueCast(vx, vy, vz), budget)
        }
    }

    companion object {
        private val GROUP = Optional.of(ParticleGroup(16))

        fun registerProviders(event: RegisterParticleProvidersEvent) {
            event.registerSpriteSet(ModParticles.RESCUE_LINE) { Provider(it) }
        }
    }
}
