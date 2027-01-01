package net.omori_sunny.create_waterparked.game

import net.minecraft.server.level.ServerLevel
import net.neoforged.neoforge.event.level.LevelEvent
import net.neoforged.neoforge.server.ServerLifecycleHooks
import net.omori_sunny.create_waterparked.compat.ragdoll.RagdollSlideCompat
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentManager
import net.omori_sunny.create_waterparked.game.cargo.SlideCargoServer
import net.omori_sunny.create_waterparked.game.fluids.SlideFluidImmersion
import net.omori_sunny.create_waterparked.game.physics.ContraptionSlideSpaces
import net.omori_sunny.create_waterparked.game.physics.GrabBarTrajectoryBuilder
import net.omori_sunny.create_waterparked.game.physics.PlayerSlideController
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation

/** Dynamic dimensions can close while the server and other dimensions keep running. */
internal object ServerLevelResources {
    fun onUnload(event: LevelEvent.Unload) {
        val level = event.level as? ServerLevel ?: return
        val server = level.server
        // The server stop handler clears everything after disconnections and saves have finished.
        if (!server.isRunning) return
        server.execute {
            if (server.isRunning && ServerLifecycleHooks.getCurrentServer() === server) unload(level)
        }
    }

    internal fun unload(level: ServerLevel) {
        val current = level.server.getLevel(level.dimension())
        // A delayed event for an old level must not erase a replacement with the same key.
        val ownsKey = current == null || current === level
        PlayerSlideController.unload(level, ownsKey)
        RagdollSlideCompat.unload(level)
        SlideAttachmentManager.unload(level)
        SlideCargoServer.unload(level)
        SlideAnchorIndex.unload(level)
        SlideFluidImmersion.unload(level)
        if (ownsKey) {
            GrabBarTrajectoryBuilder.unload(level)
            ContraptionSlideSpaces.unload(level)
            ServerWaterSimulation.unload(level)
        }
    }
}
