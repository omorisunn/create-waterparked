package net.omori_sunny.create_waterparked.client.parkwork

import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.block.BlockModelShaper
import net.minecraft.client.renderer.block.model.*
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.client.resources.model.BakedModel
import net.minecraft.client.resources.model.BlockModelRotation
import net.minecraft.client.resources.model.ModelResourceLocation
import net.minecraft.core.Direction
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.RandomSource
import net.minecraft.world.level.block.state.BlockState
import net.neoforged.neoforge.client.ChunkRenderTypeSet
import net.neoforged.neoforge.client.event.ModelEvent
import net.neoforged.neoforge.client.model.BakedModelWrapper
import net.neoforged.neoforge.client.model.data.ModelData
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.parkwork.*
import org.joml.Vector3f
import java.util.concurrent.ConcurrentHashMap

/** Terrain and ghosts share exactly the same quads. The complete reference models also work without a BE. */
internal class BasinModel private constructor(original: BakedModel, private val generation: Generation) :
    BakedModelWrapper<BakedModel>(original) {
    override fun getRenderTypes(state: BlockState, random: RandomSource, data: ModelData) =
        ChunkRenderTypeSet.of(RenderType.cutoutMipped())

    override fun getQuads(state: BlockState?, side: Direction?, random: RandomSource, data: ModelData,
                          type: RenderType?): List<BakedQuad> {
        val shell = data.get(SpillwayShell.MODEL) ?: return originalModel.getQuads(state, side, random, data, type)
        if (side != null || type != null && type !== RenderType.cutoutMipped()) return emptyList()
        return generation.quads(shell)
    }

    private class Generation(private val sprite: TextureAtlasSprite) {
        private val cache = ConcurrentHashMap<SpillwayShell, List<BakedQuad>>()
        fun quads(shell: SpillwayShell) = cache.computeIfAbsent(shell) { s ->
            fun shut(d: Direction) = s.caps and (1 shl d.ordinal) != 0
            val caps = SpillwayLayout.encodeEdges(shut(s.face.counterClockWise), shut(s.face.clockWise),
                shut(s.face), shut(s.face.opposite))
            val tile = BasinGeometry(s.kind == WorkKind.RETURN_DRAIN, s.root, s.x0, s.x1, s.z0, s.z1, s.edges, caps)
            val rotation = BlockModelRotation.by(0, s.face.turn * 90)!!
            val bakery = FaceBakery()
            tile.faces().map { q ->
                val from = Vector3f(q.x0.toFloat(), q.y0.toFloat(), q.z0.toFloat())
                val to = Vector3f(q.x1.toFloat(), q.y1.toFloat(), q.z1.toFloat())
                val face = BlockElementFace(null, -1, "#basin", BlockFaceUV(q.uv(), 0))
                bakery.bakeQuad(from, to, face, sprite, Direction.valueOf(q.side.name), rotation, null, true)
            }
        }
    }

    companion object {
        private val cell = ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(
            CreateWaterparked.ID, "block/parkwork/basin_cell"))
        @Volatile private var current: Generation? = null
        fun preview(shell: SpillwayShell) = current?.quads(shell).orEmpty()
        fun register(event: ModelEvent.RegisterAdditional) = event.register(cell)
        fun bake(event: ModelEvent.ModifyBakingResult) {
            val generation = Generation(event.models.getValue(cell).particleIcon)
            current = generation
            val blocks = ParkworkRegistry.facilities.filterKeys { it.flume || it.kind == WorkKind.RETURN_DRAIN }
                .values.map { it.get() } + ParkworkRegistry.flumeCell.get() + ParkworkRegistry.drainCell.get()
            for (block in blocks) for (state in block.stateDefinition.possibleStates) {
                event.models.computeIfPresent(BlockModelShaper.stateToModelLocation(state)) { _, model -> BasinModel(model, generation) }
            }
        }
    }
}
