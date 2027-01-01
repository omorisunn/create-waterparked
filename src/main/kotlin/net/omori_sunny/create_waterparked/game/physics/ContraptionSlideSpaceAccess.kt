package net.omori_sunny.create_waterparked.game.physics

import com.simibubi.create.content.contraptions.AbstractContraptionEntity
import com.simibubi.create.content.contraptions.Contraption
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlock
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.game.SlideAnchorIndex
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation
import net.omori_sunny.create_waterparked.game.water.SlideWaterManager
import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent
import java.util.function.Consumer

// slide space over a contraption, anchors decode from captured NBT and the frame moves with it
object ContraptionSlideSpaces {

    private data class Signed(val uuid: java.util.UUID, val signature: Int, val data: Map<BlockPos, WaterslideAnchorBlockEntity>)

    // entity-id -> decoded anchor data; invalidated when the captured NBT changes
    private val cache = HashMap<Int, Signed>()

    fun invalidate() { cache.clear() }

    fun decode(entity: AbstractContraptionEntity): Map<BlockPos, WaterslideAnchorBlockEntity> {
        val contraption = entity.contraption ?: return emptyMap()
        val id = entity.id
        val sig = blockDataSignature(contraption)
        val cached = cache[id]
        if (cached != null && cached.uuid == entity.uuid && cached.signature == sig) return cached.data
        val registries = entity.level()?.registryAccess()
        val out = HashMap<BlockPos, WaterslideAnchorBlockEntity>()
        for ((localPos, info) in contraption.blocks) {
            val state = info.state()
            if (state.block !is WaterslideAnchorBlock) continue
            val tag = info.nbt() ?: continue
            // build through the same pending type trick the block uses
            var be: WaterslideAnchorBlockEntity? = null
            WaterslideAnchorBlockEntity.withPendingType(
                net.omori_sunny.create_waterparked.content.registry.ModBlockEntities.WATERSLIDE_ANCHOR_BE
            ) {
                be = WaterslideAnchorBlockEntity(localPos, state)
            }
            val anchor = be ?: continue
            try {
                anchor.readCaptured(tag, registries)
            } catch (t: Throwable) {
                CreateWaterparked.LOGGER.warn(
                    "[ContraptionSlide] failed to decode anchor {}: {}", localPos, t.toString()
                )
                continue
            }
            out[localPos.immutable()] = anchor
        }
        cache[id] = Signed(entity.uuid, sig, out)
        return out
    }

    // Only invoked once per tick on the logical server. Decoding never mutates storage.
    @JvmOverloads
    fun drain(level: ServerLevel, entity: AbstractContraptionEntity, space: FlowSpaceKey.World =
        FlowSpaceKey.Contraption(ServerWaterSimulation.epochFor(level), level.dimension().location(), entity.uuid)) {
        val con = entity.contraption ?: return
        val anchors = decode(entity)
        val handler = runCatching { con.storage.fluids }.getOrNull()
        for ((pos,be) in anchors.entries.sortedBy { it.key.asLong() }) {
            val tag = con.blocks[pos]?.nbt() ?: continue
            if (be.legCount() == 0) continue
            if (!be.hasWater() && handler != null) {
                val inlet = be.fluidView(false)
                for (i in 0 until handler.tanks) {
                    val stack = handler.getFluidInTank(i)
                    if (!inlet.isFluidValid(0,stack)) continue
                    val moved = net.neoforged.neoforge.fluids.FluidUtil.tryFluidTransfer(inlet,handler,
                        stack.copyWithAmount(minOf(250,stack.amount)),true)
                    if (!moved.isEmpty) break
                }
            }
            if (!be.hasWater()) continue
            SlideWaterManager.tickServer(level, be, space)
            be.writeCapturedTank(tag,level.registryAccess())
        }
        cache[entity.id] = Signed(entity.uuid,blockDataSignature(con),anchors)
    }

    private fun blockDataSignature(contraption: Contraption): Int {
        var key = 0
        for (info in contraption.blocks.values) {
            val state = info.state()
            if (state.block !is WaterslideAnchorBlock) continue
            val nbt = info.nbt()
            key = key * 31 + (nbt?.hashCode() ?: 0)
        }
        return key
    }

    // Whether the contraption carries any waterslide anchor (cheap block-state scan).
    fun carriesSlides(entity: AbstractContraptionEntity): Boolean {
        val contraption = entity.contraption ?: return false
        for (info in contraption.blocks.values) {
            if (info.state().block is WaterslideAnchorBlock) return true
        }
        return false
    }

    // Anchor positions for ANY slide space: the world index for main/sub-level
    // spaces, the decoded contraption map for contraption spaces.
    fun anchorPositions(access: SlideSpaceAccess): Set<BlockPos> =
        if (access is ContraptionSlideSpaceAccess) access.anchorPositions()
        else SlideAnchorIndex.all(access.level, access.space)

    // Create may overwrite its own previous pose before the next tick. A
    // bearing rounds its angle on reversal. Server carriages also reset
    // prevYaw/prevPitch while firstPositionUpdate is set. Snapshot exactly
    // the transform that was used to place riders at the end of each tick.
    internal class CarrierPose(entity: AbstractContraptionEntity) {
        private val pivot = entity.toGlobalVector(CENTRE, 1f)
        private val forward = Basis(entity.applyRotation(X, 1f), entity.applyRotation(Y, 1f), entity.applyRotation(Z, 1f))
        // Create samples a lookup table at the negative angle. Using the
        // transpose can differ by a bin and introduce a false entry sweep.
        private val inverse = Basis(entity.reverseRotation(X, 1f), entity.reverseRotation(Y, 1f), entity.reverseRotation(Z, 1f))

        fun toWorld(p: Vec3): Vec3 = forward.transform(p.subtract(CENTRE)).add(pivot)
        fun toLocal(p: Vec3): Vec3 = inverse.transform(p.subtract(pivot)).add(CENTRE)

        private class Basis(val x: Vec3, val y: Vec3, val z: Vec3) {
            fun transform(v: Vec3) = Vec3(
                v.x * x.x + v.y * y.x + v.z * z.x,
                v.x * x.y + v.y * y.y + v.z * z.y,
                v.x * x.z + v.y * y.z + v.z * z.z
            )
        }
        private companion object {
            val CENTRE = Vec3(.5, .5, .5)
            val X = Vec3(1.0, 0.0, 0.0)
            val Y = Vec3(0.0, 1.0, 0.0)
            val Z = Vec3(0.0, 0.0, 1.0)
        }
    }

    private val previous = HashMap<Int, CarrierPose>()

    internal fun remember(entity: AbstractContraptionEntity) {
        previous[entity.id] = CarrierPose(entity)
    }

    internal fun previousPose(entity: AbstractContraptionEntity): CarrierPose? = previous[entity.id]

    internal fun forget(id: Int) {
        cache.remove(id)
        previous.remove(id)
    }

    // slide carrying contraption ids per dimension, kept by join leave events
    private val tracked = HashMap<ResourceKey<Level>, MutableSet<Int>>()

    @Volatile
    private var eventsRegistered = false

    fun registerEvents() {
        if (eventsRegistered) return
        eventsRegistered = true
        NeoForge.EVENT_BUS.addListener(
            Consumer { event: EntityJoinLevelEvent ->
                val e = event.entity as? AbstractContraptionEntity ?: return@Consumer
                if (e.contraption == null) return@Consumer
                val lvl = e.level()
                if (lvl !is ServerLevel) return@Consumer
                if (carriesSlides(e)) {
                    tracked.getOrPut(lvl.dimension()) { HashSet() }.add(e.id)
                    // one time water computation at assembly, then push the field to players
                    net.omori_sunny.create_waterparked.game.water.ContraptionWaterSimulation.syncToPlayers(lvl, e)
                }
            }
        )
        NeoForge.EVENT_BUS.addListener(
            Consumer { event: EntityLeaveLevelEvent ->
                val e = event.entity
                val id = if (e is AbstractContraptionEntity) e.id else return@Consumer
                if (e.level() !is ServerLevel) return@Consumer
                forget(id)
                tracked[e.level().dimension()]?.remove(id)
            }
        )
    }

    // entity ids of slide-carrying contraptions in a level (from the live tracker)
    fun carriersIn(level: ServerLevel): Set<Int> =
        tracked[level.dimension()]?.toSet() ?: emptySet()

    // Sweep stale carriers after the server has finished the level's slide sessions.
    fun prune(level: ServerLevel) {
        val ids = tracked[level.dimension()] ?: return
        val it = ids.iterator()
        while (it.hasNext()) {
            val id = it.next()
            val cp = level.getEntity(id) as? AbstractContraptionEntity
            if (cp == null || cp.isRemoved || !carriesSlides(cp)) {
                it.remove()
                forget(id)
            } else remember(cp)
        }
        if (ids.isEmpty()) tracked.remove(level.dimension())
    }

    internal fun unload(level: ServerLevel) {
        for (id in tracked.remove(level.dimension()) ?: return) {
            forget(id)
        }
    }

    fun invalidatePose() {
        previous.clear()
        tracked.clear()
    }
}

// access over a contraption, local coords are contraption block positions
class ContraptionSlideSpaceAccess(
    override val level: ServerLevel,
    val entity: AbstractContraptionEntity
) : SlideSpaceAccess {

    override val space: SlideSpace = SlideSpace.Contraption(entity.id)

    // decoded anchor BEs in contraption-local coordinates
    private val anchors: Map<BlockPos, WaterslideAnchorBlockEntity> by lazy {
        ContraptionSlideSpaces.decode(entity)
    }

    // Use the same transform as Create applies to points. An oriented
    // carriage combines initial yaw, pitch and current yaw.
    // Directions never receive the anchor translation.
    override fun toWorldNormal(local: Vec3) = entity.applyRotation(local, 1f).normalize()
    override fun worldNormalToLocal(world: Vec3) = entity.reverseRotation(world, 1f)
    override fun worldVector(p: Vec3, v: Vec3) = entity.applyRotation(v, 1f)
    override fun localVector(pWorld: Vec3, v: Vec3) = entity.reverseRotation(v, 1f)

    override fun toWorld(local: Vec3): Vec3 = entity.toGlobalVector(local, 1.0f)

    override fun worldToLocal(world: Vec3): Vec3 = entity.toLocalVector(world, 1.0f)

    override fun getBlockEntity(pos: BlockPos): BlockEntity? = anchors[pos.immutable()]

    // local positions of every mounted slide anchor
    fun anchorPositions(): Set<BlockPos> = anchors.keys

    override fun getBlockState(pos: BlockPos): BlockState =
        entity.contraption?.blocks?.get(pos)?.state() ?: Blocks.AIR.defaultBlockState()

    override fun localGravity() = worldNormalToLocal(Vec3(0.0, -32.0, 0.0))

    // Partial tick zero normally interpolates the rotation only. The
    // final argument selects Create's previous anchor for translation.
    fun previousToWorld(local: Vec3): Vec3 {
        if (entity.isPrevPosInvalid) return toWorld(local)
        return ContraptionSlideSpaces.previousPose(entity)?.toWorld(local) ?: entity.toGlobalVector(local, 0f, true)
    }

    fun previousWorldToLocal(world: Vec3): Vec3 {
        if (entity.isPrevPosInvalid) return worldToLocal(world)
        return ContraptionSlideSpaces.previousPose(entity)?.toLocal(world) ?: entity.toLocalVector(world, 0f, true)
    }

    override fun worldVelocityAt(localPos: Vec3): Vec3 =
        toWorld(localPos).subtract(previousToWorld(localPos)).scale(20.0)
}
