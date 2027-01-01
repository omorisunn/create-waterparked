package net.omori_sunny.create_waterparked.client.micro

import com.mojang.math.Transformation
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.block.model.BakedQuad
import net.minecraft.client.resources.model.BakedModel
import net.minecraft.core.Direction
import net.minecraft.util.RandomSource
import net.minecraft.world.level.block.state.BlockState
import net.neoforged.neoforge.client.ChunkRenderTypeSet
import net.neoforged.neoforge.client.model.BakedModelWrapper
import net.neoforged.neoforge.client.model.QuadTransformers
import net.neoforged.neoforge.client.model.data.ModelData
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import org.joml.Matrix4f
import java.util.concurrent.ConcurrentHashMap

/** Chunk baking and Ponder must use the same shells and local orientations. */
internal inline fun MicroPartDef.forEachShell(face: MicroFace, links: Int, draw: (String, MicroFace) -> Unit) {
    when (this) {
        COPPER_PIPE -> {
            draw("pipe_core", MicroFace.N)
            for (f in MicroFace.entries) if (links and f.bit != 0) {
                draw("pipe_arm", f)
                draw("pipe_flange", f)
            }
        }
        FLUME -> {
            draw("flume_core", MicroFace.N)
            for (f in MicroFace.entries) if (f.dy == 0)
                draw(if (links and f.bit == 0) "flume_wall" else "flume_arm", f)
        }
        GLASS_PIPE -> draw("glass_pipe", face)
        BRASS_PUMP -> draw("pump_body", face)
        CREATIVE_PUMP -> draw("creative_pump_body", face)
        COPPER_VALVE -> draw("valve_body", face)
        FLUID_PORT -> draw("port", face)
        FLUME_SPILLWAY -> {
            draw("spillway",face)
            val right = MicroSpillway.right(face)
            draw("spillway_left_${edge(links,right.back)}",face)
            draw("spillway_right_${edge(links,right)}",face)
            draw("spillway_back_${edge(links,face.back)}",face)
            if (MicroSpillway.pipes(links) and MicroFace.U.bit != 0) draw("spillway_up_pipe",face)
            if (MicroSpillway.pipes(links) and MicroFace.D.bit != 0) draw("spillway_down_pipe",face)
        }
        TIPPING_BUCKET -> draw("bucket_frame", face)
        SHOWERHEAD -> draw("showerhead", face)
        FOUNTAIN_NOZZLE -> if (face == MicroFace.U) {
            // Close the angled guide's notch without turning the inlet onto its side.
            draw("nozzle", MicroFace.N)
            draw("nozzle_rim", MicroFace.N)
        } else draw("nozzle", face)
        SPLASH_WHEEL -> draw("wheel_frame", face)
        RETURN_DRAIN -> draw("drain", face)
        BRIDGE_SPOUT, SWITCH_SPOUT, PULSE_GEYSER, INDEX_SPRINKLER, RAFT_ARCH, DRENCH_TANK, ROCKING_TROUGH, TIMED_CURTAIN, SURF_PAD, SPRAY_RING, DIVING_PLATFORM, BALL_SPOUT, LIFT_PLATFORM, WHIRLPOOL_JET, WAVE_MAKER, POLO_GOAL, SWEEPER_JET, WATER_CANNON, BUBBLE_LIFT, MOORING_JET -> draw(requireNotNull(fixture).model,face)
    }
}

private fun edge(links: Int, side: MicroFace) = when {
    MicroSpillway.seams(links) and side.bit != 0 -> "join"
    MicroSpillway.flumes(links) and side.bit != 0 -> "flume"
    MicroSpillway.pipes(links) and side.bit != 0 -> "pipe"
    else -> "wall"
}

class MicroWaterparkBakedModel(original: BakedModel) : BakedModelWrapper<BakedModel>(original) {
    override fun getRenderTypes(state: BlockState, random: RandomSource, data: ModelData): ChunkRenderTypeSet =
        ChunkRenderTypeSet.of(RenderType.cutoutMipped())

    override fun getQuads(state: BlockState?, side: Direction?, random: RandomSource, data: ModelData,
                          renderType: RenderType?): List<BakedQuad> {
        if (side != null || renderType != null && renderType !== RenderType.cutoutMipped()) return emptyList()
        val layout = data.get(MicroWaterparkBlockEntity.LAYOUT) ?: return emptyList()
        return buildList {
            for (slot in layout.slots) {
                slot.part.forEachShell(slot.face, slot.links) { name, face ->
                    addAll(cache.computeIfAbsent(Key(name,slot.index,face),::bake))
                }
            }
        }
    }

    private data class Key(val name: String, val index: Int, val face: MicroFace)
    companion object {
        // Swap the entire generation. Jobs that started before a reload cannot poison the new cache.
        @Volatile private var cache = ConcurrentHashMap<Key,List<BakedQuad>>()
        fun invalidate() { cache = ConcurrentHashMap() }
        private fun bake(k: Key): List<BakedQuad> {
            val i = k.index
            val matrix = Matrix4f().translation(i%3/3f,i/9/3f,i/3%3/3f).scale(1f/3)
                .translate(.5f,.5f,.5f).rotate(MicroPartialModels.rotation(k.face)).translate(-.5f,-.5f,-.5f)
            val transform = QuadTransformers.applying(Transformation(matrix))
            return MicroPartialModels[k.name].getQuads(null,null,RandomSource.create(0),ModelData.EMPTY,null).map { q ->
                val copy = transform.process(q)
                BakedQuad(copy.vertices,copy.tintIndex,Direction.rotate(matrix,q.direction),copy.sprite,copy.isShade,copy.hasAmbientOcclusion())
            }
        }
    }
}
