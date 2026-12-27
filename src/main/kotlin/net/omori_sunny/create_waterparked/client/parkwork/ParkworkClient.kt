package net.omori_sunny.create_waterparked.client.parkwork

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import dev.engine_room.flywheel.lib.model.baked.PartialModel
import net.createmod.catnip.animation.AnimationTickHolder
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.*
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.EntityRenderersEvent
import net.neoforged.neoforge.client.event.ModelEvent
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.compat.IrisColorwheelCompat
import net.omori_sunny.create_waterparked.client.ponder.ponderBuffers
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.content.parkwork.WorkKind.*
import kotlin.math.abs

object ParkworkClient {
    private val moving = WorkSpec.all.filter { it.isWheel || it.kind == TIPPING_BUCKET }.associateWith {
        PartialModel.of(ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID,"block/parkwork/${it.id}_moving"))
    }
    fun register(modBus: IEventBus, gameBus: IEventBus) {
        modBus.addListener(::renderers)
        gameBus.addListener(::particles)
        registerPlacementHelpers()
    }
    fun registerPlacementHelpers() = SpillwayPlacementHelper.register()
    fun onRegisterAdditionalModels(event: ModelEvent.RegisterAdditional) {
        SpillwayModel.register(event); BasinModel.register(event)
    }
    fun onModifyBakingResult(event: ModelEvent.ModifyBakingResult) {
        SpillwayModel.bake(event); BasinModel.bake(event)
    }
    private fun renderers(event: EntityRenderersEvent.RegisterRenderers) {
        event.registerBlockEntityRenderer(ParkworkRegistry.cellEntity.get()) { SpillwayRenderer() }
        event.registerBlockEntityRenderer(ParkworkRegistry.machine.get()) { Renderer<ParkworkBlockEntity>() }
        event.registerBlockEntityRenderer(ParkworkRegistry.wheel.get()) { Renderer<WheelEntity>() }
    }
    private val visible = linkedSetOf<BlockEntity>()
    private data class Deferred(val light: Int, val overlay: Int)
    private val deferredSpillways = linkedMapOf<BlockEntity, Deferred>()
    private val deferredMachines = linkedMapOf<BlockEntity, Deferred>()

    internal fun shouldDeferWorldWater(level: Level): Boolean =
        level === Minecraft.getInstance().level &&
            !Minecraft.useShaderTransparency() &&
            !IrisColorwheelCompat.shadersInUse()

    internal fun deferSpillway(be: BlockEntity, light: Int, overlay: Int) {
        deferredSpillways[be] = Deferred(light, overlay)
    }

    private fun deferMachine(be: BlockEntity, light: Int, overlay: Int) {
        deferredMachines[be] = Deferred(light, overlay)
    }

    internal fun clearDeferredWater() {
        deferredSpillways.clear()
        deferredMachines.clear()
    }

    internal fun renderDeferredWater(poses: PoseStack, buffers: MultiBufferSource, camera: Vec3, partial: Float) {
        if (deferredSpillways.isEmpty() && deferredMachines.isEmpty()) return
        val level = Minecraft.getInstance().level ?: return clearDeferredWater()
        for ((be, info) in deferredSpillways) {
            if (be.isRemoved || be.level !== level) continue
            val pos = be.blockPos
            poses.pushPose()
            poses.translate(pos.x - camera.x, pos.y - camera.y, pos.z - camera.z)
            SpillwayRenderer.draw(be, partial, poses, buffers, info.light, info.overlay, WaterRibbons.TRANSLUCENT_COLOR_ONLY)
            poses.popPose()
        }
        for ((be, info) in deferredMachines) {
            if (be.isRemoved || be.level !== level) continue
            val host = be as? WorkHost ?: continue
            val pos = be.blockPos
            poses.pushPose()
            poses.translate(pos.x - camera.x, pos.y - camera.y, pos.z - camera.z)
            drawMachineWater(be, host, level, partial, poses, buffers, info.light, info.overlay, camera, WaterRibbons.TRANSLUCENT_COLOR_ONLY)
            poses.popPose()
        }
        clearDeferredWater()
    }

    private fun drawMachineWater(
        be: BlockEntity,
        host: WorkHost,
        level: Level,
        partial: Float,
        poses: PoseStack,
        buffers: MultiBufferSource,
        light: Int,
        overlay: Int,
        camera: Vec3,
        renderType: RenderType
    ) {
        val w = host.work; val spec = w.spec
        val dist = if (level is PonderLevel) 0.0 else if (spec.basin)
            w.cycle.layout!!.basinBox(w.facing).move(be.blockPos).distanceToSqr(camera) else camera.distanceToSqr(Vec3.atCenterOf(be.blockPos))
        if (dist > 80 * 80 || w.ends.isEmpty() && w.cycle.water == 0) return
        if (spec.basin) {
            val layout = w.cycle.layout!!
            val box = layout.waterBox(w.facing,w.spill!!.joins,w.cycle.water) ?: return
            val pose = poses.last()
            val color = BiomeColors.getAverageWaterColor(level,be.blockPos)
            if (!spec.flume) {
                val now=if (level is PonderLevel) AnimationTickHolder.getRenderTime(level).toDouble() else level.gameTime+partial.toDouble()
                WaterRibbons(pose,buffers,light,overlay,color,now,renderType).drain(spec,box,w.cycle.water.toDouble()/layout.capacity)
                return
            }
            val out = buffers.getBuffer(renderType)
            val still = Minecraft.getInstance().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS)
                .apply(ResourceLocation.withDefaultNamespace("block/water_still"))
            // Clip each tile at the actual wall, including open seams at neighbouring roots.
            for (tile in layout.tiles) {
                val cell=tile.offset(w.facing.turn)
                val x0 = maxOf(box.minX,cell.x.toDouble()); val x1 = minOf(box.maxX,cell.x+1.0)
                val z0 = maxOf(box.minZ,cell.z.toDouble()); val z1 = minOf(box.maxZ,cell.z+1.0)
                fun vertex(x: Double,z: Double) {
                    val u = (x-cell.x).toFloat().coerceIn(.001f,.999f)
                    val v = (z-cell.z).toFloat().coerceIn(.001f,.999f)
                    out.addVertex(pose,x.toFloat(),box.maxY.toFloat(),z.toFloat())
                        .setColor(color shr 16 and 255,color shr 8 and 255,color and 255,192)
                        .setUv(still.getU(u),still.getV(v)).setOverlay(overlay).setLight(light)
                        .setNormal(pose,0f,1f,0f)
                }
                vertex(x0,z0); vertex(x0,z1); vertex(x1,z1); vertex(x1,z0)
            }
            return
        }
        val now = if (level is PonderLevel) AnimationTickHolder.getRenderTime(level).toDouble() else level.gameTime + partial.toDouble()
        val face = be.blockState.getValue(HORIZONTAL_FACING)
        val angle = if (spec.isWheel) w.angleAt(now) else tilt(w, now)
        val water = WaterRibbons(poses.last(), buffers, light, overlay, BiomeColors.getAverageWaterColor(level, be.blockPos), now, renderType)
        val fill = w.cycle.water.toDouble() / w.cycle.capacity
        if (spec.kind == TIPPING_BUCKET) {
            water.bucket(spec, face, angle, fill, w.ends)
            return
        }
        if (fill > 0 && spec.spillway) water.weir(spec, face, fill)
        val jets = spec.jetsFor(be.blockState)
        for ((i, end) in w.ends.withIndex()) if (end != 0) {
            val jet = jets[i]
            water.stream(jet, face, minOf(jet.end,abs(end) / ParkworkFlow.STEPS), dist <= 40 * 40 || jet.straightUp)
        }
    }

    private fun tilt(w: ParkworkMachine, now: Double): Double {
        val phase = w.cycle.phase
        val t = ((w.cycle.elapsed + now - w.clock) / maxOf(1, w.spec.duration(phase))).coerceIn(0.0, 1.0)
        return when (phase) {
            Phase.FILL -> 0.0
            Phase.TIP -> -90 * BucketMotion.bounce(t)
            Phase.DUMP -> -90.0
            Phase.RETURN -> -90 * (1 - BucketMotion.bounce(t))
        }
    }
    private fun particles(@Suppress("UNUSED_PARAMETER") event: ClientTickEvent.Post) {
        val mc = Minecraft.getInstance(); val level = mc.level
        if (level == null || mc.isPaused) { visible.clear(); return }
        val camera = mc.gameRenderer.mainCamera.position
        var budget = 72
        for (be in visible) {
            if (be.isRemoved || be.level !== level || budget == 0) continue
            val work = (be as WorkHost).work
            val face = be.blockState.getValue(HORIZONTAL_FACING)
            val base = Vec3.atLowerCornerOf(be.blockPos)
            val jets = work.spec.jetsFor(be.blockState)
            val n = work.spec.size.span
            val dump = work.spec.kind == TIPPING_BUCKET
            val r = level.random
            var local = if (dump) 6*n else 2*n
            for (i in work.ends.indices) {
                if (budget == 0 || local == 0) break
                val k = (i+level.gameTime.mod(jets.size))%jets.size
                val stop = work.ends[k]
                if (stop >= 0 || jets[k].straightUp && -stop/ParkworkFlow.STEPS >= jets[k].end) continue
                val p = base.add(ParkworkFlow.point(jets[k],-stop/ParkworkFlow.STEPS,face))
                if (camera.distanceToSqr(p)>32*32) continue
                repeat(minOf(budget,local,if (dump) 3 else 1)) {
                    val x = p.x+(r.nextDouble()-.5)*.18; val z = p.z+(r.nextDouble()-.5)*.18
                    level.addParticle(if (r.nextInt(5)==0) ParticleTypes.FALLING_WATER else ParticleTypes.SPLASH,
                        x,p.y+.03,z,(r.nextDouble()-.5)*.15,if (dump) .23 else .08,(r.nextDouble()-.5)*.15)
                    local--; budget--
                }
            }
            if (work.spec.isWheel && work.cycle.rpm>0 && budget>0) {
                val p = base.add(ParkworkFlow.point(jets[jets.size/2],.4,face))
                level.addParticle(ParticleTypes.SPLASH,p.x,p.y,p.z,face.stepX*.1,.18,face.stepZ*.1)
                budget--
            }
        }
        visible.clear()
    }

    private class Renderer<T> : BlockEntityRenderer<T> where T : BlockEntity, T : WorkHost {
        override fun getViewDistance() = 128
        override fun shouldRenderOffScreen(be: T) = be.work.spec.expandable
        override fun shouldRender(be: T, camera: Vec3) = if (be.level is PonderLevel) true else if (be.work.spec.expandable)
            getRenderBoundingBox(be).distanceToSqr(camera) <= viewDistance * viewDistance
        else super.shouldRender(be, camera)
        override fun getRenderBoundingBox(be: T): AABB {
            val w = be.work; val spec = w.spec; val base = Vec3.atLowerCornerOf(be.blockPos)
            if (spec.spillway) return SpillwayRenderer.bounds(be)
            if (spec.basin) return w.cycle.layout!!.basinBox(w.facing).move(be.blockPos).inflate(.05)
            val radius = .5*spec.size.span
            val center = .5
            var box = AABB(base.add(center-radius,0.0,center-radius),base.add(center+radius,spec.height/16.0,center+radius))
            val face = be.blockState.getValue(HORIZONTAL_FACING)
            val jets = spec.jetsFor(be.blockState)
            for ((i,v) in w.ends.withIndex()) {
                val jet = jets[i]
                val end = minOf(jet.end,abs(v)/ParkworkFlow.STEPS)
                val top = base.add(ParkworkFlow.point(jet,(jet.dy*.5).coerceIn(0.0,end),face))
                val bottom = base.add(ParkworkFlow.point(jet,end,face))
                box = box.minmax(AABB(top,bottom))
            }
            return box.inflate(.35)
        }
        override fun render(be: T, partial: Float, poses: PoseStack, buffers: MultiBufferSource, light: Int, overlay: Int) {
            val level = be.level ?: return
            val w = be.work; val spec = w.spec
            if (spec.spillway && w.spill?.shell!=null) {
                if (shouldDeferWorldWater(level)) deferSpillway(be,light,overlay)
                else SpillwayRenderer.draw(be,partial,poses,buffers,light,overlay)
                return
            }
            val now = if (level is PonderLevel) AnimationTickHolder.getRenderTime(level).toDouble() else level.gameTime+partial.toDouble()
            val mc = Minecraft.getInstance()
            val dist = if (level is PonderLevel) 0.0 else if (spec.basin)
                getRenderBoundingBox(be).distanceToSqr(mc.gameRenderer.mainCamera.position)
                else mc.gameRenderer.mainCamera.position.distanceToSqr(Vec3.atCenterOf(be.blockPos))
            val face = be.blockState.getValue(HORIZONTAL_FACING)
            val angle = if (spec.isWheel) w.angleAt(now) else tilt(w,now)
            val part = moving[spec]?.get()
            if (part != null) {
                poses.pushPose()
                poses.translate(.5,spec.pivot/16.0,.5)
                poses.mulPose(Axis.YP.rotationDegrees(180f-face.toYRot()))
                poses.mulPose(Axis.XP.rotationDegrees(angle.toFloat()))
                poses.translate(-.5,-spec.pivot/16.0,-.5)
                mc.blockRenderer.modelRenderer.renderModel(poses.last(),buffers.getBuffer(RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS)),
                    be.blockState,part,1f,1f,1f,light,overlay)
                poses.popPose()
            }
            if (dist>80*80 || w.ends.isEmpty() && w.cycle.water == 0) return
            if (shouldDeferWorldWater(level)) {
                deferMachine(be,light,overlay)
            } else {
                drawMachineWater(be,be,level,partial,poses,ponderBuffers(level,buffers),light,overlay,mc.gameRenderer.mainCamera.position,
                    RenderType.entityTranslucent(TextureAtlas.LOCATION_BLOCKS))
            }
            if (level === mc.level && dist<44*44 && w.ends.isNotEmpty()) visible.add(be)
        }
    }
}
