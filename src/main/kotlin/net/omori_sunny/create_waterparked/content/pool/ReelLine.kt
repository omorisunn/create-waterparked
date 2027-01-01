package net.omori_sunny.create_waterparked.content.pool

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.FluidTags
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.HumanoidArm
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import net.neoforged.neoforge.common.util.FakePlayer
import net.omori_sunny.create_waterparked.content.park.RescueAid
import net.omori_sunny.create_waterparked.content.park.RescueRingEntity
import net.omori_sunny.create_waterparked.content.park.receiveRescueAid
import net.omori_sunny.create_waterparked.content.pool.BrassRescueReelBlock.Companion.PHASE
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.game.isRayLoaded
import java.util.UUID
import kotlin.math.sqrt

/** Lives on the transient ring. No inventory copy, saved owner, or server-wide player table. */
internal class ReelLine private constructor(
    private val world: ServerLevel,
    private val pos: BlockPos,
    private val facing: Direction,
    private val guard: Player,
    private val ring: RescueRingEntity
) {
    private val outlet = BrassRescueReelBlock.outlet(pos, facing)
    private val slot = guard.inventory.selected
    private var returning: ReelPhase? = null
    private var wetTicks = 0
    private var flightTicks = 0

    private fun station(): BlockState? {
        if (!world.isLoaded(pos)) return null
        val state = world.getBlockState(pos)
        return state.takeIf { it.block is BrassRescueReelBlock && it.getValue(PHASE) == ReelPhase.OUT }
    }

    private fun holding() = guard.level() === world && guard.isAlive && !guard.isSpectator &&
        !guard.isShiftKeyDown && guard.inventory.selected == slot && guard.mainHandItem.isEmpty &&
        guard.canInteractWithBlock(pos, .5) && world.mayInteract(guard, pos) &&
        guard.eyePosition.distanceToSqr(outlet) < REACH * REACH && clear(outlet, guard.eyePosition)

    private fun finish(phase: ReelPhase) {
        ring.discard()
        val state = station() ?: return
        world.setBlockAndUpdate(pos, state.setValue(PHASE, phase))
    }

    private fun release() {
        val state = station()
        if (!holding() || state == null || state.getValue(HORIZONTAL_FACING) != facing) {
            finish(ReelPhase.READY)
            return
        }
        // The packet supplies neither a target nor a direction. Use the latest server-side sight line.
        ring.held = false
        ring.setPos(guard.eyePosition)
        ring.deltaMovement = guard.lookAngle.scale(1.45)
        ring.hasImpulse = true
        world.playSound(null, guard.blockPosition(), SoundEvents.FISHING_BOBBER_THROW, SoundSource.PLAYERS, .8f, .85f)
    }

    fun tick() {
        val state = station()
        if (state == null) {
            ring.discard()
            return
        }
        if (state.getValue(HORIZONTAL_FACING) != facing || guard.level() !== world || !guard.isAlive || guard.isSpectator) {
            finish(returning ?: if (ring.held) ReelPhase.READY else ReelPhase.MISSED)
            return
        }
        if (ring.held) {
            if (holding()) ring.setPos(hand(guard)) else finish(ReelPhase.READY)
            return
        }
        returning?.let { phase ->
            val delta = outlet.subtract(ring.position())
            if (delta.lengthSqr() <= 1.5 * 1.5 || !clear(outlet, ring.position())) finish(phase)
            else move(delta.normalize().scale(1.5))
            return
        }
        fly()
    }

    private fun move(velocity: Vec3) {
        ring.deltaMovement = velocity
        ring.setPos(ring.position().add(velocity))
        ring.hasImpulse = true
    }

    /** Both the flight and the straight tether must clear solids. Never clip into an unloaded chunk. */
    private fun hit(a: Vec3, b: Vec3) = world.clip(object : ClipContext(a, b, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, ring) {
        override fun getBlockShape(state: BlockState, reader: BlockGetter, p: BlockPos): VoxelShape =
            if (p == pos) Shapes.empty() else super.getBlockShape(state, reader, p)
    })

    private fun clear(a: Vec3, b: Vec3) = world.worldBorder.isWithinBounds(b) && world.isRayLoaded(a, b) &&
        hit(a, b).type == HitResult.Type.MISS

    private fun fly() {
        val start = ring.position()
        val velocity = ring.deltaMovement
        val end = limit(outlet, start, velocity)
        if (++flightTicks > 30 || !world.worldBorder.isWithinBounds(end) || !world.isRayLoaded(start, end)) {
            finish(ReelPhase.MISSED)
            return
        }
        val wall = hit(start, end)
        var point = if (wall.type != HitResult.Type.MISS) wall.location else end
        var contact: Entity? = null
        // Sweep the actual ring footprint, clipping at the first body or solid. A wall cannot
        // be bypassed by aiming at the inflated edge of a swimmer's hit box.
        for (body in world.getEntities(ring, AABB(start, point).inflate(.3)) {
            it !== guard && it.canBeHitByProjectile()
        }) {
            val bounds = body.boundingBox.inflate(.25, .1, .25)
            val crossing = if (bounds.contains(start)) start else bounds.clip(start, point).orElse(null) ?: continue
            point = crossing
            contact = body
        }
        if (!clear(outlet, point)) {
            returning = ReelPhase.MISSED
            ring.deltaMovement = Vec3.ZERO
            return
        }
        ring.setPos(point)
        val wet = world.getFluidState(BlockPos.containing(point)).`is`(FluidTags.WATER) ||
            (contact is Player && contact.isInWater)
        if (wet && wetTicks++ == 0) {
            world.sendParticles(ParticleTypes.SPLASH, point.x, point.y, point.z, 14, .25, .12, .25, .06)
            world.playSound(null, ring.blockPosition(), SoundEvents.FISHING_BOBBER_SPLASH, SoundSource.PLAYERS, .85f, .9f)
        }
        if (contact != null || wall.type != HitResult.Type.MISS || wetTicks >= 3 ||
            end.distanceToSqr(outlet) >= REACH * REACH - 1e-7) {
            val rescued = contact is Player && contact !is FakePlayer && contact.isAlive && !contact.isSpectator &&
                !contact.isInvisible && contact.isInWater && contact.airSupply < contact.maxAirSupply &&
                contact.boundingBox.center.distanceToSqr(outlet) <= REACH * REACH &&
                clear(point, contact.boundingBox.center)
            if (rescued) (contact as Player).receiveRescueAid()
            returning = if (rescued) ReelPhase.REWINDING else ReelPhase.MISSED
            ring.deltaMovement = Vec3.ZERO
        } else {
            // Let the ring reach a shallow submerged swimmer before buoyancy stops it.
            ring.deltaMovement = velocity.scale(if (wet) .6 else .99).add(.0, if (wet) .08 else -.03, .0)
        }
        ring.hasImpulse = true
    }

    companion object {
        private const val REACH = RescueAid.REEL_REACH

        /** Include the last partial step, so a swimmer just inside the end of the rope can be hit. */
        fun limit(origin: Vec3, start: Vec3, velocity: Vec3): Vec3 {
            val end = start.add(velocity)
            if (end.distanceToSqr(origin) <= REACH * REACH) return end
            val offset = start.subtract(origin)
            val a = velocity.lengthSqr()
            if (a < 1e-12) return start
            val b = offset.dot(velocity)
            val c = offset.lengthSqr() - REACH * REACH
            val t = (sqrt(maxOf(.0, b * b - a * c)) - b) / a
            return start.add(velocity.scale(t.coerceIn(.0, 1.0)))
        }

        fun hand(player: Player): Vec3 {
            val forward = Vec3.directionFromRotation(0f, player.yBodyRot)
            val side = if (player.mainArm == HumanoidArm.RIGHT) .38 else -.38
            return player.eyePosition.add(-forward.z * side, -.68, forward.x * side).add(forward.scale(.34))
        }

        fun at(world: ServerLevel, pos: BlockPos): RescueRingEntity? =
            world.getEntitiesOfClass(RescueRingEntity::class.java, AABB(pos).inflate(REACH + 1)) { it.spool == pos }.firstOrNull()

        fun take(world: ServerLevel, pos: BlockPos, state: BlockState, guard: Player) {
            val ring = RescueRingEntity(ModEntityTypes.RESCUE_RING, world)
            val line = ReelLine(world, pos.immutable(), state.getValue(HORIZONTAL_FACING), guard, ring)
            if (!line.holding() || world.getEntitiesOfClass(RescueRingEntity::class.java,
                guard.boundingBox.inflate(REACH + 1)) { it.held && it.owner === guard }.isNotEmpty()) return
            ring.owner = guard
            ring.tether(line, line.pos)
            ring.setPos(hand(guard))
            val out = state.setValue(PHASE, ReelPhase.OUT)
            if (!world.setBlockAndUpdate(pos, out) || world.getBlockState(pos) !== out) return
            if (!world.addFreshEntity(ring)) line.finish(ReelPhase.READY)
        }

        fun throwHeld(guard: Player, id: Int, token: UUID) {
            val world = guard.level() as? ServerLevel ?: return
            val ring = world.getEntity(id) as? RescueRingEntity ?: return
            if (ring.uuid == token && !ring.isRemoved && ring.held && ring.owner === guard)
                ring.line?.takeIf { it.guard === guard }?.release()
        }
    }
}
