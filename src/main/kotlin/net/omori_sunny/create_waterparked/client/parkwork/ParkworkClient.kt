package net.omori_sunny.create_waterparked.client.parkwork

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import dev.engine_room.flywheel.lib.model.baked.PartialModel
import net.createmod.catnip.animation.AnimationTickHolder
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.client.Minecraft
import net.minecraft.client.ParticleStatus
import net.minecraft.client.renderer.*
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.core.BlockPos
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
import net.omori_sunny.create_waterparked.content.current.CurrentMotion
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.content.parkwork.WorkKind.*
import kotlin.math.abs

/** Only exposed vessels show stored water. A sealed, charged fixture can
 * still draw its moving part, but it has nothing for the fluid pass.
 * Keep the last paid jet even if the reservoir is already empty. */
internal fun WorkSpec.hasWaterGeometry(volume: Int, ends: IntArray): Boolean =
    ends.isNotEmpty() || volume > 0 && (basin || spillway || kind == TIPPING_BUCKET)

/** All outlets start inside the housing. X and Z move monotonically, Y
 * reaches at most one apex. Only a descending hit can draw a full foam tile. */
internal fun WorkSpec.waterRenderBounds(pos: BlockPos, face: Direction, jets: List<Jet>, ends: IntArray): AABB {
    val radius = if (kind == WHIRLPOOL_JET && ends.any { it < 0 }) CurrentMotion.Orbit.entries[size.span].edge
        else .5*size.span
    var x0 = .5-radius-.35; var z0 = x0
    var x1 = .5+radius+.35; var z1 = x1
    var y0 = -.35; var y1 = height/16.0+.35
    for (i in 0 until minOf(ends.size,jets.size)) {
        val stop = ends[i]
        if (stop == 0) continue
        val jet = jets[i]
        val end = minOf(jet.end,abs(stop.toDouble())/ParkworkFlow.STEPS)
        val tip = ParkworkFlow.point(jet,end,face)
        val margin = if (stop < 0 && !jet.straightUp && 2*end > jet.dy) .5 else .35
        if (kind == SWEEPER_JET) {
            // The clipped outlet travels through an arc, not the chord
            // connecting the last two packets. Bound it through a reversal.
            val radial = kotlin.math.hypot(tip.x-.5,tip.z-.5)+margin*1.415
            x0 = minOf(x0,.5-radial)
            z0 = minOf(z0,.5-radial)
            x1 = maxOf(x1,.5+radial)
            z1 = maxOf(z1,.5+radial)
        }
        x0 = minOf(x0,tip.x-margin); x1 = maxOf(x1,tip.x+margin)
        z0 = minOf(z0,tip.z-margin); z1 = maxOf(z1,tip.z+margin)
        y0 = minOf(y0,tip.y-.35)
        y1 = maxOf(y1,jet.height((jet.dy*.5).coerceIn(.0,end))/16+.35)
    }
    return AABB(pos.x+x0,pos.y+y0,pos.z+z0,pos.x+x1,pos.y+y1,pos.z+z1)
}

object ParkworkClient {
    private val moving = WorkSpec.all.filter { it.isWheel || it.kind == TIPPING_BUCKET }.associateWith {
        PartialModel.of(ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID,"block/parkwork/${it.id}_moving"))
    }
    fun register(modBus: IEventBus, gameBus: IEventBus) {
        FixtureVisuals.init()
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

    internal fun releaseWorld() {
        clearDeferredWater()
        visible.clear()
        JetFoam.clear()
        WhirlpoolFoam.clear()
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
        val ends = w.displayEnds(partial)
        val now = when {
            w.nozzleMotion != null -> NozzleMotion.renderTime(partial)
            level is PonderLevel -> AnimationTickHolder.getRenderTime(level).toDouble()
            else -> level.gameTime + partial.toDouble()
        }
        if (dist > 80 * 80 || !spec.hasWaterGeometry(w.cycle.water,ends)) return
        if (spec.basin) {
            val layout = w.cycle.layout!!
            val box = layout.waterBox(w.facing,w.spill!!.joins,w.cycle.water) ?: return
            val pose = poses.last()
            val color = BiomeColors.getAverageWaterColor(level,be.blockPos)
            if (!spec.flume) {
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
        val face = be.blockState.getValue(HORIZONTAL_FACING)
        // Rotate the already clipped stream and its foam as one mesh. Never
        // retrace collisions or generate an extra path on a render frame.
        val sweep = if (spec.kind == SWEEPER_JET) w.fixtureMotion?.sweepCorrection(now) ?: .0 else .0
        if (sweep != .0) {
            poses.pushPose()
            poses.translate(.5,.0,.5)
            poses.mulPose(Axis.YP.rotationDegrees(sweep.toFloat()))
            poses.translate(-.5,.0,-.5)
        }
        val water = WaterRibbons(poses.last(), buffers, light, overlay, BiomeColors.getAverageWaterColor(level, be.blockPos), now, renderType)
        val fill = w.cycle.water.toDouble() / w.cycle.capacity
        val jets = spec.jetsFor(be.blockState,w.cycle.driveCode)
        if (dist < 44*44 && ends.isNotEmpty() && level === Minecraft.getInstance().level)
            JetFoam.render(be,level,face,jets,ends,camera,water,w.nozzleMotion,now)
        val whirlpool = w.whirlpool
        if (whirlpool != null && level === Minecraft.getInstance().level)
            WhirlpoolFoam.render(level,whirlpool,w.fixtureMotion,dist,water) {
                whirlpool.impactSide(level,face,jets,w.ends) >= 0
            }
        if (spec.kind == TIPPING_BUCKET) {
            water.bucket(spec, face, tilt(w, now), fill, w.ends)
            return
        }
        if (fill > 0 && spec.spillway) water.weir(spec, face, fill)
        for ((i, end) in ends.withIndex()) if (end != 0) {
            val jet = jets[i]
            water.stream(jet, face, minOf(jet.end,abs(end) / ParkworkFlow.STEPS),
                dist <= 40 * 40 || jet.straightUp,w.nozzleMotion?.get(i))
        }
        if (sweep != .0) poses.popPose()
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
        if (level == null) return releaseWorld()
        // Jets still animate outside the particle radius and in minimal mode.
        if (!mc.isPaused && level.tickRateManager().runsNormally()) NozzleMotion.stepClock()
        if (visible.isEmpty()) return
        // Vanilla discards all three non-forced splash types at this setting.
        if (mc.isPaused || mc.options.particles().get() == ParticleStatus.MINIMAL) { visible.clear(); return }
        val camera = mc.gameRenderer.mainCamera.position
        var budget = 72
        for (be in visible) {
            if (budget == 0) break
            if (be.isRemoved || be.level !== level) continue
            val work = (be as WorkHost).work
            val state = be.blockState
            val face = state.getValue(HORIZONTAL_FACING)
            val base = be.blockPos
            val jets = work.spec.jetsFor(state,work.cycle.driveCode)
            val n = work.spec.size.span
            val dump = work.spec.kind == TIPPING_BUCKET
            val now = NozzleMotion.renderTime()
            val ends = work.displayEnds()
            if (ends.size != jets.size) continue
            val bubble = work.bubble
            if (bubble != null) {
                if (base.distToLowCornerSqr(camera.x,camera.y,camera.z) <= 32*32)
                    budget -= bubble.particles(level,budget)
                continue
            }
            val r = level.random
            var local = if (dump) 6*n else 2*n
            if (work.spec.kind == PULSE_GEYSER && base.distToLowCornerSqr(camera.x,camera.y,camera.z) <= 32*32)
                budget -= FixtureVisuals.burst(level,Vec3(base.x+.5,base.y+1.0,base.z+.5),n,work.fixtureMotion,budget)
            for (i in ends.indices) {
                if (budget == 0 || local == 0) break
                val k = (i+level.gameTime.mod(jets.size))%jets.size
                val stop = ends[k]
                val jet = jets[k]
                val t = minOf(jet.end,abs(stop)/ParkworkFlow.STEPS)
                val port = work.nozzleMotion?.get(k)
                val pressure = port?.at(now,jet,t) ?: 1.0
                if (pressure < .35) continue
                if (stop > 0 && jet.straightUp && port != null) {
                    // Only a free crest sheds droplets. Share the existing
                    // nearby particle budget with all other water effects.
                    if (t < jet.end || r.nextInt(if (port.open) 4 else 2) != 0) continue
                    val p = ParkworkFlow.point(jet,t*pressure,face)
                    val x = base.x+p.x; val y = base.y+p.y; val z = base.z+p.z
                    if (camera.distanceToSqr(x,y,z) > 24*24) continue
                    level.addParticle(ParticleTypes.SPLASH,x,y,z,(r.nextDouble()-.5)*.22,.0,(r.nextDouble()-.5)*.22)
                    local--; budget--
                    continue
                }
                if (stop >= 0 || jet.straightUp && (t >= jet.end || pressure < 1.0)) continue
                val p = ParkworkFlow.point(jet,t,face)
                val px = base.x+p.x; val py = base.y+p.y; val pz = base.z+p.z
                if (camera.distanceToSqr(px,py,pz)>32*32) continue
                repeat(minOf(budget,local,if (dump) 3 else 1)) {
                    val x = px+(r.nextDouble()-.5)*.18; val z = pz+(r.nextDouble()-.5)*.18
                    level.addParticle(if (r.nextInt(5)==0) ParticleTypes.FALLING_WATER else ParticleTypes.SPLASH,
                        x,py+.03,z,(r.nextDouble()-.5)*.15,if (dump) .23 else .08,(r.nextDouble()-.5)*.15)
                    local--; budget--
                }
            }
            if (work.spec.isWheel && work.cycle.rpm>0 && budget>0) {
                val p = ParkworkFlow.point(jets[jets.size/2],.4,face)
                if (camera.distanceToSqr(base.x+p.x,base.y+p.y,base.z+p.z) > 32*32) continue
                level.addParticle(ParticleTypes.SPLASH,base.x+p.x,base.y+p.y,base.z+p.z,face.stepX*.1,.18,face.stepZ*.1)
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
            val w = be.work; val spec = w.spec
            if (spec.spillway) return SpillwayRenderer.bounds(be)
            if (spec.basin) return w.cycle.layout!!.basinBox(w.facing).move(be.blockPos).inflate(.05)
            val state = be.blockState
            return spec.waterRenderBounds(be.blockPos,state.getValue(HORIZONTAL_FACING),spec.jetsFor(state,w.cycle.driveCode),
                w.displayEnds())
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
            val fixture = spec.kind.fixture
            if (fixture != null && dist <= 48*48) {
                poses.pushPose()
                poses.translate(.5,0.0,.5)
                poses.mulPose(Axis.YP.rotationDegrees(180f-face.toYRot()))
                poses.translate(-.5,0.0,-.5)
                FixtureVisuals.draw(be.blockState,fixture,spec.size.span,w.fixtureMotion ?: w.updateFixtureMotion(),
                    now,poses,ponderBuffers(level,buffers),light,overlay)
                poses.popPose()
            }
            val part = moving[spec]?.get()
            if (part != null) {
                val angle = if (spec.isWheel) w.angleAt(now) else tilt(w,now)
                poses.pushPose()
                poses.translate(.5,spec.pivot/16.0,.5)
                poses.mulPose(Axis.YP.rotationDegrees(180f-face.toYRot()))
                poses.mulPose(Axis.XP.rotationDegrees(angle.toFloat()))
                poses.translate(-.5,-spec.pivot/16.0,-.5)
                mc.blockRenderer.modelRenderer.renderModel(poses.last(),buffers.getBuffer(RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS)),
                    be.blockState,part,1f,1f,1f,light,overlay)
                poses.popPose()
            }
            val ends = w.displayEnds(partial)
            if (dist>80*80 || !spec.hasWaterGeometry(w.cycle.water,ends)) return
            if (shouldDeferWorldWater(level)) {
                deferMachine(be,light,overlay)
            } else {
                drawMachineWater(be,be,level,partial,poses,ponderBuffers(level,buffers),light,overlay,mc.gameRenderer.mainCamera.position,
                    RenderType.entityTranslucent(TextureAtlas.LOCATION_BLOCKS))
            }
            if (level === mc.level && dist<44*44 && ends.isNotEmpty()) visible.add(be)
        }
    }
}
