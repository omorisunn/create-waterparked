package net.omori_sunny.create_waterparked.client.micro

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.createmod.catnip.animation.AnimationTickHolder
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.client.Minecraft
import net.minecraft.client.ParticleStatus
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import net.omori_sunny.create_waterparked.content.parkwork.BucketMotion
import net.omori_sunny.create_waterparked.content.parkwork.WaterFixture
import net.omori_sunny.create_waterparked.network.MicroStatePayload.Visual
import net.omori_sunny.create_waterparked.client.fluids.ClientFluidVisualResolver
import net.omori_sunny.create_waterparked.client.parkwork.FixtureVisuals
import net.omori_sunny.create_waterparked.client.parkwork.ParkworkClient
import net.omori_sunny.create_waterparked.client.parkwork.WaterRibbons
import net.omori_sunny.create_waterparked.client.parkwork.WhirlpoolFoam
import net.omori_sunny.create_waterparked.content.current.CurrentMotion
import net.omori_sunny.create_waterparked.client.ponder.ponderBuffers
import net.omori_sunny.create_waterparked.client.water.render.WaterFlecks
import net.omori_sunny.create_waterparked.game.flow.api.ClientFluidVisual
import net.omori_sunny.create_waterparked.game.water.micro.stack
import net.omori_sunny.create_waterparked.game.water.micro.startsDraining

/** Include every point of a clipped stream and the complete host, even on a dry frame. */
internal fun microRenderBounds(pos: BlockPos, frames: Array<MicroWaterparkBlockEntity.Frame?>): AABB {
    val block = AABB(pos)
    var minX = block.minX; var minY = block.minY; var minZ = block.minZ
    var maxX = block.maxX; var maxY = block.maxY; var maxZ = block.maxZ
    for (slot in frames.indices) {
        val frame = frames[slot] ?: continue
        val path = frame.state.path
        val fixture = frame.fixtureMotion?.fixture
        if ((fixture == WaterFixture.SWEEPER_JET || fixture == WaterFixture.WHIRLPOOL_JET) && path.size >= 2) {
            val cx = (slot%3+.5)/3
            val cz = (slot/3%3+.5)/3
            val r = if (fixture == WaterFixture.WHIRLPOOL_JET) CurrentMotion.Orbit.MICRO.edge
                else kotlin.math.hypot(path.last().x/3-cx,path.last().z/3-cz)
            minX = minOf(minX,pos.x+cx-r)
            maxX = maxOf(maxX,pos.x+cx+r)
            minZ = minOf(minZ,pos.z+cz-r)
            maxZ = maxOf(maxZ,pos.z+cz+r)
        }
        for (i in path.indices) {
            val p = path[i]
            val x = pos.x+p.x/3; val y = pos.y+p.y/3; val z = pos.z+p.z/3
            minX = minOf(minX,x); minY = minOf(minY,y); minZ = minOf(minZ,z)
            maxX = maxOf(maxX,x); maxY = maxOf(maxY,y); maxZ = maxOf(maxZ,z)
        }
    }
    return AABB(minX-.25,minY-.25,minZ-.25,maxX+.25,maxY+.25,maxZ+.25)
}

/** A mixed host only needs a second traversal when an actual mesh requested
 * translucent water. The two passes see the same shells, beams and surfaces. */
internal class MicroWaterPass(private val solid: Boolean, private val translucent: Boolean) {
    var pending = false
        private set
    private var visuals: MutableMap<FluidKey, ClientFluidVisual>? = null

    fun draws(cutout: Boolean): Boolean {
        if (cutout) return solid
        if (!translucent) pending = true
        return translucent
    }

    fun visual(key: FluidKey): ClientFluidVisual {
        val cache = visuals ?: hashMapOf<FluidKey,ClientFluidVisual>().also { visuals = it }
        return cache.getOrPut(key) { ClientFluidVisualResolver.resolve(key.stack(1)) }
    }
}

class MicroWaterparkRenderer : BlockEntityRenderer<MicroWaterparkBlockEntity> {
    // A visible curtain may start in a different render section. Use layout, not transient flow.
    override fun shouldRenderOffScreen(be: MicroWaterparkBlockEntity): Boolean {
        be.grid.each { _,cell -> if (cell.part == FLUME_SPILLWAY) return true }
        return false
    }

    override fun getRenderBoundingBox(be: MicroWaterparkBlockEntity) = microRenderBounds(be.blockPos,be.frames)
    override fun getViewDistance() = 128
    override fun render(be: MicroWaterparkBlockEntity, partial: Float, stack: PoseStack, buffers: MultiBufferSource,
                        light: Int, overlay: Int) {
        val world = be.level ?: return
        val defer = ParkworkClient.shouldDeferWorldWater(world)
        val pending = drawPass(be, partial, stack, ponderBuffers(world, buffers), light, overlay, drawSolid = true, drawTranslucent = !defer,
            translucentType = RenderType.entityTranslucent(TextureAtlas.LOCATION_BLOCKS))
        if (pending) deferred[be] = Deferred(light, overlay)
    }

    companion object {
        private data class Deferred(val light: Int, val overlay: Int)
        private val deferred = linkedMapOf<MicroWaterparkBlockEntity, Deferred>()

        internal fun clearDeferredWater() {
            deferred.clear()
        }

        internal fun renderDeferredWater(stack: PoseStack, buffers: MultiBufferSource, camera: Vec3, partial: Float) {
            if (deferred.isEmpty()) return
            val level = Minecraft.getInstance().level ?: return clearDeferredWater()
            for ((be, info) in deferred) {
                if (be.isRemoved || be.level !== level) continue
                val pos = be.blockPos
                stack.pushPose()
                stack.translate(pos.x - camera.x, pos.y - camera.y, pos.z - camera.z)
                drawPass(be, partial, stack, buffers, info.light, info.overlay, drawSolid = false, drawTranslucent = true,
                    translucentType = WaterRibbons.TRANSLUCENT_COLOR_ONLY)
                stack.popPose()
            }
            clearDeferredWater()
        }

        private fun drawPass(be: MicroWaterparkBlockEntity, partial: Float, stack: PoseStack, buffers: MultiBufferSource,
                             light: Int, overlay: Int, drawSolid: Boolean, drawTranslucent: Boolean, translucentType: RenderType): Boolean {
            val world = be.level ?: return false
            val mc = Minecraft.getInstance()
        val scene = world is PonderLevel
        val pos = be.blockPos
        val distanceSq = if (scene) .0 else mc.gameRenderer.mainCamera.position.distanceToSqr(pos.x+.5,pos.y+.5,pos.z+.5)
        val time = if (scene) AnimationTickHolder.getRenderTime(world).toDouble() else world.gameTime.toDouble()+partial
        val pass = MicroWaterPass(drawSolid,drawTranslucent)
        val detailed = distanceSq <= 24*24
        val near = distanceSq <= 32*32
        val inRange = distanceSq <= 48*48
        fun model(name: String) {
            mc.blockRenderer.modelRenderer.renderModel(stack.last(),
                buffers.getBuffer(RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS)), be.blockState,
                MicroPartialModels[name], 1f, 1f, 1f, light, overlay)
        }
        fun shell(name: String, face: MicroFace) {
            stack.pushPose()
            stack.mulPose(MicroPartialModels.rotation(face))
            stack.translate(-.5f, -.5f, -.5f)
            model(name)
            stack.popPose()
        }
        fun isCutout(key: FluidKey, flow: Boolean = false, core: Boolean = false) =
            !core && key === PlainWater && (if (flow) MicroClientSetup.streamsCutout else MicroClientSetup.surfacesCutout)
        fun buildMesh(key: FluidKey, flow: Boolean, cutout: Boolean): MicroWaterMesh {
            val visual = if (cutout) null else pass.visual(key)
            return MicroWaterMesh(stack.last(),buffers,light,overlay,-1,cutout,flow,visual=visual,plainWater=key === PlainWater,
                translucentType=translucentType)
        }
        fun mesh(key: FluidKey, flow: Boolean = false, core: Boolean = false): MicroWaterMesh? {
            val cutout = isCutout(key, flow, core)
            if (!pass.draws(cutout)) return null
            return buildMesh(key,flow,cutout)
        }
        fun stream(slot: Int,c: MicroCell,frame: MicroWaterparkBlockEntity.Frame?,edges: IntRange?,curtain: WaterFlecks.Curtain?) {
            val v = frame?.state ?: return
            val key = v.pathFluid ?: return
            if (!inRange || v.path.size < 2 || frame.ringStreams?.isEmpty() == true) return
            if (near && c.part == WHIRLPOOL_JET && world === mc.level && v.paid &&
                key === PlainWater && pass.draws(false)) {
                val site = be.whirlpool(slot)
                val water = WaterRibbons(stack.last(),buffers,light,overlay,-1,time,translucentType)
                WhirlpoolFoam.render(world,site,frame.fixtureMotion,distanceSq,water) {
                    site.microImpact(world,v.path.last(),true)
                }
            }
            val cutout = isCutout(key,flow = true)
            if (pass.draws(cutout)) {
                stack.pushPose()
                if (c.part == SWEEPER_JET) {
                    val correction = frame.fixtureMotion?.sweepCorrection(time) ?: .0
                    // Paths are relative to the entire host, not the slot.
                    val cx = (slot%3+.5)/3
                    val cz = (slot/3%3+.5)/3
                    stack.translate(cx,.0,cz)
                    stack.mulPose(Axis.YP.rotationDegrees(correction.toFloat()))
                    stack.translate(-cx,.0,-cz)
                }
                stack.scale(1f/48,1f/48,1f/48)
                val water = buildMesh(key,true,cutout)
                val shower = near && c.part == SHOWERHEAD
                val sheet = if (c.part == FLUME_SPILLWAY || c.part == FLUME || c.part == WAVE_MAKER ||
                    c.part.fixture?.overhead == true) c.face else null
                val width = when {
                    edges != null -> (edges.last-edges.first).toDouble()
                    c.part == DRENCH_TANK -> 12.0
                    c.part == TIMED_CURTAIN -> 15.5
                    c.part == ROCKING_TROUGH -> 3.5
                    c.part == BALL_SPOUT || c.part == POLO_GOAL -> 4.0
                    c.part == DIVING_PLATFORM -> 2.5
                    c.part == SURF_PAD -> 3.0
                    sheet != null -> 8.0
                    shower -> .72
                    c.part == PULSE_GEYSER -> 4.0
                    c.part.fixture != null -> 2.0
                    else -> 1.25
                }
                val shift = if (edges == null) 0.0 else (edges.first+edges.last)*.5-8
                val offset = Vec3(-c.face.dz*shift,0.0,c.face.dx*shift)
                val straightUp = c.straightUp
                val taps = frame.ringStreams
                if (taps != null) {
                    for (i in taps.indices) water.stream(taps[i],width,time,offset,null,near)
                } else water.stream(v.path,width,time,offset,sheet,near || straightUp,edges,curtain,c.part.fixture)
                if (shower) for (d in MicroFace.entries) if (d.dy == 0)
                    water.stream(v.path,width,time,Vec3(d.dx*2.7,0.0,d.dz*2.7),null,true)
                stack.popPose()
            }
            if (drawSolid && !scene && detailed) MicroParticles.track(be)
        }
        be.grid.each { i,c ->
            val frame = be.frames[i]
            val fixture = c.part.fixture
            val drawFixture = drawSolid && fixture != null && detailed
            if (frame == null && !scene && c.part != CREATIVE_PUMP && !drawFixture) return@each
            val v = frame?.state
            val content = v?.content
            val surfaceFluid = if (inRange && v != null && v.water > 0) content else null
            // Baked shells need no per-cell pose. Spray is in host space, even
            // when the emitting nozzle or pipe has no visible local geometry.
            val needsPose = drawFixture || scene && drawSolid || when (c.part) {
                COPPER_PIPE, SHOWERHEAD, FOUNTAIN_NOZZLE, BRIDGE_SPOUT, SWITCH_SPOUT,
                PULSE_GEYSER, INDEX_SPRINKLER, RAFT_ARCH, DRENCH_TANK, ROCKING_TROUGH, TIMED_CURTAIN, SURF_PAD, SPRAY_RING, DIVING_PLATFORM, BALL_SPOUT, LIFT_PLATFORM, WHIRLPOOL_JET, WAVE_MAKER, POLO_GOAL, SWEEPER_JET, WATER_CANNON, BUBBLE_LIFT, MOORING_JET -> false
                BRASS_PUMP, COPPER_VALVE, SPLASH_WHEEL, FLUID_PORT -> drawSolid
                GLASS_PIPE -> near && surfaceFluid != null
                FLUME, RETURN_DRAIN -> surfaceFluid != null
                TIPPING_BUCKET, CREATIVE_PUMP, FLUME_SPILLWAY -> true
            }
            if (!needsPose) {
                stream(i,c,frame,null,null)
                return@each
            }
            val fill = if (v == null) 0.0 else (v.water.toDouble()/c.part.capacity).coerceIn(0.0,1.0)
            val angle = when {
                frame == null -> 0.0
                c.part == TIPPING_BUCKET -> tilt(frame.state,time,fill)
                else -> frame.angleAt(time)
            }
            stack.pushPose()
            stack.translate(i%3/3.0,i/9/3.0,i/3%3/3.0)
            stack.scale(1f/3,1f/3,1f/3)
            stack.translate(.5f,.5f,.5f)
            // Ponder's section mesh has no LAYOUT model data. Only the seed NBT lacks links;
            // once the exhibit has drawn, zero is an intentional disconnection.
            var links = be.connections[i]
            if (scene && drawSolid) {
                if (be.revision == 0 && links == 0 && (c.part == COPPER_PIPE || c.part == FLUME || c.part == FLUME_SPILLWAY)) {
                    val here = MicroCoord(be.blockPos.asLong(), i)
                    links = c.connectionMask(here) { next ->
                        val other = if (next.host == here.host) be
                            else world.getBlockEntity(BlockPos.of(next.host)) as? MicroWaterparkBlockEntity
                        other?.grid?.get(next.index)
                    }
                }
                c.part.forEachShell(c.face, links, ::shell)
            }
            val edges = if (c.part == FLUME_SPILLWAY) {
                val right = MicroSpillway.right(c.face); val joins = MicroSpillway.seams(links)
                MicroSpillwayGeometry.edges(joins and right.back.bit != 0,joins and right.bit != 0)
            } else null
            if (c.part != FLUME) stack.mulPose(MicroPartialModels.rotation(c.face))
            if (drawSolid && c.part == CREATIVE_PUMP) {
                stack.pushPose()
                stack.mulPose(Axis.ZP.rotationDegrees(angle.toFloat())); stack.translate(-.5,-.5,-.5)
                model("creative_pump_rotor")
                stack.popPose()
            }
            if (c.part == COPPER_VALVE) {
                val valve = if (frame != null) frame.valveAt(time) else if (c.open) 0.0 else 90.0
                stack.translate(0f,.25f,0f); stack.mulPose(Axis.YP.rotationDegrees(valve.toFloat())); stack.translate(0f,-.25f,0f)
            } else if (c.part == BRASS_PUMP || c.part == SPLASH_WHEEL || c.part == TIPPING_BUCKET)
                stack.mulPose(Axis.XP.rotationDegrees(angle.toFloat()))
            stack.translate(-.5f,-.5f,-.5f)
            val moving = if (!drawSolid) null else when (c.part) {
                BRASS_PUMP -> "pump_rotor"; COPPER_VALVE -> "valve_handle"
                TIPPING_BUCKET -> "bucket_drum"; SPLASH_WHEEL -> "wheel_rotor"; else -> null
            }
            if (moving != null) model(moving)
            if (drawFixture) FixtureVisuals.draw(be.blockState,fixture,0,frame?.fixtureMotion,
                time,stack,buffers,light,overlay)
            stack.scale(1f/16,1f/16,1f/16)
            if (c.part == CREATIVE_PUMP) (if (v == null) c.selected else v.selected)?.let { mesh(it,core=true)?.core(5.0) }
            if (drawSolid && c.part == FLUID_PORT) MicroWaterMesh(stack.last(),buffers,light,overlay,when {
                c.face.centerIndex != i -> 0x686868; c.mode -> 0xff9a38; else -> 0x42fcff
            },true).arrow(c.mode)
            val curtain = if (edges != null && (v?.pathFluid ?: content) === PlainWater) {
                val at=MicroCoord(be.blockPos.asLong(),i)
                WaterFlecks.Curtain(at.z*c.face.dx-at.x*c.face.dz,time)
            } else null
            if (inRange && edges != null) {
                (v?.pathFluid ?: content)?.let { key ->
                    mesh(key)?.spillway(edges,if (v?.pathFluid != null) 3.5 else 2.03+5.5*fill,curtain)
                }
            }
            if (surfaceFluid != null) when (c.part) {
                FLUME -> {
                    val water = mesh(surfaceFluid)
                    if (water != null) {
                    val y = 2.03+5.5*fill
                    water.surface(y,2.03,13.97)
                    for (d in MicroFace.entries) if (d.dy == 0 && be.connections[i] and d.bit != 0) {
                        val n = MicroCoord(be.blockPos.asLong(),i).next(d)
                        val other = if (n.host == be.blockPos.asLong()) be else world.getBlockEntity(BlockPos.of(n.host)) as? MicroWaterparkBlockEntity
                        val amount = other?.frames?.get(n.index)?.state?.water ?: 0
                        val cap = other?.grid?.get(n.index)?.part?.capacity ?: 1
                        water.arm(d,y,(y+2.03+5.5*amount/cap)*.5)
                    }
                    }
                }
                GLASS_PIPE -> if (near) mesh(surfaceFluid)?.glass(fill)
                RETURN_DRAIN -> mesh(surfaceFluid)?.surface(2.03+3.9*fill,2.03,13.97)
                else -> Unit
            }
            stack.popPose()
            if (c.part == TIPPING_BUCKET) {
                if (!inRange || v == null) return@each
                val flow = MicroBucketSheet.flow(v)
                val key = flow ?: content ?: return@each
                stack.pushPose(); stack.scale(1f/3,1f/3,1f/3)
                mesh(key,flow = flow != null)?.let { water ->
                    val path = if (flow != null) v.path else emptyList()
                    MicroBucketSheet.draw(i,c.face,angle,fill,path,time,water.bucketSink(time, key === PlainWater && flow != null))
                }
                stack.popPose()
                if (flow != null && drawSolid && !scene && detailed) MicroParticles.track(be)
                return@each
            }
            stream(i,c,frame,edges,curtain)
        }
        return pass.pending
        }
        private fun tilt(v: Visual,time: Double,fill: Double): Double {
            val loaded = -12*fill*fill
            val stop = -110.0
            fun swing() = BucketMotion.bounce((time-v.since)/v.phase.duration)
            return when (v.phase) {
                BucketPhase.FILL -> loaded
                BucketPhase.TIP -> loaded+(stop-loaded)*swing()
                BucketPhase.DUMP -> stop
                BucketPhase.RETURN -> stop*(1-swing())
            }
        }
    }
}

object MicroParticles {
    private val visible = linkedSetOf<MicroWaterparkBlockEntity>()
    private val bursts = mutableMapOf<MicroCoord,Long>()
    private const val BURST_WINDOW = 20L
    fun track(be: MicroWaterparkBlockEntity) { visible.add(be) }
    fun clear() { visible.clear(); bursts.clear() }

    private fun beginBurst(key: MicroCoord, time: Long, now: Long): Boolean {
        // Snapshots can re-date the same debit. Remember it longer than DUMP but less than one cycle.
        if (now-time > BucketPhase.DUMP.duration || key in bursts) return false
        bursts[key] = time
        return true
    }

    fun tick(event: ClientTickEvent.Post) {
        val mc = Minecraft.getInstance()
        val level = mc.level ?: return clear()
        if (mc.isPaused) { visible.clear(); return }
        if (bursts.isNotEmpty()) bursts.values.removeIf { level.gameTime-it > BURST_WINDOW }
        if (visible.isEmpty()) return
        if (mc.options.particles().get() == ParticleStatus.MINIMAL) { visible.clear(); return }
        val camera = mc.gameRenderer.mainCamera.position
        var left = 96
        for (be in visible) {
            if (left == 0) break
            if (be.isRemoved || be.level !== level) continue
            val base = be.blockPos
            var local = 6
            for ((i,frame) in be.frames.withIndex()) {
                if (left == 0) break
                val v = frame?.state ?: continue
                if (!v.paid || v.pathFluid !== PlainWater) continue
                // The UP bit distinguishes a real impact from a straight jet's free apex.
                val cell = be.grid[i] ?: continue
                if (cell.part == BUBBLE_LIFT) {
                    if (local > 0 && base.distToLowCornerSqr(camera.x,camera.y,camera.z) <= 24*24) {
                        val count = be.bubble(i).particles(level,minOf(local,left))
                        left -= count
                        local -= count
                    }
                    continue
                }
                if (cell.part == PULSE_GEYSER) {
                    val start = v.path.firstOrNull() ?: continue
                    val nozzle = Vec3(base.x+start.x/3,base.y+start.y/3,base.z+start.z/3)
                    left -= FixtureVisuals.burst(level,nozzle,0,frame.fixtureMotion,left)
                    if (left == 0) break
                }
                if (cell.straightUp && v.flowMask and MicroFace.U.bit == 0) continue
                val first = v.phase.startsDraining(v.paid,frame.time-v.since)
                if (local == 0 && !first) continue
                // Share the existing particle budget between paid taps only.
                val taps = frame.ringStreams
                val path = if (taps.isNullOrEmpty()) v.path else taps[(level.gameTime+i).mod(taps.size)]
                val p = path.lastOrNull() ?: continue
                val x = base.x+p.x/3; val y = base.y+p.y/3; val z = base.z+p.z/3
                if (camera.distanceToSqr(x,y,z) > 24*24) continue
                val burst = first && beginBurst(MicroCoord(base.asLong(),i),frame.time,level.gameTime)
                val count = minOf(left,if (burst) 18 else minOf(local,2))
                left -= count; local = (local-count).coerceAtLeast(0)
                repeat(count) {
                    val r = level.random
                    level.addParticle(ParticleTypes.SPLASH,x+(r.nextDouble()-.5)*.14,y,z+(r.nextDouble()-.5)*.14,
                        0.0,if (burst) .18 else .06,0.0)
                }
            }
        }
        visible.clear()
    }
}
