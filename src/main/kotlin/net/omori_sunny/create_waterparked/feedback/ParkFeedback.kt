package net.omori_sunny.create_waterparked.feedback

import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player
import net.neoforged.neoforge.common.util.FakePlayer
import net.neoforged.neoforge.network.PacketDistributor
import net.omori_sunny.create_waterparked.network.ActionDeniedPayload
import java.util.WeakHashMap

/** Only for a rejected, deliberate action. Hints, previews, and waiting for
 * machinery must not generate feedback. Never broadcast to nearby players. */
internal object ParkFeedback {
    private val lastSent = WeakHashMap<ServerPlayer, Long>()
    var localError: () -> Unit = {}

    @JvmStatic
    fun error(player: Player?) {
        if (player == null || player.isRemoved) return
        if (player.level().isClientSide) {
            if (player.isLocalPlayer) localError()
            return
        }
        if (player !is ServerPlayer || player is FakePlayer || player.connection == null) return
        val now = player.level().gameTime
        val previous = lastSent[player]
        if (previous != null && now - previous in 0L until 12L) return
        lastSent[player] = now
        PacketDistributor.sendToPlayer(player, ActionDeniedPayload)
    }
}
