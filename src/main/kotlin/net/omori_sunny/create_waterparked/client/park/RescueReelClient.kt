package net.omori_sunny.create_waterparked.client.park

import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.HumanoidArm
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.bus.api.EventPriority
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.InputEvent
import net.neoforged.neoforge.client.event.RenderHandEvent
import net.neoforged.neoforge.network.PacketDistributor
import net.omori_sunny.create_waterparked.client.SlideClientSession
import net.omori_sunny.create_waterparked.content.park.RescueRingEntity
import net.omori_sunny.create_waterparked.content.pool.BrassRescueReelBlock
import net.omori_sunny.create_waterparked.network.ThrowReelRingPayload

/** Keep the press latched across a cancellation, failed grab, server delay or completed rewind. */
internal class ReelButton {
    enum class Action { PASS, BLOCK, THROW }
    private var down = false

    fun release() { down = false }
    fun use(holding: Boolean, onReel: Boolean): Action {
        if (!holding && !onReel) return Action.PASS
        if (down) return Action.BLOCK
        down = true
        return if (holding) Action.THROW else Action.PASS
    }
}

/** The local hand is a view of a server entity, never an item in the player's inventory. */
internal object RescueReelClient {
    private var current: RescueRingEntity? = null
    private val button = ReelButton()
    private var slot = -1
    private var requested = false
    private var sent = false

    fun register(bus: IEventBus) {
        RescueRingEntity.observeHand = { ring ->
            val player = Minecraft.getInstance().player
            if (ring !== current && player != null && ring.owner === player) {
                current = ring
                slot = player.inventory.selected
                requested = false
                sent = false
            }
        }
        bus.addListener(EventPriority.HIGHEST, ::use)
        bus.addListener<InputEvent.MouseButton.Post> {
            if (it.action == 0 && Minecraft.getInstance().options.keyUse.matchesMouse(it.button)) button.release()
        }
        bus.addListener<InputEvent.Key> {
            if (it.action == 0 && Minecraft.getInstance().options.keyUse.matches(it.key, it.scanCode)) button.release()
        }
        bus.addListener<ClientTickEvent.Post> { tick() }
        bus.addListener(::drawHand)
    }

    private fun active(mc: Minecraft): RescueRingEntity? {
        val ring = current ?: return null
        val player = mc.player ?: return null
        return ring.takeIf { !it.isRemoved && it.held && it.owner === player && it.level() === mc.level &&
            player.isAlive && !player.isSpectator && !player.isShiftKeyDown &&
            player.inventory.selected == slot && player.mainHandItem.isEmpty }
    }

    private fun onReel(mc: Minecraft): Boolean {
        if (mc.player?.mainHandItem?.isEmpty != true) return false
        val hit = mc.hitResult as? BlockHitResult ?: return false
        return hit.type == HitResult.Type.BLOCK &&
            mc.level?.getBlockState(hit.blockPos)?.block is BrassRescueReelBlock
    }

    private fun use(event: InputEvent.InteractionKeyMappingTriggered) {
        if (!event.isUseItem || event.isCanceled || event.hand != InteractionHand.MAIN_HAND) return
        if (SlideClientSession.isReplayView()) return
        val mc = Minecraft.getInstance()
        val holding = active(mc) != null
        val action = button.use(holding, !holding && onReel(mc))
        if (action == ReelButton.Action.PASS) return // The original grab is a normal block interaction.
        event.isCanceled = true
        val launch = action == ReelButton.Action.THROW && !requested && !sent
        event.setSwingHand(launch)
        if (launch) requested = true
    }

    private fun tick() {
        val mc = Minecraft.getInstance()
        if (!mc.options.keyUse.isDown) button.release()
        val tracked = current ?: return
        val ring = if (SlideClientSession.isReplayView()) null else active(mc)
        if (ring == null) {
            requested = false
            if (tracked.isRemoved || !tracked.held || tracked.level() !== mc.level || tracked.owner !== mc.player)
                current = null
            return
        }
        if (requested) {
            // After LocalPlayer has sent this tick's ordinary yaw/pitch and selected slot.
            requested = false
            sent = true
            PacketDistributor.sendToServer(ThrowReelRingPayload(ring.id, ring.uuid))
        }
    }

    private fun drawHand(event: RenderHandEvent) {
        if (event.hand != InteractionHand.MAIN_HAND || !event.itemStack.isEmpty) return
        val mc = Minecraft.getInstance()
        val ring = active(mc) ?: return
        val player = mc.player ?: return
        val left = player.mainArm == HumanoidArm.LEFT
        val context = if (left) ItemDisplayContext.FIRST_PERSON_LEFT_HAND else ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
        val pose = event.poseStack
        event.isCanceled = true
        pose.pushPose()
        pose.translate(if (left) -.51f else .51f, -.46f - .55f * event.equipProgress, -.76f)
        mc.gameRenderer.itemInHandRenderer.renderItem(player, ring.item, context, left, pose,
            event.multiBufferSource, event.packedLight)
        pose.popPose()
    }

    /** Client visuals only. The spool stays fixed to the model's guide as the ring moves. */
    fun renderLine(ring: RescueRingEntity, pt: Float, pose: PoseStack, buffers: MultiBufferSource, light: Int): Boolean {
        val pos = ring.spool ?: return true
        val mc = Minecraft.getInstance()
        if (ring.held && mc.options.cameraType.isFirstPerson && mc.cameraEntity === ring.owner) return false
        val level = ring.level()
        if (!level.isLoaded(pos)) return true
        val state = level.getBlockState(pos)
        if (state.block !is BrassRescueReelBlock) return true
        val origin = BrassRescueReelBlock.outlet(pos, state.getValue(HORIZONTAL_FACING))
        val end = origin.subtract(ring.getPosition(pt)).add(.0, -ring.bbHeight * .5, .0)
        if (end.lengthSqr() < .01 || end.lengthSqr() > 144.0) return true
        val horizontal = Vec3(end.z, .0, -end.x)
        val u = if (horizontal.lengthSqr() < 1e-8) Vec3(1.0, .0, .0) else horizontal.normalize()
        val v = u.cross(end).normalize()
        val start = u.cross(Vec3(0.0, 1.0, 0.0)).scale(if (ring.held) .22 else .30)
        val vertex = buffers.getBuffer(RenderType.leash())
        val matrix = pose.last()
        fun point(p: Vec3) {
            vertex.addVertex(matrix, p.x.toFloat(), p.y.toFloat(), p.z.toFloat())
                .setColor(232, 197, 129, 255).setLight(light)
        }
        fun strip(axis: Vec3) {
            val d = axis.scale(.014)
            point(start.subtract(d))
            point(start.subtract(d))
            point(start.add(d))
            point(end.subtract(d))
            point(end.add(d))
            point(end.add(d))
        }
        strip(u)
        strip(v)
        return true
    }
}
