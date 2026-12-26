package net.omori_sunny.create_waterparked.content.attachment.logistics

import net.minecraft.client.resources.model.ModelResourceLocation
import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.ModelEvent
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.attachment.*
import kotlin.math.*

class PortProvider(private val name: String) : SlideAttachmentModelProvider() {
    companion object {
        private fun model(id: String) = ModelResourceLocation.standalone(
            ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "block/${id}_attachment/nozzle"))
        @JvmStatic fun registerModels(event: ModelEvent.RegisterAdditional) {
            event.register(model("slide_injector")); event.register(model("slide_extractor"))
        }
    }

    private fun hub(ctx: SlideAttachmentModelContext): Vec3 {
        if (ctx.sabPos == BlockPos.ZERO && ctx.level.getBlockEntity(ctx.sabPos) !is SlideAttachmentBlockEntity) return Vec3.ZERO
        val p = Vec3.atCenterOf(ctx.sabPos)
        val d = (ctx.renderTransform?.point(p) ?: p).subtract(ctx.position)
        val (x,y,z) = SlideAttachmentGeometry.basis(ctx)
        return Vec3(d.dot(x), d.dot(y), d.dot(z))
    }

    override fun boundingBox(ctx: SlideAttachmentModelContext) = AABB(Vec3.ZERO, hub(ctx)).inflate(.55)

    override fun parts(ctx: SlideAttachmentModelContext): List<Part> {
        val (x,y,_) = SlideAttachmentGeometry.basis(ctx)
        val normal = Vec3(ctx.radialOut.dot(x), ctx.radialOut.dot(y), 0.0)
        val rotation = atan2(-normal.x, normal.y)
        val out = mutableListOf<Part>(ModelPart(model(name), -.5*cos(rotation), -.5*sin(rotation), -.5, Math.toDegrees(rotation)))
        // Give a paid casing a surface even when the hose must be hidden behind the wall.
        if ((ctx.level.getBlockEntity(ctx.sabPos) as? SlideAttachmentBlockEntity)?.hasCustomMaterial() == true) {
            val across = Vec3(normal.y, -normal.x, 0.0)
            val along = Vec3(0.0, 0.0, 1.0)
            val sides = listOf(across, along, across.scale(-1.0), along.scale(-1.0))
            out += PolygonPart(sides.mapIndexed { i, n ->
                val rim = n.scale(.253).add(normal.scale(.13))
                val extent = sides[(i+1)%4].scale(.253)
                val a = rim.subtract(extent); val b = rim.add(extent)
                val c = b.add(normal.scale(.115)); val d = a.add(normal.scale(.115))
                Quad(b.x,b.y,b.z, a.x,a.y,a.z, d.x,d.y,d.z, c.x,c.y,c.z,
                    .5f,0f,0f,0f,0f,.115f,.5f,.115f,n.x,n.y,n.z)
            })
        }
        val start = normal.scale(.25); val end = hub(ctx)
        val length = start.distanceTo(end)
        if (length < .12 || length > 9.0 || end.dot(normal) < .05) return out
        val axis = end.subtract(start).normalize()
        val u = axis.cross(if (abs(axis.y) < .9) Vec3(0.0,1.0,0.0) else Vec3(1.0,0.0,0.0)).normalize()
        val v = axis.cross(u)
        val quads = mutableListOf<Quad>()
        fun ring(i: Int) = u.scale(cos(i*PI/4)).add(v.scale(sin(i*PI/4)))
        for (i in 0..7) {
            val a = ring(i).scale(.105); val b = ring(i+1).scale(.105)
            val p = start.add(a); val q = start.add(b); val r = end.add(b); val s = end.add(a)
            val n = a.add(b).normalize()
            quads += Quad(p.x,p.y,p.z, q.x,q.y,q.z, r.x,r.y,r.z, s.x,s.y,s.z,
                .76f,0f,.84f,0f,.84f,length.toFloat(),.76f,length.toFloat(), n.x,n.y,n.z)
        }
        out += TiledPart(quads, ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "textures/block/${name}_attachment.png"))
        return out
    }
}
