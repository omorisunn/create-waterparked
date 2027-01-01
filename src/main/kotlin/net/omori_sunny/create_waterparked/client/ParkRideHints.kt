package net.omori_sunny.create_waterparked.client

import com.simibubi.create.content.contraptions.actors.seat.SeatEntity
import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.sublevel.ClientSubLevel
import net.minecraft.client.Minecraft
import net.minecraft.world.level.block.entity.BlockEntity
import net.omori_sunny.create_waterparked.client.compat.IrisColorwheelCompat
import net.omori_sunny.create_waterparked.client.portal.PortalPerspective
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent
import net.omori_sunny.create_waterparked.content.pool.PoolSeatBlock
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.sit.SlideSitEntity
import java.util.UUID

/** Match the exact Waterparked vehicle. An independent ragdoll, a Create
 * chair, a horse or a regular boat should keep its own HUD and preferences. */
internal object ParkRideHints {
    private val controls = ResourceLocation.fromNamespaceAndPath("sable_player_ragdoll", "ragdoll_controls")
    private var ragdollSeat: UUID? = null
    private var positions = longArrayOf()
    private var near = false

    fun mount(id: UUID, parts: LongArray) {
        ragdollSeat = id
        positions = parts
        near = false
    }

    fun clear() {
        ragdollSeat = null
        positions = longArrayOf()
        near = false
    }

    /** A pool wall can push an unlocked boom inside the local rider. Keep
     * collision and suppress just this rider's six parts in the main pass.
     * The wider restore distance avoids flicker at the transition. */
    @JvmStatic
    fun hidePart(part: BlockEntity, partial: Float): Boolean {
        if (part.blockPos.asLong() !in positions) return false
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return false
        val camera = mc.gameRenderer.mainCamera
        if (part.level !== mc.level || camera.entity !== player || !camera.isDetached ||
            player.vehicle?.uuid != ragdollSeat || PortalPerspective.nested()) return false
        if (IrisColorwheelCompat.shadersInUse() && !IrisColorwheelCompat.canCullAgainstCamera()) return false
        val torso = Sable.HELPER.getVehicleSubLevel(player) as? ClientSubLevel ?: return false
        val center = torso.renderPose(partial).position()
        val distance = camera.position.distanceToSqr(center.x(), center.y(), center.z())
        near = distance < if (near) 1.35 * 1.35 else 1.05 * 1.05
        return near
    }

    @JvmStatic
    fun onParkSeat(): Boolean {
        val vehicle = Minecraft.getInstance().player?.vehicle ?: return false
        return vehicle is SlideSitEntity || vehicle is InflatableBoat1x2Entity ||
            vehicle.uuid == ragdollSeat || vehicle is SeatEntity &&
            vehicle.level().getBlockState(vehicle.blockPosition()).block is PoolSeatBlock
    }

    fun renderLayer(event: RenderGuiLayerEvent.Pre) {
        if (event.name != controls) return
        val seat = ragdollSeat ?: return
        if (Minecraft.getInstance().player?.vehicle?.uuid == seat) event.isCanceled = true
    }
}
