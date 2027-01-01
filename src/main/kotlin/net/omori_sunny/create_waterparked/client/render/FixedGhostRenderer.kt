package net.omori_sunny.create_waterparked.client.render

import com.mojang.blaze3d.vertex.PoseStack
import com.simibubi.create.AllBlocks
import com.simibubi.create.content.trains.track.BezierConnection
import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.sublevel.ClientSubLevel
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.culling.Frustum
import net.minecraft.core.BlockPos
import net.minecraft.util.RandomSource
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.model.data.ModelData
import net.omori_sunny.create_waterparked.client.editor.WaterslideRadiusEdit
import net.omori_sunny.create_waterparked.client.flywheel.RenderInputs
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh
import net.omori_sunny.create_waterparked.client.flywheel.connection
import net.omori_sunny.create_waterparked.client.flywheel.tubeRadius
import net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Vertex
import net.omori_sunny.create_waterparked.client.render.WaterslideGhostRenderer as Renderer
import net.omori_sunny.create_waterparked.client.water.render.LiquidMesh
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.waterslide.GhostBlockEntry
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity as Anchor
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import org.joml.Quaternionf
import java.util.WeakHashMap

/** Wall cells stay on the block grid when an anchor is edited. Keep the bake
 * independent of the camera, moving body pose, time of day and fluid updates. */
internal object FixedGhostRenderer {
    private const val RANGE_SQ = 192.0 * 192.0
    private val batches = WeakHashMap<Anchor, MutableMap<BlockPos, Batch>>()

    private class Layer(val bucket: Int, val type: RenderType, val vertices: Array<Vertex>)

    private class Cell(val pos: BlockPos, val state: BlockState) {
        val bounds = AABB(pos)
        val lighting = GhostLighting.Probe()
        var mesh: List<Layer>? = null
        var usesModelData = false

        fun bake(level: Level, origin: BlockPos, sample: BlockPos, clip: FixedGhostClip,
                 wall: Map<BlockPos, BlockState>): List<Layer> {
            val mc = Minecraft.getInstance()
            val model = mc.blockRenderer.getBlockModel(state)
            val data = model.ghostData(level, pos, state, wall)
            usesModelData = data !== ModelData.EMPTY
            val cuts = clip.solids(pos.subtract(origin))
            val result = ArrayList<Layer>(1)
            for (type in model.getRenderTypes(state, RandomSource.create(state.getSeed(pos)), data)) {
                val bucket = Renderer.bucketOf(type)
                if (bucket < 0) continue
                val faces = Renderer.captureBlockQuads(mc, level, model, state, pos, type, origin, sample, data)
                val triangles = ArrayList<Vertex>()
                val mesh = FixedGhostClip.trim(faces, cuts)
                GhostLighting.refreshMesh(mesh, faces)
                for (face in mesh) {
                    val v = face.vertices
                    for (k in 2 until v.size) {
                        triangles.add(v[0])
                        triangles.add(v[k - 1])
                        triangles.add(v[k])
                    }
                }
                if (triangles.isNotEmpty()) result.add(Layer(bucket, type, triangles.toTypedArray()))
            }
            return result
        }
    }

    /** Never retain a Level or BE in these values. The owning anchor is weak. */
    private class Batch(entries: List<GhostBlockEntry>) {
        val cells = entries.filter { it.fixedCell }.map { Cell(it.cell, it.state) }
        val wall = cells.associate { it.pos to it.state }
        val bounds = cells.fold(cells.first().bounds) { b, cell -> b.minmax(cell.bounds) }
        private val inputs = RenderInputs()
        private var revision = -1L
        private var checked = Long.MIN_VALUE
        private var generation = -1
        private var remaining = cells.size
        private var clip: FixedGhostClip? = null

        fun matches(entries: List<GhostBlockEntry>): Boolean {
            var i = 0
            for (e in entries) if (e.fixedCell) {
                if (i == cells.size || cells[i].pos != e.cell || cells[i].state !== e.state) return false
                i++
            }
            return i == cells.size
        }

        fun checkGeometry(level: Level, raw: BezierConnection, moving: Boolean) {
            if (checked == level.gameTime && generation == LiquidMesh.generation) return
            checked = level.gameTime
            generation = LiquidMesh.generation
            val stamp = inputs.record {
                add(moving)
                add(LiquidMesh.generation)
                add(WaterslideTubeMesh.crossSections())
                add(ModConfig.wallThickness())
                forEachEdge(level, raw) { curve ->
                    connection(curve)
                    val a = curve.bePositions.first
                    val b = curve.bePositions.second
                    add(tubeRadius(level, a, ModConfig.defaultSlideRadius()))
                    add(tubeRadius(level, b, ModConfig.defaultSlideRadius()))
                    profile((level.getBlockEntity(a) as? Anchor)?.curveProfiles?.get(b))
                    profile((level.getBlockEntity(b) as? Anchor)?.curveProfiles?.get(a))
                }
            }
            if (stamp == revision) return
            revision = stamp
            remaining = cells.size
            for (cell in cells) cell.mesh = null
            clip = null
        }

        fun bake(level: Level, raw: BezierConnection, origin: BlockPos, moving: Boolean, cell: Cell,
                 sample: BlockPos): List<Layer> {
            val shape = clip ?: FixedGhostClip(WaterslideTubeMesh.crossSections(), ModConfig.wallThickness()).also {
                val base = Vec3.atLowerCornerOf(origin)
                val fallback = ModConfig.defaultSlideRadius()
                forEachEdge(level, raw) { curve ->
                    val r0 = tubeRadius(level, curve.bePositions.first, fallback)
                    val r1 = tubeRadius(level, curve.bePositions.second, fallback)
                    it.add(WaterslideTubeMesh.sampleSegments(level, curve, r0, r1, base, moving))
                }
                clip = it
            }
            val mesh = cell.bake(level, origin, sample, shape, wall)
            if (cell.mesh == null) remaining--
            cell.mesh = mesh
            if (remaining == 0) clip = null
            return mesh
        }
    }

    /** Both adjacent legs can enter a voxel that straddles an anchor.
     * Cut their union once so neither half of the join blocks the opening. */
    private inline fun forEachEdge(level: Level, raw: BezierConnection, visit: (BezierConnection) -> Unit) {
        val a = raw.bePositions.first
        val b = raw.bePositions.second
        visit(WaterslideRadiusEdit.previewCurve(level, if (raw.isPrimary) raw else raw.secondary()))
        for (end in 0..1) {
            val be = level.getBlockEntity(if (end == 0) a else b) as? Anchor ?: continue
            for ((peer, neighbour) in be.anchorPeerCurvesView) {
                if (peer == a || peer == b || !WaterslideTrackMaterials.isWaterslide(neighbour)) continue
                visit(WaterslideRadiusEdit.previewCurve(level, if (neighbour.isPrimary) neighbour else neighbour.secondary()))
            }
        }
    }

    private fun visible(camera: Vec3, frustum: Frustum?, box: AABB): Boolean =
        box.distanceToSqr(camera) <= RANGE_SQ && (frustum == null || frustum.isVisible(box))

    fun render(level: Level, be: Anchor, raw: BezierConnection, peer: BlockPos, entries: List<GhostBlockEntry>,
               stack: PoseStack, buffers: MultiBufferSource, camera: Vec3? = null,
               frustum: Frustum? = null, partial: Float = 0f) {
        if (!WaterslideTrackMaterials.isWaterslide(raw)) return
        val byPeer = batches.getOrPut(be) { HashMap() }
        val batch = byPeer[peer]?.takeIf { it.matches(entries) } ?: Batch(entries).also { byPeer[peer] = it }
        val sub = if (camera != null) Sable.HELPER.getContaining(be) as? ClientSubLevel else null
        if (camera != null && sub == null && !visible(camera, frustum, batch.bounds)) return
        val body = sub?.renderPose(partial)
        val scale = body?.scale()
        val diameter = if (scale == null) 1.0 else 1.733 * maxOf(scale.x(), scale.y(), scale.z())
        val base = be.blockPos
        stack.pushPose()
        try {
            if (camera != null) {
                val origin = Vec3.atLowerCornerOf(base)
                val offset = (body?.transformPosition(origin) ?: origin).subtract(camera)
                stack.translate(offset.x, offset.y, offset.z)
                if (body != null && scale != null) {
                    stack.mulPose(Quaternionf(body.orientation()))
                    stack.scale(scale.x().toFloat(), scale.y().toFloat(), scale.z().toFloat())
                }
            }
            val pose = stack.last()
            var checked = false
            for (cell in batch.cells) {
                val center = body?.transformPosition(cell.pos.center)
                if (camera != null) {
                    val box = if (center != null) AABB.ofSize(center, diameter, diameter, diameter) else cell.bounds
                    if (!visible(camera, frustum, box)) continue
                }
                val actual = level.getBlockState(cell.pos)
                if (!actual.canBeReplaced() && !AllBlocks.FAKE_TRACK.has(actual)) continue
                if (!checked) {
                    batch.checkGeometry(level, raw, body != null)
                    checked = true
                }
                val sample = if (center != null) BlockPos.containing(center) else cell.pos
                val changed = cell.lighting.changed(level, sample)
                val rebuild = cell.mesh == null || (body == null && cell.usesModelData && cell.lighting.neighboursChanged)
                val layers = if (rebuild) batch.bake(level, raw, base, body != null, cell, sample) else cell.mesh!!
                for (layer in layers) {
                    if (changed && !rebuild) {
                        val mc = Minecraft.getInstance()
                        val model = mc.blockRenderer.getBlockModel(cell.state)
                        val data = model.ghostData(level, cell.pos, cell.state, batch.wall)
                        val faces = Renderer.captureBlockQuads(mc, level, model, cell.state, cell.pos, layer.type, base, sample, data)
                        for (v in layer.vertices) GhostLighting.refresh(v, faces)
                    }
                    val consumer = buffers.getBuffer(Renderer.targetTypeOf(layer.bucket))
                    for (v in layer.vertices) {
                        consumer.addVertex(pose, v.x, v.y, v.z).setColor(v.color).setUv(v.u, v.v)
                            .setLight(v.light).setNormal(pose, v.nx, v.ny, v.nz)
                    }
                }
            }
        } finally {
            stack.popPose()
        }
    }

    fun clear() = batches.clear()
}
