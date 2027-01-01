package net.omori_sunny.create_waterparked.client.particle

import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.Camera
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.particle.Particle
import net.minecraft.client.particle.ParticleProvider
import net.minecraft.client.particle.ParticleRenderType
import net.minecraft.client.particle.SpriteSet
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ParticleGroup
import net.minecraft.core.particles.SimpleParticleType
import net.minecraft.tags.FluidTags
import net.minecraft.world.phys.AABB
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent
import net.omori_sunny.create_waterparked.client.particle.slide.SplashSpecialGeometry
import net.omori_sunny.create_waterparked.content.registry.ModParticles
import java.util.Optional
import kotlin.math.PI

/** One vanilla particle per shot. Rendering reuses one scratch quad and the existing translucent
 * particle pass. It neither binds textures nor changes global render state. */
internal class BlasterParticle private constructor(
    level: ClientLevel, x: Double, y: Double, z: Double, private val sprites: SpriteSet,
    private val shot: JetFlight, private val budget: Int
) : Particle(level, x, y, z) {
    private val shape = SplashSpecialGeometry()
    private val bounds = AABB(x, y, z, x + shot.dx, y + shot.dy, z + shot.dz).inflate(1.0)

    override fun getRenderBoundingBox(partialTick: Float): AABB = bounds
    override fun getParticleGroup(): Optional<ParticleGroup> = GROUP
    override fun getRenderType(): ParticleRenderType = SplashTranslucent

    override fun tick() {
        if (++age >= shot.duration) remove()
    }

    override fun render(buffer: VertexConsumer, camera: Camera, partialTick: Float) {
        if (!isAlive || !partialTick.isFinite()) return
        val eye = camera.position
        val ox = x - eye.x
        val oy = y - eye.y
        val oz = z - eye.z
        val faces = if (ox * ox + oy * oy + oz * oz > 256) minOf(budget, 6) else budget
        val packed = getLightColor(partialTick)
        // Sprite sets are rebound by resource reloads.
        val bead = sprites.get(if (shot.underwater) 2 else 1, 2)
        val stream = sprites.get(0, 2)
        shot.sample(age + partialTick.toDouble(), faces, { start, end, width, opacity ->
            val xSpan = shot.dx * (end - start)
            val ySpan = shot.arc(end) - shot.arc(start)
            val zSpan = shot.dz * (end - start)
            val cx = ox + shot.dx * start + xSpan * .5
            val cy = oy + shot.arc(start) + ySpan * .5
            val cz = oz + shot.dz * start + zSpan * .5
            shape.strip(buffer, camera, cx, cy, cz, xSpan, ySpan, zSpan, width, stream, bead, opacity, packed)
        }, { px, py, pz, radius, opacity ->
            shape.bead(buffer, camera, ox + px, oy + py, oz + pz, radius, bead, opacity, packed)
        })
    }

    private class Provider(private val sprites: SpriteSet) : ParticleProvider<SimpleParticleType> {
        override fun createParticle(type: SimpleParticleType, level: ClientLevel, x: Double, y: Double, z: Double,
                                    vx: Double, vy: Double, vz: Double): Particle? {
            if (!JetFlight.valid(vx, vy, vz) || !x.isFinite() || !y.isFinite() || !z.isFinite()) return null
            val budget = parkParticleBudget(JetFlight.MAX_QUADS)
            if (budget == 0) return null
            val point = BlockPos.containing(x + vx * .99, y + vy * .99, z + vz * .99)
            val wet = level.isLoaded(point) && level.getFluidState(point).`is`(FluidTags.WATER)
            val shot = JetFlight(vx, vy, vz, type === ModParticles.BLASTER_HIT, wet, level.random.nextDouble() * 2 * PI)
            return BlasterParticle(level, x, y, z, sprites, shot, budget)
        }
    }

    companion object {
        private val GROUP = Optional.of(ParticleGroup(32))

        fun registerProviders(event: RegisterParticleProvidersEvent) {
            event.registerSpriteSet(ModParticles.BLASTER_JET) { Provider(it) }
            event.registerSpriteSet(ModParticles.BLASTER_HIT) { Provider(it) }
        }
    }
}
