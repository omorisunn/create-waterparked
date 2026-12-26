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
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.network.SlideCargoPayloads
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.math.sin

object SlideCargoClient {
    private data class Mirror(val state: SlideCargoPayloads.State, val tick: Long, val received: Long, val correction: Double) {
        fun arc(now: Double): Double {
            val age = (now - received).coerceIn(0.0, 10.0)
            return state.s + state.v * age * .05 + correction * (1 - age / 4).coerceAtLeast(0.0)
        }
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
            if (prev != null && prev.tick > packet.tick) continue
            if (update == null) { visible.remove(id); continue }
            val stack = if (update.stack.isEmpty) prev?.state?.stack ?: continue else update.stack
            val correction = if (prev != null && prev.state.edge == update.edge && prev.state.rev == update.rev)
                (prev.arc(level.gameTime.toDouble()) - update.s).coerceIn(-.75, .75) else 0.0
            visible[id] = Mirror(update.copy(stack = stack), packet.tick, level.gameTime, correction)
        }
    }

    fun forEachVisible(visitor: (Long, SlideEdgeKey, Double) -> Unit) {
        val now = Minecraft.getInstance().level?.gameTime ?: return
        for ((id, m) in visible) if (now - m.received < 30) visitor(id, m.state.edge, m.arc(now.toDouble()))
    }

    fun render(pose: PoseStack, buffers: MultiBufferSource, camera: Vec3, partialTick: Float) {
        val mc = Minecraft.getInstance(); val level = mc.level ?: return
        for ((id, m) in visible) {
            if (level.gameTime - m.received >= 30) continue
            val state = m.state
            val field = ClientFlowViews.field(state.edge)?.takeIf { it.geometryRev == state.rev }
            val s = m.arc(level.gameTime.toDouble() + partialTick).coerceIn(0.0, field?.length ?: Double.MAX_VALUE)
            val sample = field?.let { ClientFlowViews.surface(it, s, .5 + sin(id * 1.7 + s * 2) * .07) }
            val pos = sample?.let { it.surface.add(it.normal.scale(.15)) } ?: state.fallback
            val relative = pos.subtract(camera)
            if (relative.lengthSqr() > 96 * 96) continue
            pose.pushPose()
            try {
                pose.translate(relative.x, relative.y, relative.z)
                if (sample != null) pose.mulPose(Quaternionf().rotationTo(Vector3f(0f, 1f, 0f), sample.normal.toVector3f()))
                pose.mulPose(Axis.XP.rotation((state.spin + (s - state.s) / .15).toFloat()))
                mc.itemRenderer.renderStatic(state.stack, ItemDisplayContext.GROUND, LevelRenderer.getLightColor(level, BlockPos.containing(pos)),
                    OverlayTexture.NO_OVERLAY, pose, buffers, level, id.toInt())
            } finally { pose.popPose() }
        }
    }
}
