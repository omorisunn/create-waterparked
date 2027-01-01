package net.omori_sunny.create_waterparked.client.cargo

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.LevelRenderer
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.core.BlockPos
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.game.cargo.CargoProjection
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.network.SlideCargoPayloads
import org.joml.Quaternionf
import org.joml.Vector3f

object SlideCargoClient {
    private class Mirror(id: Long, var state: SlideCargoPayloads.State, projection: CargoProjection) {
        val playback = CargoPlayback(id, projection, state.s, state.v)
    }

    private val visible = linkedMapOf<Long, Mirror>()
    private var space: FlowSpaceKey.Main? = null
    fun clear() { visible.clear(); space = null }

    fun receive(packet: SlideCargoPayloads) {
        val level = Minecraft.getInstance().level ?: return
        if (packet.space.dimension != level.dimension().location()) return
        if (packet.space != space) { clear(); space = packet.space }
        for ((id, update) in packet.changes) {
            val prev = visible[id]
            if (prev != null && prev.playback.projection.tick > packet.tick) continue
            if (update == null) { visible.remove(id); continue }
            val state = if (update.stack.isEmpty) update.copy(stack = prev?.state?.stack ?: continue) else update
            val projection = CargoProjection(packet.tick, state.fallback, state.v != 0.0, prev?.playback?.projection)
            if (prev == null || prev.playback.expired) visible[id] = Mirror(id, state, projection)
            else {
                // Packet arrivals between render passes must not replace a frame in flight.
                prev.state = state
                prev.playback.receive(projection, state.s, state.v)
            }
        }
    }

    fun tick() {
        for (m in visible.values) {
            val playback = m.playback
            val state = m.state
            if (playback.expired) continue
            val field = ClientFlowViews.field(state.edge)?.takeIf {
                it.geometryRev == state.rev && it.primaryDirection == state.edge.primaryDirection
            }
            playback.tick(field, ClientFlowViews)
        }
    }

    fun forEachVisible(visitor: (Long, SlideEdgeKey, Double) -> Unit) {
        for ((id, m) in visible) if (!m.playback.expired) visitor(id, m.state.edge, m.playback.arc)
    }

    fun render(pose: PoseStack, buffers: MultiBufferSource, camera: Vec3, partialTick: Float) {
        val mc = Minecraft.getInstance()
        val level = mc.level ?: return
        val partial = partialTick.toDouble().coerceIn(0.0, 1.0)
        for ((id, m) in visible) {
            if (m.playback.expired) continue
            val motion = m.playback.motion
            val pos = motion.position(partial)
            val relative = pos.subtract(camera)
            if (relative.lengthSqr() > 96 * 96) continue
            pose.pushPose()
            try {
                pose.translate(relative.x, relative.y, relative.z)
                pose.mulPose(Quaternionf().rotationTo(Vector3f(0f, 1f, 0f), motion.normal(partial).toVector3f()))
                pose.mulPose(Axis.YP.rotation(motion.yaw(partial)))
                mc.itemRenderer.renderStatic(m.state.stack, ItemDisplayContext.GROUND, LevelRenderer.getLightColor(level, BlockPos.containing(pos)),
                    OverlayTexture.NO_OVERLAY, pose, buffers, level, id.toInt())
            } finally { pose.popPose() }
        }
    }
}
