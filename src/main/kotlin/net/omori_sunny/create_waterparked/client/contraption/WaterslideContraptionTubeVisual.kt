package net.omori_sunny.create_waterparked.client.contraption

import com.simibubi.create.content.contraptions.behaviour.MovementContext
import com.simibubi.create.content.contraptions.render.ActorVisual
import com.simibubi.create.foundation.virtualWorld.VirtualRenderWorld
import dev.engine_room.flywheel.api.visualization.VisualizationContext
import com.simibubi.create.content.trains.track.BezierConnection
import net.minecraft.client.renderer.LightTexture
import net.omori_sunny.create_waterparked.client.water.render.LiquidMesh
import net.omori_sunny.create_waterparked.client.water.render.LiquidInstance
import net.omori_sunny.create_waterparked.client.water.WaterFlowSimulation
import net.omori_sunny.create_waterparked.game.physics.SlideSpace
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.Tag
import net.minecraft.world.level.LightLayer
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.compat.IrisColorwheelCompat
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeInstance
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeInstanceType
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh
import net.omori_sunny.create_waterparked.config.ModClientConfig
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials

// contraption local clone of the tube visual, decoded from captured anchor NBT
class WaterslideContraptionTubeVisual(
    visualizationContext: VisualizationContext,
    simulationWorld: VirtualRenderWorld,
    movementContext: MovementContext
) : ActorVisual(visualizationContext, simulationWorld, movementContext) {

    private companion object {
        const val WALL_THICKNESS = 0.1f
    }

    private val moveCtx: MovementContext = movementContext
    private val curves: List<MountedTubeCurve> = decodeCurves(movementContext)

    init {
        net.omori_sunny.create_waterparked.CreateWaterparked.LOGGER.debug(
            "[ContraptionWaterVisual] created curves={}",
            curves.size
        )
    }

    private fun decodeCurves(movementContext: MovementContext): List<MountedTubeCurve> {
        val tag = movementContext.blockEntityData ?: return emptyList()

        val radius = if (tag.contains("Radius", Tag.TAG_FLOAT.toInt())) {
            ModConfig.clampSlideRadius(tag.getFloat("Radius"))
        } else {
            ModConfig.defaultSlideRadius()
        }

        val sectorConfigs = HashMap<BlockPos, WaterslideSectorConfig>()
        if (tag.contains("SectorConfigs", Tag.TAG_LIST.toInt())) {
            for (entry in tag.getList("SectorConfigs", Tag.TAG_COMPOUND.toInt())) {
                if (entry !is CompoundTag) continue
                if (!entry.contains("Peer", Tag.TAG_LONG.toInt()) || !entry.contains("Config", Tag.TAG_COMPOUND.toInt())) continue
                sectorConfigs[BlockPos.of(entry.getLong("Peer"))] =
                    WaterslideSectorConfig.read(entry.getCompound("Config"))
            }
        }

        val out = ArrayList<MountedTubeCurve>()
        if (!tag.contains("AnchorPeerCurves", Tag.TAG_LIST.toInt())) return out
        for (entry in tag.getList("AnchorPeerCurves", Tag.TAG_COMPOUND.toInt())) {
            if (entry !is CompoundTag) continue
            if (!entry.contains("Peer", Tag.TAG_LONG.toInt()) || !entry.contains("Bezier", Tag.TAG_COMPOUND.toInt())) continue
            val peer = BlockPos.of(entry.getLong("Peer"))
            val bezierTag = entry.getCompound("Bezier")
            val raw = try {
                BezierConnection(bezierTag, movementContext.localPos)
            } catch (e: Throwable) {
                continue
            }
            if (!raw.isPrimary) continue
            if (!WaterslideTrackMaterials.isWaterslide(raw)) continue
            val config = sectorConfigs[peer] ?: WaterslideSectorConfig.defaultConfig()
            out += MountedTubeCurve(peer, raw, config, radius)
        }
        return out
    }

    private fun packedLight(pos: Vec3): Int {
        val bp = BlockPos.containing(pos)
        val block = simulationWorld.getBrightness(LightLayer.BLOCK, bp).coerceIn(0, 15)
        val sky = simulationWorld.getBrightness(LightLayer.SKY, bp).coerceIn(0, 15)
        return LightTexture.pack(block, sky)
    }

    private var applied = -1
    private var resources = -1
    override fun beginFrame() {
        val v = WaterFlowSimulation.version()
        val r = LiquidMesh.generation
        if (applied == v && resources == r) return
        for (i in curves.indices) {
            if (resources >= 0 && resources != r) curves[i].reloadWall()
            curves[i].rebuildWaterIfNeeded(r != resources)
        }
        applied = v; resources = r
    }
    override fun update(partialTicks: Float) { beginFrame() }

    override fun _delete() {
        for (curve in curves) {
            curve.delete()
        }
    }

    private inner class MountedTubeCurve(
        val peer: BlockPos,
        val curve: BezierConnection,
        val config: WaterslideSectorConfig,
        val radius: Float
    ) {
        private val frames: List<WaterslideTubeMesh.TubeSegmentFrame> =
            WaterslideTubeMesh.sampleSegments(
                this@WaterslideContraptionTubeVisual.moveCtx.world, curve, radius, radius, Vec3.ZERO
            )

        private var models = WaterslideTubeMesh.modelsFor(config, radius)

        private var waterField: WaterFlowSimulation.CurveWater? = null

        private val prefixArcs: FloatArray = FloatArray(frames.size + 1).also { arcs ->
            for (i in frames.indices) {
                arcs[i + 1] = arcs[i] + WaterslideTubeMesh.arcLength(frames[i])
            }
        }

        private val lights: IntArray = IntArray(frames.size) { i ->
            val f = frames[i]
            packedLight(f.prevSpine.add(f.currSpine).scale(0.5))
        }

        private val wallInstances = ArrayList<WaterslideTubeInstance>()
        private var waterInstances = emptyList<LiquidInstance>()

        init {
            buildWall()
            rebuildWaterIfNeeded()
        }

        fun rebuildWaterIfNeeded(force: Boolean = false) {
            val entity = moveCtx.contraption.entity ?: return
            val next = WaterFlowSimulation.resultFor(entity.level(), SlideSpace.Contraption(entity.id), curve)
            if (!force && next?.shape === waterField?.shape) { waterField = next; return }
            val built = LiquidMesh.instantiate(next, Vec3.ZERO, instancerProvider, ::packedLight)
            for (old in waterInstances) old.delete()
            waterInstances = built
            waterField = next
        }
        fun reloadWall() {
            models = WaterslideTubeMesh.modelsFor(config,radius)
            for (w in wallInstances) w.delete()
            wallInstances.clear()
            buildWall()
        }
        private fun buildWall() {
            val connected = net.omori_sunny.create_waterparked.client.fusion.SlideWallGrid.build(simulationWorld as? net.minecraft.world.level.Level,curve,config,frames,prefixArcs)
            net.omori_sunny.create_waterparked.client.fusion.SlideWallGrid.instantiate(connected,frames,instancerProvider,wallInstances,false) { lights[it] }
            val groups = LinkedHashMap<String, MutableList<Int>>()
            for (i in frames.indices) {
                val p = frames[i].midProfile
                groups.getOrPut(if (p == null) "circle" else SlideProfile.contentSignature(p)) { mutableListOf() }.add(i)
            }
            for (idxs in groups.values) {
                val shape = frames[idxs[0]].midProfile
                val groupModels = if (shape == null) models
                else WaterslideTubeMesh.modelsFor(config, radius, shape)
                for (sector in groupModels.sectorWalls) {
                val spr = WaterslideTubeMesh.spriteInfoFor(sector.blockId) ?: continue
                val wallInstancer = instancerProvider.instancer(WaterslideTubeInstanceType.INSTANCE,sector.model)
                for (i in idxs) {
                    val f = frames[i]
                    val wall = wallInstancer.createInstance()
                    wall.setSegment(
                        f.prevSpine, f.currSpine,
                        f.prevTangent, f.currTangent,
                        f.prevLateral, f.currLateral,
                        f.prevRadius, f.currRadius
                    )
                    wall.light(lights[i])
                    wall.setChanged()
                    wall.spriteU0 = spr[0]; wall.spriteU1 = spr[1]; wall.spriteV0 = spr[2]; wall.spriteV1 = spr[3]
                    wall.texW = spr[4]; wall.texH = spr[5]; wall.borderPx = spr[6]
                    wall.arcBase = prefixArcs[i]; wall.downstreamMix = prefixArcs.last()
                    wall.sectorU0 = sector.u0; wall.sectorU1 = sector.u1
                    wall.waterAtlasUV = if (net.omori_sunny.create_waterparked.client.compat.IrisColorwheelCompat.shadersInUse()) 1f else 0f
                    wall.wallThickness = ModConfig.wallThickness()
                    wall.mirror = 1f
                    wallInstances += wall
                }
                }
            }
        }

        fun delete() {
            for (w in wallInstances) w.delete()
            for (w in waterInstances) w.delete()
            wallInstances.clear()
        }
    }
}
