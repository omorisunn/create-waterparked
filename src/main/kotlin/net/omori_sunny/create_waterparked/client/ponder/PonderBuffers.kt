package net.omori_sunny.create_waterparked.client.ponder

import com.mojang.blaze3d.vertex.ByteBufferBuilder
import com.mojang.blaze3d.vertex.MeshData
import net.createmod.catnip.render.SuperRenderTypeBuffer
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.world.level.Level
import net.omori_sunny.create_waterparked.client.parkwork.WaterRibbons
import net.omori_sunny.create_waterparked.client.render.WaterslideCurveRenderer

/** Sort once at the late flush, after all section transforms. Never replace the GUI's global sorting state. */
private class SceneLayer(name: String, source: RenderType) : RenderType(
    "create_waterparked:ponder_$name", source.format(), source.mode(), source.bufferSize(), false, false,
    source::setupRenderState, source::clearRenderState
) {
    override fun draw(mesh: MeshData) {
        val state = mesh.drawState()
        ByteBufferBuilder(state.indexCount() * state.indexType().bytes).use { indices ->
            mesh.sortQuads(indices, ponderDepthOrder)
            super.draw(mesh)
        }
    }
}

private val layers by lazy {
    val glass = WaterslideCurveRenderer.GLASS_TRANSLUCENT
    PonderLayers(glass, WaterslideCurveRenderer.TUBE_TRANSLUCENT, RenderType.entityTranslucent(TextureAtlas.LOCATION_BLOCKS),
        SceneLayer("slide", glass), SceneLayer("water", WaterRibbons.TRANSLUCENT_COLOR_ONLY))
}

/** Leave both the normal world and Ponder's buffer lifetime to their respective owners. */
internal fun ponderBuffers(level: Level, buffers: MultiBufferSource): MultiBufferSource {
    if (level !is PonderLevel || buffers !is SuperRenderTypeBuffer) return buffers
    return MultiBufferSource { type -> layers.route(type, buffers::getBuffer, buffers::getLateBuffer) }
}
