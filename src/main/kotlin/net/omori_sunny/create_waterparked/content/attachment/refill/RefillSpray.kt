package net.omori_sunny.create_waterparked.content.attachment.refill

import dev.ryanhcode.sable.Sable
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.Entity
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelContext
import net.omori_sunny.create_waterparked.content.registry.ModParticles

/** Reuse the blaster's bounded ribbon renderer. A nozzle sends a signed
 * displacement once, irrespective of frame rate and number of occupants. */
internal object RefillSpray {
    fun fire(level: ServerLevel, ctx: SlideAttachmentModelContext, rider: Entity, size: RefillSize, shower: Boolean) {
        val pose = Sable.HELPER.getContaining(level,ctx.sabPos)?.logicalPose()
        val origin = ctx.position.subtract(ctx.radialOut.scale(size.inset(ctx)))
        val end = rider.boundingBox.center
        if (!end.lengthSqr().isFinite()) return
        var reached = false
        for (i in 0 until size.outlets) {
            val at = origin.add(ctx.tangent.scale(size.outlet(i)))
            val start = pose?.transformPosition(at) ?: at
            val ray = end.subtract(start)
            val distance = ray.length()
            if (!distance.isFinite() || distance < .05) continue
            // Across a very wide bowl, show a short spout plus the receiving
            // splash. Never send oversized vectors to the client renderer.
            val full = distance <= 10.0
            val path = if (full) ray else ray.scale(2.0 / distance)
            val effect = if (full && (shower || i == 0)) ModParticles.BLASTER_HIT else ModParticles.BLASTER_JET
            level.sendParticles(effect,start.x,start.y,start.z,0,path.x,path.y,path.z,1.0)
            if (full) reached = true
        }
        if (!reached) level.sendParticles(ParticleTypes.SPLASH,end.x,end.y,end.z,6,.17,.13,.17,.04)
        level.playSound(null,BlockPos.containing(end),SoundEvents.GENERIC_SPLASH,SoundSource.BLOCKS,
            if (shower) .55f else .32f, if (shower) 1.1f else 1.65f)
    }
}
