package net.omori_sunny.create_waterparked.content.parkwork

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.BooleanOp
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import net.neoforged.neoforge.common.util.FakePlayer
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.park.ParkSplash
import net.omori_sunny.create_waterparked.content.park.WaterImpact
import net.omori_sunny.create_waterparked.game.isRayLoaded
import net.omori_sunny.create_waterparked.game.water.WaterRay
import net.omori_sunny.create_waterparked.game.water.micro.MicroWaterWorld

/** A manual, two-elevation pool cannon. Reserve a complete pressure charge
 * before notifying a target. The following discharge ticks are water only,
 * never a second hit or an interaction to replay after a load. */
internal object WaterCannon {
    fun use(level: Level, root: BlockPos, player: Player, hit: BlockHitResult,
            host: MicroWaterparkBlockEntity? = null, slot: Int = -1): InteractionResult {
        if (!player.isAlive || player.isSpectator || player is FakePlayer || player.isShiftKeyDown ||
            player.level() !== level || !DivingPlatform.freeHand(player) || player.isPassenger ||
            hit.type != HitResult.Type.BLOCK || hit.isInside || !level.isLoaded(root)) return InteractionResult.PASS
        val work = if (host == null) level.machine(root) else null
        val cell = host?.grid?.get(slot)
        if (work?.spec?.kind != WorkKind.WATER_CANNON && cell?.part != MicroPartDef.WATER_CANNON) return InteractionResult.PASS
        if (level !is ServerLevel) return InteractionResult.SUCCESS
        if (host != null && (host.readOnly || host.isRemoved || host.blockPos != root) ||
            !level.worldBorder.isWithinBounds(root) || !level.mayInteract(player,root) ||
            !level.mayInteract(player,hit.blockPos) || !player.canInteractWithBlock(hit.blockPos,.0) ||
            !reachable(level,player,hit,host,slot)) return InteractionResult.FAIL

        val span = work?.spec?.size?.span ?: 0
        val face = work?.facing ?: requireNotNull(cell).face.direction
        if (work != null && work.cycle.phase != Phase.FILL || cell != null && cell.phase != BucketPhase.FILL)
            return InteractionResult.CONSUME
        val amount = work?.cycle?.water ?: requireNotNull(cell).water
        val capacity = work?.cycle?.capacity ?: requireNotNull(cell).part.capacity
        if (amount < capacity) return InteractionResult.CONSUME
        val signal = FixtureFlow.power(level,root,maxOf(1,span))
        if (signal < 0) return InteractionResult.CONSUME
        val elevated = signal > 0
        val centre = if (host == null) Vec3.atBottomCenterOf(root)
            else Vec3(root.x+(slot%3+.5)/3,root.y+(slot/9)/3.0,root.z+(slot/3%3+.5)/3)
        val shot = trace(level,root,slot,centre,face,CannonJet.jets(span)[if (elevated) 1 else 0])
            ?: return InteractionResult.CONSUME

        if (work != null) {
            val block = level.getBlockState(root).block as? FixtureBlock ?: return InteractionResult.FAIL
            if (level.machine(root) !== work || work.facing != face || !block.intact(level,root) ||
                !work.cycle.fireCannon(elevated)) return InteractionResult.FAIL
            work.changed()
        } else {
            if (host == null || cell == null || host.isRemoved || host.readOnly || host.grid[slot] !== cell ||
                cell.face.direction != face || !cell.fireCannon(elevated)) return InteractionResult.FAIL
            host.setChanged()
            MicroWaterWorld.wake(level,root)
        }
        shot.apply(level,player,face)
        level.playSound(null,root,SoundEvents.PISTON_EXTEND,SoundSource.BLOCKS,.55f,1.45f)
        return InteractionResult.CONSUME
    }

    internal fun reachable(level: ServerLevel, player: Player, hit: BlockHitResult,
                          host: MicroWaterparkBlockEntity?, slot: Int): Boolean {
        val eye = player.eyePosition
        val end = hit.location.lerp(eye,-.001)
        if (!level.isRayLoaded(eye,end)) return false
        val actual = level.clip(ClipContext(eye,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player))
        return actual.type == HitResult.Type.BLOCK && actual.blockPos == hit.blockPos && !actual.isInside &&
            (host == null || MicroEdit.selected(actual,host) == slot)
    }

    // Exclude only our own barrel. The adjacent cell of the same micro host
    // can obstruct a shot just like a full-size wall.
    private class Segment(start: Vec3, end: Vec3, val origin: BlockPos, val omit: VoxelShape?) : WaterRay(start,end) {
        override fun getBlockShape(state: BlockState, reader: BlockGetter, p: BlockPos): VoxelShape {
            if (p == origin) return if (omit == null) Shapes.empty()
                else Shapes.joinUnoptimized(super.getBlockShape(state,reader,p),omit,BooleanOp.ONLY_FIRST)
            if (omit == null && (state.block as? ParkworkProxyBlock)?.anchor(p,state) == origin) return Shapes.empty()
            return super.getBlockShape(state,reader,p)
        }
    }

    private class Contact(val block: BlockHitResult? = null, val entity: Entity? = null) {
        fun apply(level: ServerLevel, player: Player, face: Direction) {
            if (entity is BeachBallEntity && entity.level() === level && entity.isAddedToLevel && entity.isAlive) {
                val pos = entity.blockPosition()
                if (level.isLoaded(pos) && level.mayInteract(player,pos) && level.worldBorder.isWithinBounds(pos) &&
                    level.getFluidState(pos).type.isSame(Fluids.WATER))
                    ParkSplash.push(player,entity,Vec3.atLowerCornerOf(face.normal),.42,.08)
            }
            val hit = block ?: return
            val pos = hit.blockPos
            if (hit.isInside || !level.isLoaded(pos) || !level.worldBorder.isWithinBounds(pos) ||
                !level.mayInteract(player,pos)) return
            val state = level.getBlockState(pos)
            (state.block as? WaterImpact)?.splash(level,state,hit,player)
        }
    }

    /** One narrow query on a manual trigger. A player or a boat in the way
     * stops play without being pushed, damaged, or used as a target. */
    private fun trace(level: ServerLevel, root: BlockPos, slot: Int, origin: Vec3,
                      face: Direction, jet: Jet): Contact? {
        fun at(t: Double) = origin.relative(face,-(jet.z+jet.dz*t)/16).add(.0,jet.height(t)/16,.0)
        val mask = if (slot < 0) null else {
            val x = slot%3
            val y = slot/9
            val z = slot/3%3
            Shapes.box(x/3.0,y/3.0,z/3.0,(x+1)/3.0,(y+1)/3.0,(z+1)/3.0)
        }
        val steps = CannonJet.samples(jet)
        var from = at(.0)
        val bounds = AABB(from,at(jet.end)).minmax(AABB.ofSize(at(jet.dy*.5),.01,.01,.01)).inflate(.05)
        val nearby = level.getEntities(null,bounds) { it.isAlive && !it.isSpectator && it.isPickable }
        for (i in 1..steps) {
            val to = at(i*jet.end/steps)
            val segment = Segment(from,to,root,mask)
            if (!segment.loaded(level) || !level.worldBorder.isWithinBounds(to) ||
                level.isOutsideBuildHeight(BlockPos.containing(to))) return null
            val hit = level.clip(segment)
            var nearest: Entity? = null
            var distance = from.distanceToSqr(hit.location)
            for (entity in nearby) {
                val box = entity.boundingBox
                val p = if (box.contains(from)) from else box.clip(from,to).orElse(null) ?: continue
                val d = from.distanceToSqr(p)
                if (d < distance) {
                    nearest = entity
                    distance = d
                }
            }
            if (nearest != null) return Contact(entity=nearest)
            if (hit.type == HitResult.Type.BLOCK) return Contact(hit)
            from = to
        }
        return Contact()
    }
}
