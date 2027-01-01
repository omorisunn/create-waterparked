package net.omori_sunny.create_waterparked.client.renderer

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import com.simibubi.create.content.kinetics.belt.BeltHelper
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import com.simibubi.create.content.logistics.box.PackageItem
import com.simibubi.create.foundation.blockEntity.renderer.SafeBlockEntityRenderer
import com.simibubi.create.foundation.mixin.accessor.LevelRendererAccessor
import com.simibubi.create.foundation.render.ShadowRenderHelper
import dev.engine_room.flywheel.api.visualization.VisualizationManager
import dev.engine_room.flywheel.lib.transform.TransformStack
import net.createmod.catnip.animation.AnimationTickHolder
import net.createmod.catnip.levelWrappers.WrappedLevel
import net.createmod.catnip.render.CachedBuffers
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.LevelRenderer
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.client.renderer.culling.Frustum
import net.minecraft.core.Direction
import net.minecraft.util.Mth
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.RollerBufferDraw
import net.omori_sunny.create_waterparked.client.RollerPayloadTrace
import net.omori_sunny.create_waterparked.client.flywheel.ModPartialModels
import net.omori_sunny.create_waterparked.client.flywheel.RollerConveyorSpin
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Item
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat2x2Item
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity
import net.omori_sunny.create_waterparked.content.roller.RollerDeckFace
import net.omori_sunny.create_waterparked.content.roller.RollerDeckInventory
import net.omori_sunny.create_waterparked.content.roller.RollerHinge
import net.omori_sunny.create_waterparked.content.roller.RollerMomentumAccess
import net.omori_sunny.create_waterparked.content.roller.RollerRenderBounds
import java.util.Random
import java.util.WeakHashMap
import kotlin.math.atan2

// Create binds BeltRenderer to its own belt type only, so the items riding our rollers need this port of its item pass
class RollerConveyorBlockEntityRenderer(
    context: BlockEntityRendererProvider.Context
) : SafeBlockEntityRenderer<RollerConveyorBlockEntity>() {

    // Values hold only numeric samples, never a world, inventory or stack reference.
    private val playback = WeakHashMap<RollerDeckInventory, RollerLoadFrames>()

    override fun shouldRenderOffScreen(be: RollerConveyorBlockEntity): Boolean = be.isController

    override fun shouldRender(be: RollerConveyorBlockEntity, cameraPos: Vec3): Boolean {
        val world = be.level ?: return false
        if (world is PonderLevel) return true
        if (!be.isController) return false
        // A long run has one renderer. A player at its far end may be well beyond the head's view distance.
        val range = viewDistance.toDouble()
        if (be.renderBoundingBox.distanceToSqr(cameraPos) <= range * range) return true
        return world is WrappedLevel || world !== Minecraft.getInstance().level || be.plotPose() != null
    }

    private fun frustum(be: RollerConveyorBlockEntity): Frustum? {
        val world = be.level ?: return null
        val mc = Minecraft.getInstance()
        // These positions are in model or sub-level space. Leave culling to the enclosing renderer.
        if (world is PonderLevel || world is WrappedLevel || world !== mc.level || be.plotPose() != null) return null
        val access = mc.levelRenderer as? LevelRendererAccessor ?: return null
        return access.`create$getCapturedFrustum`() ?: access.`create$getCullingFrustum`()
    }

    override fun renderSafe(
        be: RollerConveyorBlockEntity,
        partialTicks: Float,
        ms: PoseStack,
        buffer: MultiBufferSource,
        light: Int,
        overlay: Int
    ) {
        val world = be.level ?: return
        val scene = world is PonderLevel
        // A section can show or rotate individual segments. Only the inventory belongs to the controller.
        if (scene) renderRollers(be, partialTicks, ms, buffer, light, null)
        if (!be.isController || be.deckLength == 0) return
        // a plot copy is never ticked by the world, so the run is stepped from here as the fallback; the client
        // tick steps it too, and both entries step it at most once per game tick
        if (!scene) be.mirrorTick()
        val inventory = be.deckInventory
        val loads = inventory?.transportedItems.orEmpty()
        val fallback = !scene && !VisualizationManager.supportsVisualization(world)
        val lazy = inventory?.lazyClientItem
        val loaded = loads.isNotEmpty() || lazy != null
        if (!loaded && !fallback) return
        val frustum = frustum(be)
        if (loaded) {
            val mc = Minecraft.getInstance()
            val eye = mc.player?.eyePosition
            val frames = if (!scene && world.isClientSide && inventory != null && loads.isNotEmpty()) {
                playback.getOrPut(inventory) { RollerLoadFrames() }.also {
                    it.begin(mc.levelRenderer.ticks, 8 * be.deckLength + be.deckFacing.ordinal,
                        ModConfig.rollerDeckCorrectionThreshold().toFloat(), ModConfig.rollerDeckCorrectionSpeed(),
                        inventory.loadSampleTick)
                }
            } else null
            for (load in loads) {
                val display = frames?.sample(inventory?.trackedLoadId(load) ?: 0,
                    (load as RollerMomentumAccess).`waterparked$deckLane`(), load.prevBeltPosition, load.beltPosition,
                    load.prevSideOffset, load.sideOffset)
                renderItem(be, partialTicks, ms, buffer, light, overlay, load, frustum, eye, display)
            }
            if (lazy != null) renderItem(be, partialTicks, ms, buffer, light, overlay, lazy, frustum, eye)
        }
        if (fallback) renderRollers(be, partialTicks, ms, buffer, light, frustum)
    }

    // the plain renderer fallback: the same six rollers per segment and the hinge stub, from the same partials,
    // the same spin easing state and the same load driven speed the visual reads
    private fun renderRollers(
        be: RollerConveyorBlockEntity,
        partialTicks: Float,
        ms: PoseStack,
        buffer: MultiBufferSource,
        light: Int,
        frustum: Frustum?
    ) {
        val world = be.level ?: return
        val scene = world is PonderLevel
        val ticks = if (scene) AnimationTickHolder.getRenderTime(world).toDouble()
            else Minecraft.getInstance().levelRenderer.ticks + partialTicks.toDouble()
        val vb = buffer.getBuffer(RenderType.cutoutMipped())

        val count = if (scene) 1 else be.deckLength
        for (segment in 0 until count) {
            val segPos = be.positionForOffset(segment)
            if (!scene && !world.isLoaded(segPos)) continue
            if (frustum != null && !frustum.isVisible(AABB(segPos))) continue
            val state = world.getBlockState(segPos)
            if (state.block !is RollerConveyorBlock) continue
            val facing = state.getValue(RollerConveyorBlock.HORIZONTAL_FACING)
            val yRad = -facing.toYRot() * Mth.DEG_TO_RAD
            val segBe = if (segment == 0) be else world.getBlockEntity(segPos) as? RollerConveyorBlockEntity ?: continue
            if (segment != 0 && segBe.controllerPosition() != be.blockPos) continue
            val segmentLight = if (scene || world is WrappedLevel) light else LevelRenderer.getLightColor(world, segPos)
            // Don't touch the world's position-keyed spin cache or query the carrier of a schematic.
            val sceneAngle = if (scene) (ticks * segBe.runDeckSpeed() * RollerConveyorSpin.ROLL_SPEED_PER_BLOCK /
                RollerConveyorSpin.TICKS_PER_SECOND % 360.0).toFloat() else null
            val deck = if (scene) null else RollerConveyorSpin.frame(segPos, ticks)
            val targets = deck?.targets(segBe, ticks)

            ms.pushPose()
            val dx = (segPos.x - be.blockPos.x).toDouble()
            val dz = (segPos.z - be.blockPos.z).toDouble()
            ms.translate(dx, 0.0, dz)
            ms.translate(0.5, 0.5, 0.5)
            ms.mulPose(Axis.YP.rotation(yRad))
            val roller = CachedBuffers.partial(ModPartialModels.ROLLER, state)
            for (slot in 0 until RollerConveyorSpin.ROLLER_COUNT) {
                val angle = if (sceneAngle != null) sceneAngle + RollerConveyorSpin.rollerPhase(slot) else {
                    val speed = checkNotNull(targets)[slot]
                    checkNotNull(deck).advance(slot, speed, ticks).angleAt(ticks)
                }
                val localZ = RollerConveyorSpin.rollerSlice(slot)
                // flywheel places a baked mesh by translating its own origin, so the mesh centre lands at
                // middle + facing(local - middle); the chain below is that same map, with the spin about the
                // centred mesh before the offset and the facing yaw
                ms.pushPose()
                ms.translate(0.0, RollerConveyorSpin.ROLLER_CENTRE_Y - 0.5, localZ - 0.5)
                ms.mulPose(Axis.XP.rotation(angle * Mth.DEG_TO_RAD))
                ms.translate(-0.5, -0.5, -0.5)
                RollerBufferDraw.draw(roller, ms, vb, segmentLight)
                ms.popPose()
            }
            ms.popPose()

            if (state.getValue(RollerConveyorBlock.HINGE) == RollerHinge.Side.NONE || RollerConveyorSpin.hideStub(world, segPos)) continue
            ms.pushPose()
            ms.translate(dx, 0.0, dz)
            ms.translate(0.5, 0.5, 0.5)
            ms.mulPose(Axis.YP.rotation(yRad))
            val angle = if (scene) segBe.hingeAngle else be.hingeAngle
            // the stub swings about the deck's own width axis, which the yaw already maps the local X onto
            ms.mulPose(Axis.XP.rotationDegrees(RollerConveyorSpin.localHingeAngle(facing, angle)))
            ms.translate(-0.5, -0.5, -0.5)
            val stub = CachedBuffers.partial(ModPartialModels.ROLLER_SHAFT, state)
            RollerBufferDraw.draw(stub, ms, vb, segmentLight)
            ms.popPose()
        }
    }

    // the boat hull lies along the travel direction instead of the random per-item angle
    private fun renderItem(
        be: RollerConveyorBlockEntity,
        partialTicks: Float,
        ms: PoseStack,
        buffer: MultiBufferSource,
        light: Int,
        overlay: Int,
        transported: TransportedItemStack,
        frustum: Frustum?,
        eye: Vec3?,
        display: RollerLoadFrames.Frame? = null
    ) {
        val world = be.level ?: return
        if (transported.stack.isEmpty) return
        val boat = transported.stack.item is InflatableBoat1x2Item
        val box = boat || PackageItem.isPackage(transported.stack)
        val beltFacing = be.deckFacing
        val face = RollerDeckFace.ofLane((transported as RollerMomentumAccess).`waterparked$deckLane`())
        val from = display?.start ?: transported.prevBeltPosition
        val to = display?.end ?: transported.beltPosition
        val offset = Mth.lerp(partialTicks, from, to)
        val side = Mth.lerp(partialTicks, display?.sideStart ?: transported.prevSideOffset,
            display?.sideEnd ?: transported.sideOffset).toDouble()
        if (world !is PonderLevel) RollerPayloadTrace.sample(be, transported, partialTicks, offset, from, to)

        val alongX = beltFacing.axis == Direction.Axis.X
        val x = RollerDeckFace.cargoX(beltFacing, offset, side)
        val z = RollerDeckFace.cargoZ(beltFacing, offset, side)
        // The stack pivot sits 4/16 out from either surface. Its shadow follows the same flip.
        val y = TransportedBoatPose.rollerOffset(face, 0.0)
        val worldX = be.blockPos.x + x
        val worldY = be.blockPos.y + y
        val worldZ = be.blockPos.z + z
        if (frustum != null && !frustum.isVisible(RollerRenderBounds.cargo(worldX, worldY, worldZ, box))) return

        val angle = if (boat) {
            // Gravity can carry a boat against the motor. Keep item positions in the original deck frame.
            val facing = when {
                world is PonderLevel -> beltFacing
                transported.beltPosition < transported.prevBeltPosition -> beltFacing.opposite
                transported.beltPosition > transported.prevBeltPosition -> beltFacing
                else -> be.movementFacing
            }
            Math.round(Math.toDegrees(atan2(facing.stepX.toDouble(), facing.stepZ.toDouble())).toFloat())
        } else transported.angle
        val mc = Minecraft.getInstance()
        val itemRenderer = mc.itemRenderer

        ms.pushPose()
        TransformStack.of(ms).nudge(angle)
        ms.translate(x, y, z)
        if (face == RollerDeckFace.LOWER)
            ms.mulPose((if (alongX) Axis.XP else Axis.ZP).rotationDegrees(face.flip))

        val stackLight = if (world is WrappedLevel) light else {
            val segment = Mth.floor(offset).coerceIn(0, be.deckLength - 1)
            val pos = be.positionForOffset(segment)
            if (world.isLoaded(pos)) LevelRenderer.getLightColor(world, pos) else light
        }

        val renderUpright = BeltHelper.isItemUpright(transported.stack)
        val bakedModel = itemRenderer.getModel(transported.stack, world, null, 0)
        val blockItem = bakedModel.isGui3d

        val close = world is PonderLevel || eye != null && eye.distanceToSqr(worldX, worldY, worldZ) < 16 * 16
        val count = if (close && !box) Mth.log2(transported.stack.count) / 2 else 0
        val r = if (blockItem && count > 0) Random(angle.toLong()) else null
        ms.pushPose()
        ms.translate(0.0, -.25 + SHADOW_LIFT, 0.0)
        if (boat) {
            ms.mulPose(Axis.YP.rotationDegrees(angle.toFloat()))
            ms.scale(if (transported.stack.item is InflatableBoat2x2Item) .75f else .55f, 1f, 1f)
            ShadowRenderHelper.renderShadow(ms, buffer, .55f, .8f)
        } else ShadowRenderHelper.renderShadow(ms, buffer, .75f, if (box) .36f else .2f)
        ms.popPose()

        if (renderUpright) {
            val yaw = if (world is PonderLevel) {
                val pose = ms.last().pose()
                atan2(pose.m02(), pose.m22())
            } else {
                val camera = mc.gameRenderer.mainCamera.position
                (Mth.atan2(worldX - camera.x, worldZ - camera.z) + Math.PI).toFloat()
            }
            ms.mulPose(Axis.YP.rotation(yaw))
            ms.translate(0.0, 3 / 32.0, 1 / 16.0)
        }

        for (i in 0..count) {
            ms.pushPose()

            ms.mulPose(Axis.YP.rotationDegrees(angle.toFloat()))
            if (!blockItem && !renderUpright) {
                ms.translate(0.0, -.09375, 0.0)
                ms.mulPose(Axis.XP.rotationDegrees(90f))
            }

            if (r != null) {
                ms.translate((r.nextFloat() * .0625f * i).toDouble(), 0.0, (r.nextFloat() * .0625f * i).toDouble())
            }

            if (box) {
                val lift = if (boat) 2 / 16.0 else 4 / 16.0
                ms.translate(0.0, lift, 0.0)
                ms.scale(1.5f, 1.5f, 1.5f)
            } else {
                ms.scale(.5f, .5f, .5f)
            }

            val context = if (boat) TransportedBoatPose.applyToPackage(ms) else ItemDisplayContext.FIXED
            itemRenderer.render(transported.stack, context, false, ms, buffer, stackLight, overlay, bakedModel)
            ms.popPose()

            if (!renderUpright) {
                if (!blockItem) ms.mulPose(Axis.YP.rotationDegrees(10f))
                ms.translate(0.0, if (blockItem) 1 / 64.0 else 1 / 16.0, 0.0)
            } else {
                ms.translate(0.0, 0.0, -1 / 16.0)
            }
        }

        ms.popPose()
    }

    companion object {
        private const val SHADOW_LIFT = 0.005f
    }
}
