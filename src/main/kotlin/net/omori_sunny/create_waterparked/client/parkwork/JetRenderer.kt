package net.omori_sunny.create_waterparked.client.parkwork

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.resources.ResourceLocation
import net.omori_sunny.create_waterparked.CreateWaterparked

/** Bright flecks live in the water texture and travel with the stream. Keep the
 * packed light from the source so covered pools still darken at night. */
internal class JetRenderer(
    private val pose: PoseStack.Pose,
    private val out: VertexConsumer,
    private val light: Int,
    private val overlay: Int,
    color: Int
) : JetMesh.Sink {
    val mesh = JetMesh(this)
    private val sprite = Minecraft.getInstance().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS).apply(TEXTURE)
    private val shades = intArrayOf(tint(color,95),tint(color,64),tint(color,28),-1)

    override fun vertex(x: Float, y: Float, z: Float, u: Float, v: Float,
                        nx: Float, ny: Float, nz: Float, shine: Int) {
        out.addVertex(pose,x,y,z).setColor(shades[shine])
            .setUv(sprite.getU(u.coerceIn(.001f,.999f)),sprite.getV(v.coerceIn(.001f,.999f)))
            .setOverlay(overlay).setLight(light).setNormal(pose,nx,ny,nz)
    }

    private companion object {
        val TEXTURE = ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID,"block/park_jet")

        fun tint(color: Int, amount: Int): Int {
            fun channel(shift: Int) = 255-(255-(color ushr shift and 255))*amount/255
            return (255 shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
        }
    }
}
