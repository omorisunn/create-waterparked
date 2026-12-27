package net.omori_sunny.create_waterparked.client.micro

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.createmod.catnip.animation.AnimationTickHolder
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.client.Minecraft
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
import net.omori_sunny.create_waterparked.network.MicroStatePayload.Visual
import net.omori_sunny.create_waterparked.client.fluids.ClientFluidVisualResolver
import net.omori_sunny.create_waterparked.client.parkwork.ParkworkClient
import net.omori_sunny.create_waterparked.client.parkwork.WaterRibbons
import net.omori_sunny.create_waterparked.client.ponder.ponderBuffers
import net.omori_sunny.create_waterparked.client.water.render.WaterFlecks
import net.omori_sunny.create_waterparked.game.flow.api.ClientFluidVisual
import net.omori_sunny.create_waterparked.game.water.micro.stack
import net.omori_sunny.create_waterparked.game.water.micro.startsDraining

class MicroWaterparkRenderer : BlockEntityRenderer<MicroWaterparkBlockEntity> {
    // A visible curtain may start in a different render section. Use layout, not transient flow.
    override fun shouldRenderOffScreen(be: MicroWaterparkBlockEntity) = (0..26).any { be.grid[it]?.part == FLUME_SPILLWAY }

    override fun getRenderBoundingBox(be: MicroWaterparkBlockEntity): AABB {
        val base = Vec3.atLowerCornerOf(be.blockPos)
        var box = AABB(be.blockPos)
        for (frame in be.frames) for (p in frame?.state?.path.orEmpty()) {
            val point = base.add(p.x/3,p.y/3,p.z/3)
            box = box.minmax(AABB(point,point))
        }
        return box.inflate(.25)
    }
    override fun getViewDistance() = 128
    override fun render(be: MicroWaterparkBlockEntity, partial: Float, stack: PoseStack, buffers: MultiBufferSource,
                        light: Int, overlay: Int) {
        val world = be.level ?: return
        val defer = ParkworkClient.shouldDeferWorldWater(world)
        drawPass(be, partial, stack, ponderBuffers(world, buffers), light, overlay, drawSolid = true, drawTranslucent = !defer,
            translucentType = RenderType.entityTranslucent(TextureAtlas.LOCATION_BLOCKS))
        if (defer) deferred[be] = Deferred(light, overlay)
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
                             light: Int, overlay: Int, drawSolid: Boolean, drawTranslucent: Boolean, translucentType: RenderType) {
            val world = be.level ?: return
            val mc = Minecraft.getInstance()
        val scene = world is PonderLevel
        val distance = if (scene) 0.0 else mc.gameRenderer.mainCamera.position.distanceTo(Vec3.atCenterOf(be.blockPos))
        val time = if (scene) AnimationTickHolder.getRenderTime(world).toDouble() else world.gameTime.toDouble()+partial
        val visuals = mutableMapOf<FluidKey,ClientFluidVisual>()
        val near = distance <= 32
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
        fun mesh(key: FluidKey, flow: Boolean = false, core: Boolean = false): MicroWaterMesh? {
            val cutout = isCutout(key, flow, core)
            if (cutout && !drawSolid || !cutout && !drawTranslucent) return null
            val visual = visuals.getOrPut(key) { ClientFluidVisualResolver.resolve(key.stack(1)) }
            return MicroWaterMesh(stack.last(),buffers,light,overlay,-1,cutout,flow,visual=if (cutout) null else visual,
                translucentType=translucentType)
        }
        be.grid.each { i,c ->
            val frame = be.frames[i]
            if (frame == null && !scene && c.part != CREATIVE_PUMP) return@each
            val v = frame?.state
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
            stack.scale(1f/16,1f/16,1f/16)
            if (c.part == CREATIVE_PUMP) (if (v == null) c.selected else v.selected)?.let { mesh(it,core=true)?.core(5.0) }
            if (drawSolid && c.part == FLUID_PORT) MicroWaterMesh(stack.last(),buffers,light,overlay,when {
                c.face.centerIndex != i -> 0x686868; c.mode -> 0xff9a38; else -> 0x42fcff
            },true).arrow(c.mode)
            val content = v?.content
            val curtain = if (edges != null && (v?.pathFluid ?: content) === PlainWater) {
                val at=MicroCoord(be.blockPos.asLong(),i)
                WaterFlecks.Curtain(at.z*c.face.dx-at.x*c.face.dz,time)
            } else null
            if (distance <= 48 && edges != null) {
                (v?.pathFluid ?: content)?.let { key ->
                    mesh(key)?.spillway(edges,if (v?.pathFluid != null) 3.5 else 2.03+5.5*fill,curtain)
                }
            }
            if (distance <= 48 && fill > 0 && content != null) when (c.part) {
                FLUME -> {
                    val water = mesh(content)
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
                GLASS_PIPE -> if (near) mesh(content)?.glass(fill)
                RETURN_DRAIN -> mesh(content)?.surface(2.03+3.9*fill,2.03,13.97)
                else -> Unit
            }
            stack.popPose()
            if (c.part == TIPPING_BUCKET) {
                if (distance > 48 || v == null) return@each
                val flow = MicroBucketSheet.flow(v)
                val key = flow ?: content ?: return@each
                stack.pushPose(); stack.scale(1f/3,1f/3,1f/3)
                mesh(key,flow = flow != null)?.let { water ->
                    val path = if (flow != null) v.path else emptyList()
                    MicroBucketSheet.draw(i,c.face,angle,fill,path,time,water.bucketSink(time, key === PlainWater && flow != null))
                }
                stack.popPose()
                if (flow != null && drawSolid && !scene && distance <= 24) MicroParticles.track(be)
                return@each
            }
            if (distance <= 48 && v?.pathFluid != null && v.path.size >= 2) {
                val water = run {
                    stack.pushPose(); stack.scale(1f/48,1f/48,1f/48)
                    mesh(v.pathFluid,flow = true).also { if (it == null) stack.popPose() }
                }
                if (water != null) {
                    val shower = near && c.part == SHOWERHEAD
                    val sheet = if (c.part == FLUME_SPILLWAY || c.part == FLUME) c.face else null
                    val width = if (edges != null) (edges.last-edges.first).toDouble() else if (sheet != null) 8.0 else if (shower) .72 else 1.25
                    val shift = if (edges == null) 0.0 else (edges.first+edges.last)*.5-8
                    val offset = Vec3(-c.face.dz*shift,0.0,c.face.dx*shift)
                    val straightUp = c.part == FOUNTAIN_NOZZLE && c.face == MicroFace.U
                    water.stream(v.path,width,time,offset,sheet,near || straightUp,edges,curtain)
                    if (shower) for (d in MicroFace.entries) if (d.dy == 0)
                        water.stream(v.path,width,time,Vec3(d.dx*2.7,0.0,d.dz*2.7),null,true)
                    stack.popPose()
                }
                if (drawSolid && !scene && distance <= 24) MicroParticles.track(be)
            }
        }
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

    private fun beginBurst(key: MicroCoord, frame: MicroWaterparkBlockEntity.Frame, now: Long): Boolean {
        val v = frame.state
        if (!v.phase.startsDraining(v.paid,frame.time-v.since)) return false
        // Snapshots can re-date the same debit. Remember it longer than DUMP but less than one cycle.
        if (now-frame.time > BucketPhase.DUMP.duration || key in bursts) return false
        bursts[key] = frame.time
        return true
    }

    fun tick(event: ClientTickEvent.Post) {
        val mc = Minecraft.getInstance()
        val level = mc.level ?: return clear()
        if (mc.isPaused) return
        var left = 96
        bursts.values.removeIf { level.gameTime-it > BURST_WINDOW }
        for (be in visible) {
            if (left == 0) break
            if (be.isRemoved || be.level !== level) continue
            var local = 6
            for ((i,frame) in be.frames.withIndex()) {
                val v = frame?.state ?: continue
                if (!v.paid || v.pathFluid !== PlainWater) continue
                // The UP bit distinguishes a real impact from a straight jet's free apex.
                val cell = be.grid[i] ?: continue
                if (cell.part == FOUNTAIN_NOZZLE && cell.face == MicroFace.U && v.flowMask and MicroFace.U.bit == 0) continue
                val p = v.path.lastOrNull() ?: continue
                val at = Vec3.atLowerCornerOf(be.blockPos).add(p.x/3,p.y/3,p.z/3)
                if (at.distanceToSqr(mc.gameRenderer.mainCamera.position) > 24*24) continue
                val key = MicroCoord(be.blockPos.asLong(),i)
                val burst = beginBurst(key,frame,level.gameTime)
                val count = minOf(left,if (burst) 18 else minOf(local,2))
                left -= count; local = (local-count).coerceAtLeast(0)
                repeat(count) {
                    val r = level.random
                    level.addParticle(ParticleTypes.SPLASH,at.x+(r.nextDouble()-.5)*.14,at.y,at.z+(r.nextDouble()-.5)*.14,
                        0.0,if (burst) .18 else .06,0.0)
                }
            }
        }
        visible.clear()
    }
}
