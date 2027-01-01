package net.omori_sunny.create_waterparked.content.court

import com.simibubi.create.content.equipment.wrench.IWrenchable
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.pool.RaceSignalBlock
import kotlin.math.abs
import kotlin.math.round

/** A full-cube target, with the scoring face towards the placer. No idle entity search. */
internal class BeachTargetBlock(properties: Properties) : RaceSignalBlock(properties), IWrenchable {
    override fun codec() = CODEC

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState =
        defaultBlockState().setValue(FACING, context.horizontalDirection.opposite)

    override fun getRotatedBlockState(state: BlockState, targetedFace: Direction) =
        rotate(state, Rotation.CLOCKWISE_90)

    companion object {
        private val CODEC = simpleCodec(::BeachTargetBlock)
        private const val MIN_IMPACT = .18
        private const val EPSILON = 1e-6

        /** Called only after movement was clipped. The centre of the leading face
         * selects exactly one cell, even at a seam in a wall of targets. */
        fun bounce(level: ServerLevel, box: AABB, velocity: Vec3, blockedX: Boolean, blockedZ: Boolean): Boolean {
            val x = blockedX && abs(velocity.x) >= MIN_IMPACT
            val z = blockedZ && abs(velocity.z) >= MIN_IMPACT
            if (!x && !z) return false
            val center = box.center
            fun alongX(): Boolean {
                val east = velocity.x > 0
                val plane = if (east) box.maxX else box.minX
                if (abs(plane - round(plane)) > EPSILON) return false
                val pos = BlockPos.containing(round(plane) - if (east) .0 else 1.0, center.y, center.z)
                return hit(level, pos, if (east) Direction.WEST else Direction.EAST)
            }
            fun alongZ(): Boolean {
                val south = velocity.z > 0
                val plane = if (south) box.maxZ else box.minZ
                if (abs(plane - round(plane)) > EPSILON) return false
                val pos = BlockPos.containing(center.x, center.y, round(plane) - if (south) .0 else 1.0)
                return hit(level, pos, if (south) Direction.NORTH else Direction.SOUTH)
            }
            return if (x && (!z || abs(velocity.x) >= abs(velocity.z))) alongX() || (z && alongZ())
                else alongZ() || (x && alongX())
        }

        fun hit(level: ServerLevel, pos: BlockPos, face: Direction): Boolean {
            if (!face.axis.isHorizontal || !level.isLoaded(pos) || !level.worldBorder.isWithinBounds(pos)) return false
            val state = level.getBlockState(pos)
            val target = state.block as? BeachTargetBlock ?: return false
            if (state.getValue(FACING) != face || !target.pulse(level, pos, state)) return false
            val point = Vec3.atCenterOf(pos).relative(face, .58)
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, point.x, point.y, point.z, 9, .18, .18, .18, .025)
            level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, .7f, 1.35f)
            return true
        }
    }
}
