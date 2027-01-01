package net.omori_sunny.create_waterparked.client.attachment

import com.mojang.blaze3d.vertex.ByteBufferBuilder
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.createmod.catnip.animation.AnimationTickHolder
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.LevelRenderer
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.core.Direction
import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.RandomSource
import net.minecraft.world.inventory.InventoryMenu
import net.minecraft.world.phys.Vec3
import net.neoforged.api.distmarker.Dist
import net.neoforged.api.distmarker.OnlyIn
import net.omori_sunny.create_waterparked.client.editor.SlideAttachmentEdit
import net.omori_sunny.create_waterparked.client.editor.controlpoint.SlideAttachmentEditorRegistry
import net.omori_sunny.create_waterparked.client.editor.controlpoint.SlideControlPointEditor
import net.omori_sunny.create_waterparked.content.attachment.ModSlideAttachments
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentGeometry
import net.omori_sunny.create_waterparked.client.flywheel.PortalTubeLighting
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelContext
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelProvider
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentTypes
import net.omori_sunny.create_waterparked.content.attachment.SlideBandProvider
import net.omori_sunny.create_waterparked.content.attachment.accelerator.AcceleratorDistanceEditor
import net.omori_sunny.create_waterparked.content.attachment.accelerator.AcceleratorProvider
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.CrossBladeModelProvider
import net.omori_sunny.create_waterparked.content.registry.CoasterCreativeTabIntegration
import net.omori_sunny.create_waterparked.content.attachment.door.MechanicalDoorAttachment
import net.omori_sunny.create_waterparked.content.attachment.door.MechanicalDoorMode
import net.omori_sunny.create_waterparked.content.attachment.door.MechanicalDoorProvider
import net.omori_sunny.create_waterparked.content.attachment.grab_bar.GrabBarProvider

@OnlyIn(Dist.CLIENT)
object SlideAttachmentRenderer {

    private val GRAB_BAR = ResourceLocation.fromNamespaceAndPath("create", "block/andesite_block")
    private val DOOR_FRAME = ResourceLocation.fromNamespaceAndPath("create","block/brass_block")
    private val DOOR_PANEL = ResourceLocation.fromNamespaceAndPath("create","block/copper_door_bottom")
    private val COPPER = ResourceLocation.fromNamespaceAndPath("create","block/copper_underside")

    // Only our solid bands must be on the depth buffer before Flywheel draws
    // its colour-only glass. Never flush another mod's queued transparency.
    private class BeltBatch {
        val storage = ByteBufferBuilder(128 * 1024)
        val buffers = MultiBufferSource.immediate(storage)
    }
    private var belts: BeltBatch? = null

    @JvmStatic fun clear() {
        belts?.storage?.close()
        belts = null
        tiledRenderTypes.clear()
        SlideBandProvider.clearCache()
        AcceleratorSurface.clear()
        CrossBladeRenderer.clear()
        CoasterCreativeTabIntegration.invalidateVisibility()
    }

    private val ATTACH_TRI_CUTOUT: RenderType = RenderType.create(
        "create_waterparked:attachment_tri_cutout",
        com.mojang.blaze3d.vertex.DefaultVertexFormat.BLOCK,
        com.mojang.blaze3d.vertex.VertexFormat.Mode.TRIANGLES,
        262144,
        RenderType.CompositeState.builder()
            .setShaderState(net.minecraft.client.renderer.RenderStateShard.RENDERTYPE_CUTOUT_SHADER)
            .setTextureState(net.minecraft.client.renderer.RenderStateShard.BLOCK_SHEET_MIPPED)
            .setLightmapState(net.minecraft.client.renderer.RenderStateShard.LIGHTMAP)
            .setCullState(net.minecraft.client.renderer.RenderStateShard.CULL)
            .createCompositeState(true)
    )

    private val ATTACH_TRI_TRANSLUCENT: RenderType = RenderType.create(
        "create_waterparked:attachment_tri_translucent",
        com.mojang.blaze3d.vertex.DefaultVertexFormat.BLOCK,
        com.mojang.blaze3d.vertex.VertexFormat.Mode.TRIANGLES,
        131072,
        RenderType.CompositeState.builder()
            .setShaderState(net.minecraft.client.renderer.RenderStateShard.RENDERTYPE_TRANSLUCENT_SHADER)
            .setTextureState(net.minecraft.client.renderer.RenderStateShard.BLOCK_SHEET_MIPPED)
            .setTransparencyState(net.minecraft.client.renderer.RenderStateShard.TRANSLUCENT_TRANSPARENCY)
            .setOutputState(net.minecraft.client.renderer.RenderStateShard.TRANSLUCENT_TARGET)
            .setWriteMaskState(net.minecraft.client.renderer.RenderStateShard.COLOR_WRITE)
            .setLightmapState(net.minecraft.client.renderer.RenderStateShard.LIGHTMAP)
            .createCompositeState(true)
    )

    internal enum class Pass {
        BEFORE_GLASS, AFTER_GLASS;

        fun accepts(belt: Boolean, editing: Boolean) = (belt && !editing) == (this == BEFORE_GLASS)
    }

    internal fun renderAll(pass: Pass, poseStack: PoseStack, buffers: MultiBufferSource, origin: Vec3, partialTick: Float) {
        try {
            SlideAttachmentClientIndex.forEachLoaded { be ->
                val type = be.type()
                if (be.level is PonderLevel || type === ModSlideAttachments.PORTAL) return@forEachLoaded
                val belt = type === ModSlideAttachments.SLIDE_ACCELERATOR
                val preview = belt && (SlideAttachmentEdit.isEditing(be) || SlideControlPointEditor.isEditingAt(be.blockPos))
                if (!pass.accepts(belt,preview)) return@forEachLoaded
                val out = if (pass == Pass.BEFORE_GLASS) (belts ?: BeltBatch().also { belts = it }).buffers else buffers
                renderOne(be, poseStack, out, origin, partialTick)
            }
        } finally {
            // Every view, including a nested or cropped portal, owns its current
            // camera and render target. Submit the last texture before either changes.
            if (pass == Pass.BEFORE_GLASS) belts?.buffers?.endBatch()
        }
    }

    fun renderOne(
        be: SlideAttachmentBlockEntity,
        poseStack: PoseStack,
        buffers: MultiBufferSource,
        origin: Vec3,
        partialTick: Float
    ) {
        val entry = be.entry ?: return
        val type = SlideAttachmentTypes.byTypeIdString(entry.typeId) ?: return
        if (type === ModSlideAttachments.PORTAL) return
        val level = be.level ?: return
        val scene = level is PonderLevel
        val resolved = SlideAttachmentGeometry.resolve(
            level, entry.curveA, entry.curveB, entry.t, entry.angle, be.blockPos, entry.data,
            if (scene) null else renderTransform(level, entry.curveA)
        ) ?: return
        // The base can be several chunks away. Cull the model where it is actually drawn.
        if (!scene && resolved.context.position.distanceToSqr(origin) > 144.0 * 144.0) return
        val provider = type.providerFactory()
        val editingTarget = !scene && SlideAttachmentEdit.isEditing(be)
        val actual = when {
            scene -> resolved.context // Ponder already interpolates its door sweeps.
            editingTarget && provider is AcceleratorProvider -> {
                val editor = SlideAttachmentEditorRegistry.lookup(be.blockPos) as? AcceleratorDistanceEditor
                editor?.preview(entry.data, level.gameTime)?.let { resolved.context.copy(data = it) } ?: resolved.context
            }
            entry.data.contains(MechanicalDoorAttachment.TAG_OPEN) -> {
                val data = entry.data.copy()
                data.putFloat(MechanicalDoorAttachment.TAG_OPEN,be.doorOpen(partialTick,data.getFloat(MechanicalDoorAttachment.TAG_OPEN)))
                resolved.context.copy(data=data)
            }
            else -> resolved.context
        }
        val (x,y,z) = SlideAttachmentGeometry.basis(actual)
        val band = if (provider is SlideBandProvider && Minecraft.useAmbientOcclusion()) provider.mesh(actual) else null
        val lighting = band?.lighting
        val light = lighting?.sample(actual.position, x, y, z, PortalTubeLighting.on(level, actual.curve)) {
            LevelRenderer.getLightColor(level, it)
        }
            ?: LevelRenderer.getLightColor(level, BlockPos.containing(actual.position))

        val defaultDoor = provider is MechanicalDoorProvider && !be.hasCustomMaterial()
        val sprite = if (defaultDoor) null else if (provider is AcceleratorProvider && !be.hasCustomMaterial()) {
            Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(COPPER)
        } else if (provider is GrabBarProvider && !be.hasCustomMaterial()) {
            // The copycat placeholder has cutouts wider than the handrail.
            Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(GRAB_BAR)
        } else try {
            net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh
                .supportSprite(be.attachmentMaterial)
        } catch (_: Exception) {
            null
        }

        val editing = editingTarget || (!scene && SlideControlPointEditor.isEditingAt(be.blockPos))
        val alpha = if (editing) (0.35f * 255).toInt() else 255
        val prevAlpha = editAlpha
        editAlpha = alpha
        poseStack.pushPose()
        try {
            val relative = actual.position.subtract(origin)
            poseStack.translate(relative.x,relative.y,relative.z)
            poseStack.mulPose(rotationTo(x,y,z))
            if (provider is CrossBladeModelProvider) {
                CrossBladeRenderer.draw(be, actual, poseStack, buffers, light, partialTick, alpha,
                    sprite?.takeIf { be.hasCustomMaterial() })
                return
            }
            if (defaultDoor) {
                // The copycat placeholder has transparent holes. Give physical
                // panels solid skins. A player's applied material takes precedence.
                val atlas = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS)
                val frame = atlas.apply(DOOR_FRAME)
                val iris = actual.data.getInt(MechanicalDoorAttachment.TAG_MODE) == MechanicalDoorMode.APERTURE.ordinal
                val panel = atlas.apply(if (iris) COPPER else DOOR_PANEL)
                val consumer = buffers.getBuffer(if (editing) ATTACH_TRI_TRANSLUCENT else ATTACH_TRI_CUTOUT)
                val pose = poseStack.last()
                for ((i,part) in provider.parts(actual).withIndex()) {
                    if (part !is SlideAttachmentModelProvider.PolygonPart) continue
                    for (q in part.quads) {
                        val texture = if (i == 0 || q.nz == .0) frame else panel
                        emitManualQuad(q,texture,light,pose,consumer,0f)
                    }
                }
                return
            }
            // Keep CPU clipping, the vertex buffer and normals in one small, right-handed local frame.
            val ctx = actual.copy(position=Vec3.ZERO,lateral=Vec3(1.0,0.0,0.0),up=Vec3(0.0,1.0,0.0),tangent=Vec3(0.0,0.0,1.0),
                radialOut=Vec3(actual.radialOut.dot(x),actual.radialOut.dot(y),actual.radialOut.dot(z)))
            var polys = ArrayList<net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Polygon>()
            val manualParts = ArrayList<SlideAttachmentModelProvider.PolygonPart>()
            val tiledParts = ArrayList<SlideAttachmentModelProvider.TiledPart>()
            for (part in band?.parts ?: provider.parts(actual)) {
                when (part) {
                    is SlideAttachmentModelProvider.BoxPart ->
                        polys.addAll(drawBox(part, ctx, sprite, light))
                    is SlideAttachmentModelProvider.PolygonPart ->
                        manualParts.add(part)
                    is SlideAttachmentModelProvider.ModelPart ->
                        drawModel(part, ctx, poseStack, buffers, light)
                    is SlideAttachmentModelProvider.TiledPart -> tiledParts.add(part)
                }
            }
            val csg = net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg
            val innerSolid = if (polys.isEmpty()) null else innerPrismAt(ctx)
            var clipped: List<net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Polygon> = polys
            if (innerSolid != null) {
                clipped = try {
                    val kept = ArrayList<net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Polygon>()
                    for (p in polys) {
                        for (piece in innerSolid.intersectionOf(p)) {
                            if (piece.vertices.size >= 3) kept.add(piece)
                        }
                    }
                    kept + csg.cutFace(polys, listOf(innerSolid))
                } catch (t: Exception) {
                    polys
                }
            }
            if (manualParts.isNotEmpty()) {
                val consumer2 = buffers.getBuffer(if (editing) ATTACH_TRI_TRANSLUCENT else ATTACH_TRI_CUTOUT)
                val border = net.omori_sunny.create_waterparked.config.ModConfig.sectorBorderPx().toFloat()
                for (part in manualParts) for (q in part.quads) {
                    emitManualQuad(q,sprite,light,poseStack.last(),consumer2,border,lighting)
                }
            }
            val consumer = buffers.getBuffer(if (editing) ATTACH_TRI_TRANSLUCENT else ATTACH_TRI_CUTOUT)
            for (poly in clipped) {
                val vs = poly.vertices
                if (vs.size < 3) continue
                for (i in 1 until vs.size - 1) {
                    emitTri(consumer, poseStack.last(), vs[0], vs[i], vs[i + 1])
                }
            }
            for (part in tiledParts) {
                // A belt is a solid face of the band. Use the standard entity
                // quad pass for depth and shader compatibility, even under water.
                val texture = if (provider is AcceleratorProvider && be.hasCustomMaterial() && sprite != null)
                    AcceleratorSurface.texture(sprite, part.texture) else part.texture
                val type = when {
                    !part.opaque -> tiledRenderType(texture)
                    editing -> RenderType.entityTranslucent(texture)
                    else -> RenderType.entityCutout(texture)
                }
                val consumer3 = buffers.getBuffer(type)
                val ticks = if (scene) AnimationTickHolder.getRenderTime(level).toDouble()
                    else level.gameTime.toDouble() + partialTick
                val scroll = part.offset(ticks)
                for (q in part.quads) {
                    emitQuad(q, q.u0 + scroll, q.v0, q.u1 + scroll, q.v1, q.u2 + scroll, q.v2, q.u3 + scroll, q.v3,
                        light, poseStack.last(), consumer3, asQuad = part.opaque, lighting = lighting)
                }
            }
        } finally { poseStack.popPose(); editAlpha = prevAlpha }
    }

    private val tiledRenderTypes =
        HashMap<net.minecraft.resources.ResourceLocation, RenderType>()

    private fun tiledRenderType(texture: net.minecraft.resources.ResourceLocation): RenderType =
        tiledRenderTypes.getOrPut(texture) {
            RenderType.create(
                "create_waterparked:attachment_tiled_" + texture.path.replace('/', '_'),
                com.mojang.blaze3d.vertex.DefaultVertexFormat.BLOCK,
                com.mojang.blaze3d.vertex.VertexFormat.Mode.TRIANGLES,
                262144,
                RenderType.CompositeState.builder()
                    .setShaderState(net.minecraft.client.renderer.RenderStateShard.RENDERTYPE_TRANSLUCENT_SHADER)
                    .setTextureState(
                        net.minecraft.client.renderer.RenderStateShard.TextureStateShard(texture, false, false)
                    )
                    .setTransparencyState(net.minecraft.client.renderer.RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setOutputState(net.minecraft.client.renderer.RenderStateShard.MAIN_TARGET)
                    .setWriteMaskState(net.minecraft.client.renderer.RenderStateShard.COLOR_WRITE)
                    .setLightmapState(net.minecraft.client.renderer.RenderStateShard.LIGHTMAP)
                    .setCullState(net.minecraft.client.renderer.RenderStateShard.NO_CULL)
                    .createCompositeState(true)
            )
        }

    private fun innerPrismAt(
        ctx: SlideAttachmentModelContext
    ): net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Solid? {
        val (lat, up, tan) = SlideAttachmentGeometry.basis(ctx)
        val outer = ctx.radius + ctx.wallThickness - 0.1f
        val sides = net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh.crossSections()
        val center = ctx.position.subtract(ctx.radialOut.scale(outer.toDouble()))
        val ring2d = (0 until sides).map { k ->
            val angleDeg = (90.0 + 360.0 * k / sides).toFloat()
            val inner = (ctx.baseRadius * ctx.sectionMultAt(angleDeg) - 0.1f).coerceAtLeast(0.05f)
            val a = Math.toRadians(angleDeg.toDouble())
            (inner * kotlin.math.cos(a)) to (inner * kotlin.math.sin(a))
        }
        val ring = convexHull2d(ring2d).map { (x, y) ->
            center.add(lat.scale(x)).add(up.scale(y))
        }
        val ring0 = ring.map { it.subtract(tan.scale(2.0)) }
        val ring1 = ring.map { it.add(tan.scale(2.0)) }
        val c0 = ring0.first()
        val c1 = ring1.first()
        return net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.prismSolid(ring0, ring1, c0, c1)
    }

    private fun convexHull2d(points: List<Pair<Double, Double>>): List<Pair<Double, Double>> {
        if (points.size < 3) return points
        val pts = points.sortedWith(compareBy({ it.first }, { it.second }))
        fun cross(
            o: Pair<Double, Double>, a: Pair<Double, Double>, b: Pair<Double, Double>
        ): Double = (a.first - o.first) * (b.second - o.second) - (a.second - o.second) * (b.first - o.first)
        val lower = ArrayList<Pair<Double, Double>>()
        for (p in pts) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower[lower.size - 1], p) <= 1.0E-9) {
                lower.removeAt(lower.size - 1)
            }
            lower.add(p)
        }
        val upper = ArrayList<Pair<Double, Double>>()
        for (i in pts.indices.reversed()) {
            val p = pts[i]
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper[upper.size - 1], p) <= 1.0E-9) {
                upper.removeAt(upper.size - 1)
            }
            upper.add(p)
        }
        lower.removeAt(lower.size - 1)
        upper.removeAt(upper.size - 1)
        return lower + upper
    }

    private fun innerHalfSpaceSlabs(
        ctx: SlideAttachmentModelContext
    ): List<net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Solid> {
        val (lat, up, tan) = SlideAttachmentGeometry.basis(ctx)
        val outer = ctx.radius + ctx.wallThickness - 0.1f
        val inner = (ctx.radius - 0.1f).coerceAtLeast(0.05f).toDouble()
        val center = ctx.position.subtract(ctx.radialOut.scale(outer.toDouble()))
        val sides = net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh.crossSections()
        fun ringPoint(k: Int, along: Double): Vec3 {
            val a = Math.toRadians(90.0 + 360.0 * k / sides)
            return center.add(tan.scale(along))
                .add(lat.scale(inner * kotlin.math.cos(a)))
                .add(up.scale(inner * kotlin.math.sin(a)))
        }
        val out = ArrayList<net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Solid>(sides)
        for (k in 0 until sides) {
            val j = (k + 1) % sides
            val pts = listOf(
                ringPoint(j, 2.0), ringPoint(k, 2.0),
                ringPoint(k, -2.0), ringPoint(j, -2.0)
            )
            val quad = net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Polygon(
                pts.map {
                    net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Vertex(
                        it.x.toFloat(), it.y.toFloat(), it.z.toFloat(),
                        0f, 0f, 0f, 0.5f, 0.5f,
                        0xFFFFFFFF.toInt(), LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY
                    )
                }.toMutableList(),
                true
            )
            out.add(net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Solid(listOf(quad)))
        }
        return out
    }

    private var editAlpha: Int = 255


    private fun withEditAlpha(argb: Int): Int =
        if (editAlpha >= 255) argb else (argb and 0x00FFFFFF) or (editAlpha shl 24)

    private fun emitManualQuad(
        q: SlideAttachmentModelProvider.Quad,
        sprite: TextureAtlasSprite?,
        light: Int,
        pose: PoseStack.Pose,
        consumer: VertexConsumer,
        border: Float,
        lighting: BandLighting? = null
    ) {
        if (sprite == null) {
            emitQuad(q,.5f,.5f,.5f,.5f,.5f,.5f,.5f,.5f,light,pose,consumer,lighting = lighting)
            return
        }
        val du = border/sprite.contents().width()
        val dv = border/sprite.contents().height()
        fun u(f: Float) = sprite.getU(du + f.coerceIn(0f,1f)*(1f-2*du))
        fun v(f: Float) = sprite.getV(dv + f.coerceIn(0f,1f)*(1f-2*dv))
        emitQuad(q,u(q.u0),v(q.v0),u(q.u1),v(q.v1),u(q.u2),v(q.v2),u(q.u3),v(q.v3),light,pose,consumer,
            lighting = lighting)
    }

    /** The pose stack already contains the complete attachment transform. Submit
     * local vertices directly and omit the second triangle for triangular faces. */
    private fun emitQuad(
        q: SlideAttachmentModelProvider.Quad,
        u0: Float, v0: Float, u1: Float, v1: Float,
        u2: Float, v2: Float, u3: Float, v3: Float,
        light: Int,
        pose: PoseStack.Pose,
        consumer: VertexConsumer,
        asQuad: Boolean = false,
        lighting: BandLighting? = null
    ) {
        val scale = if (lighting == null) 1.0 else BandLighting.normalScale(q)
        val nx = (q.nx * scale).toFloat()
        val ny = (q.ny * scale).toFloat()
        val nz = (q.nz * scale).toFloat()
        fun vertex(x: Double,y: Double,z: Double,u: Float,v: Float,packed: Int) {
            consumer.addVertex(pose,x.toFloat(),y.toFloat(),z.toFloat())
                .setColor(255,255,255,editAlpha)
                .setUv(u,v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(packed)
                .setNormal(pose,nx,ny,nz)
        }
        val l0 = lighting?.at(q, 0) ?: light
        val l2 = lighting?.at(q, 2) ?: light
        vertex(q.x0,q.y0,q.z0,u0,v0,l0)
        vertex(q.x1,q.y1,q.z1,u1,v1,lighting?.at(q, 1) ?: light)
        vertex(q.x2,q.y2,q.z2,u2,v2,l2)
        if (!asQuad) {
            if (q.x2 == q.x3 && q.y2 == q.y3 && q.z2 == q.z3) return
            vertex(q.x0,q.y0,q.z0,u0,v0,l0)
            vertex(q.x2,q.y2,q.z2,u2,v2,l2)
        }
        vertex(q.x3,q.y3,q.z3,u3,v3,lighting?.at(q, 3) ?: light)
    }

    private fun emitTri(
        consumer: VertexConsumer,
        pose: com.mojang.blaze3d.vertex.PoseStack.Pose,
        a: net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Vertex,
        b: net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Vertex,
        c: net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Vertex
    ) {
        consumer.addVertex(pose, a.x, a.y, a.z).setColor(withEditAlpha(a.color)).setUv(a.u, a.v)
            .setOverlay(a.overlay).setLight(a.light).setNormal(pose, a.nx, a.ny, a.nz)
        consumer.addVertex(pose, b.x, b.y, b.z).setColor(withEditAlpha(b.color)).setUv(b.u, b.v)
            .setOverlay(b.overlay).setLight(b.light).setNormal(pose, b.nx, b.ny, b.nz)
        consumer.addVertex(pose, c.x, c.y, c.z).setColor(withEditAlpha(c.color)).setUv(c.u, c.v)
            .setOverlay(c.overlay).setLight(c.light).setNormal(pose, c.nx, c.ny, c.nz)
    }

    fun renderTransform(
        level: net.minecraft.world.level.Level,
        anchor: BlockPos
    ): net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentRenderTransform? {
        val sub = net.omori_sunny.create_waterparked.client.editor.SableClientEdit
            .resolve(level, anchor)?.sub ?: return null
        return net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentRenderTransform(
            { p -> dev.silvergold.simulatedcoasters.client.track.CoasterAnchorClientSpace
                .toRenderWorld(level, anchor, p) },
            { v ->
                val d = dev.silvergold.simulatedcoasters.client.track.CoasterAnchorClientSpace
                    .toRenderDirection(level, anchor, v)
                if (d.lengthSqr() < 1.0E-12) v.normalize() else d.normalize()
            }
        )
    }

    private fun localToWorld(
        ctx: SlideAttachmentModelContext,
        x: Double, y: Double, z: Double
    ): Vec3 {
        val (lat, up, tan) = SlideAttachmentGeometry.basis(ctx)
        return ctx.position.add(lat.scale(x)).add(up.scale(y)).add(tan.scale(z))
    }

    private fun drawBox(
        part: SlideAttachmentModelProvider.BoxPart,
        ctx: SlideAttachmentModelContext,
        sprite: TextureAtlasSprite?,
        light: Int
    ): List<net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Polygon> {
        val hx = part.sizeX / 2.0
        val hy = part.sizeY / 2.0
        val hz = part.sizeZ / 2.0
        val (lat, up, tan) = SlideAttachmentGeometry.basis(ctx)


        val out = ArrayList<net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Polygon>()
        for (face in Direction.entries) {
            val fb = faceBasis(face, hx, hy, hz, lat, up, tan)
            val wn = fb.normal
            val width = lengthOf(fb.du)
            val height = lengthOf(fb.dv)
            if (width < 1.0E-6 || height < 1.0E-6) continue

            var v0 = 0.0
            while (v0 < height - 1.0E-6) {
                val v1 = kotlin.math.min(v0 + 1.0, height)
                val cellH = (v1 - v0).toFloat()
                var u0 = 0.0
                while (u0 < width - 1.0E-6) {
                    val u1 = kotlin.math.min(u0 + 1.0, width)
                    val cellW = (u1 - u0).toFloat()
                    val ua = if (sprite != null) borderU(sprite, 0f) else 0.5f
                    val ub = if (sprite != null) borderU(sprite, cellW) else 0.5f
                    val va = if (sprite != null) borderV(sprite, 0f) else 0.5f
                    val vb = if (sprite != null) borderV(sprite, cellH) else 0.5f
                    addPoly(out, ctx, part, fb, u0, u1, v0, v1, ua, ub, va, vb, wn, light)
                    u0 = u1
                }
                v0 = v1
            }
        }
        return out
    }

    private fun addPoly(
        out: MutableList<net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Polygon>,
        ctx: SlideAttachmentModelContext,
        part: SlideAttachmentModelProvider.BoxPart,
        fb: FaceBasis,
        u0: Double, u1: Double, v0: Double, v1: Double,
        ua: Float, ub: Float, va: Float, vb: Float,
        wn: Vec3, light: Int
    ) {
        val duLen = len(fb.du)
        val dvLen = len(fb.dv)
        val base = doubleArrayOf(part.cx + fb.origin[0], part.cy + fb.origin[1], part.cz + fb.origin[2])
        fun vert(u: Double, v: Double, texU: Float, texV: Float) =
            net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Vertex(
                (base[0] + fb.du[0] * u / duLen + fb.dv[0] * v / dvLen).toFloat(),
                (base[1] + fb.du[1] * u / duLen + fb.dv[1] * v / dvLen).toFloat(),
                (base[2] + fb.du[2] * u / duLen + fb.dv[2] * v / dvLen).toFloat(),
                wn.x.toFloat(), wn.y.toFloat(), wn.z.toFloat(),
                texU, texV, 0xFFFFFFFF.toInt(), light, OverlayTexture.NO_OVERLAY
            )
        val vs = mutableListOf(
            vert(u0, v0, ua, va), vert(u1, v0, ub, va),
            vert(u1, v1, ub, vb), vert(u0, v1, ua, vb)
        )
        val (lat, up, tan) = SlideAttachmentGeometry.basis(ctx)
        for (vx in vs) {
            val w = ctx.position
                .add(lat.scale(vx.x.toDouble()))
                .add(up.scale(vx.y.toDouble()))
                .add(tan.scale(vx.z.toDouble()))
            vx.x = w.x.toFloat(); vx.y = w.y.toFloat(); vx.z = w.z.toFloat()
        }
        out.add(net.omori_sunny.create_waterparked.client.render.WaterslideGhostCsg.Polygon(vs, false))
    }

    private fun emitCell(
        consumer: VertexConsumer,
        ctx: SlideAttachmentModelContext,
        part: SlideAttachmentModelProvider.BoxPart,
        o: DoubleArray, du: DoubleArray, dv: DoubleArray,
        u0: Double, u1: Double, v0: Double, v1: Double,
        ua: Float, ub: Float, va: Float, vb: Float,
        wn: Vec3, light: Int,
        pose: com.mojang.blaze3d.vertex.PoseStack.Pose,
        clipCx: Double, clipCy: Double, clipR: Double
    ) {
        val dvLen = len(dv)
        val duLen = len(du)
        fun corner(lx0: Double, ly0: Double, lz0: Double): Vec3 {
            var lx = lx0
            var ly = ly0
            val dx = lx - clipCx
            val dy = ly - clipCy
            val dist = kotlin.math.sqrt(dx * dx + dy * dy)
            if (dist > 1.0E-9) {
                val sides = net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh
                    .crossSections()
                val step = 2.0 * Math.PI / sides
                val phi = kotlin.math.atan2(dy, dx)
                val m = phi - (Math.PI / 2.0 + step / 2.0)
                val mNorm = ((m % step) + step) % step - step / 2.0
                val boundary = clipR * kotlin.math.cos(step / 2.0) / kotlin.math.cos(mNorm)
                if (dist > boundary) {
                    val scale = boundary / dist
                    lx = clipCx + dx * scale
                    ly = clipCy + dy * scale
                }
            }
            return localToWorld(ctx, lx, ly, lz0)
        }
        fun add(w: Vec3, u: Float, v: Float) {
            consumer.addVertex(pose, w.x.toFloat(), w.y.toFloat(), w.z.toFloat())
                .setColor(255, 255, 255, editAlpha)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(pose, wn.x.toFloat(), wn.y.toFloat(), wn.z.toFloat())
        }
        val base = doubleArrayOf(
            part.cx + o[0], part.cy + o[1], part.cz + o[2]
        )
        fun pt(u: Double, v: Double): Vec3 {
            val p = doubleArrayOf(
                base[0] + du[0] * u / duLen + dv[0] * v / dvLen,
                base[1] + du[1] * u / duLen + dv[1] * v / dvLen,
                base[2] + du[2] * u / duLen + dv[2] * v / dvLen
            )
            return corner(p[0], p[1], p[2])
        }
        val a = pt(u0, v0)
        val b = pt(u1, v0)
        val c = pt(u1, v1)
        val d = pt(u0, v1)
        add(a, ua, va)
        add(b, ub, va)
        add(c, ub, vb)
        add(d, ua, vb)
    }

    private fun len(v: DoubleArray): Double =
        kotlin.math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])

    private fun lengthOf(v: DoubleArray): Double = len(v)

    private fun borderU(sprite: TextureAtlasSprite, f: Float): Float {
        val texW = sprite.contents().width().toFloat()
        val border = net.omori_sunny.create_waterparked.config.ModConfig.sectorBorderPx().toFloat()
        return sprite.u0 + ((border + f.coerceIn(0f, 1f) * (texW - 2 * border)) / texW) * (sprite.u1 - sprite.u0)
    }

    private fun borderV(sprite: TextureAtlasSprite, f: Float): Float {
        val texH = sprite.contents().height().toFloat()
        val border = net.omori_sunny.create_waterparked.config.ModConfig.sectorBorderPx().toFloat()
        return sprite.v0 + ((border + f.coerceIn(0f, 1f) * (texH - 2 * border)) / texH) * (sprite.v1 - sprite.v0)
    }

    private fun faceBasis(
        face: Direction, hx: Double, hy: Double, hz: Double,
        lat: Vec3, up: Vec3, tan: Vec3
    ): FaceBasis {
        return when (face) {
            Direction.DOWN -> FaceBasis(
                doubleArrayOf(-hx, -hy, -hz), doubleArrayOf(2 * hx, 0.0, 0.0), doubleArrayOf(0.0, 0.0, 2 * hz),
                up.scale(-1.0)
            )
            Direction.UP -> FaceBasis(
                doubleArrayOf(-hx, hy, -hz), doubleArrayOf(0.0, 0.0, 2 * hz), doubleArrayOf(2 * hx, 0.0, 0.0),
                up
            )
            Direction.NORTH -> FaceBasis(
                doubleArrayOf(-hx, -hy, -hz), doubleArrayOf(0.0, 2 * hy, 0.0), doubleArrayOf(2 * hx, 0.0, 0.0),
                tan.scale(-1.0)
            )
            Direction.SOUTH -> FaceBasis(
                doubleArrayOf(-hx, -hy, hz), doubleArrayOf(2 * hx, 0.0, 0.0), doubleArrayOf(0.0, 2 * hy, 0.0),
                tan
            )
            Direction.WEST -> FaceBasis(
                doubleArrayOf(-hx, -hy, -hz), doubleArrayOf(0.0, 0.0, 2 * hz), doubleArrayOf(0.0, 2 * hy, 0.0),
                lat.scale(-1.0)
            )
            Direction.EAST -> FaceBasis(
                doubleArrayOf(hx, -hy, -hz), doubleArrayOf(0.0, 2 * hy, 0.0), doubleArrayOf(0.0, 0.0, 2 * hz),
                lat
            )
        }
    }

    private class FaceBasis(
        val origin: DoubleArray,
        val du: DoubleArray,
        val dv: DoubleArray,
        val normal: Vec3
    )

    private fun drawModel(
        part: SlideAttachmentModelProvider.ModelPart,
        ctx: SlideAttachmentModelContext,
        poseStack: PoseStack,
        buffers: MultiBufferSource,
        light: Int
    ) {
        val mc = Minecraft.getInstance()
        val model = try {
            mc.modelManager.getModel(part.model)
        } catch (_: Exception) {
            mc.modelManager.missingModel
        }
        val (lat, up, tan) = SlideAttachmentGeometry.basis(ctx)
        val anchor = localToWorld(ctx, part.offsetX, part.offsetY, part.offsetZ)
        poseStack.pushPose()
        try {
            poseStack.translate(anchor.x, anchor.y, anchor.z)
            poseStack.mulPose(rotationTo(lat, up, tan))
            if (part.rollDeg != 0.0) poseStack.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(part.rollDeg.toFloat()))
            if (part.pitchDeg != 0.0) poseStack.mulPose(com.mojang.math.Axis.XP.rotationDegrees(part.pitchDeg.toFloat()))
            poseStack.scale(part.scale.toFloat(), part.scale.toFloat(), part.scale.toFloat())
            val consumer = buffers.getBuffer(RenderType.cutout())
            val random = RandomSource.create(42L)
            val quads = ArrayList<net.minecraft.client.renderer.block.model.BakedQuad>(24)
            quads.addAll(model.getQuads(null, null, random))
            for (dir in Direction.entries) quads.addAll(model.getQuads(null, dir, random))
            val pose = poseStack.last()
            for (quad in quads) {
                consumer.putBulkData(pose, quad, 1f, 1f, 1f, editAlpha / 255f, light, OverlayTexture.NO_OVERLAY, false)
            }
        } finally { poseStack.popPose() }
    }

    private fun rotationTo(lat: Vec3, up: Vec3, tan: Vec3): org.joml.Quaternionf {
        val m = org.joml.Matrix3f(
            lat.x.toFloat(), lat.y.toFloat(), lat.z.toFloat(),
            up.x.toFloat(), up.y.toFloat(), up.z.toFloat(),
            tan.x.toFloat(), tan.y.toFloat(), tan.z.toFloat()
        )
        return org.joml.Quaternionf().setFromUnnormalized(m)
    }
}
